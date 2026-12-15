package com.vitriso.app

import org.osmdroid.tileprovider.modules.SqlTileWriter
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.MapTileIndex
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/**
 * Tải bản đồ offline theo đúng giới hạn của máy chủ OSM:
 * - tối đa 2 kết nối song song (đúng mức OSM cho phép), mỗi kết nối nghỉ giữa các ô
 * - ô đã có trong máy thì bỏ qua, không tải lại
 * - bị 429/403/5xx thì dừng chờ (theo Retry-After nếu có, không thì tăng dần) rồi tải tiếp,
 *   không bỏ cuộc cho tới khi tải xong hoặc người dùng bấm dừng
 */
object TileDownloader {
    private const val WORKERS = 2
    private const val BASE_DELAY_MS = 400L
    private const val MAX_DELAY_MS = 3000L
    private const val MAX_BACKOFF_MS = 10 * 60 * 1000L
    private const val EXPIRE_MS = 3650L * 24 * 3600 * 1000 // ~10 năm

    @Volatile
    var total = 0
        private set
    private val doneCount = AtomicInteger(0)
    val done: Int get() = doneCount.get()
    @Volatile
    var running = false
        private set
    @Volatile
    var status: String = ""
        private set
    @Volatile private var cancel = false
    private var thread: Thread? = null
    private val workers = ArrayList<Thread>()
    private var writer: SqlTileWriter? = null

    private fun tileX(lon: Double, z: Int) = floor((lon + 180.0) / 360.0 * (1 shl z)).toInt()
    private fun tileY(lat: Double, z: Int): Int {
        val r = Math.toRadians(lat.coerceIn(-85.05, 85.05))
        return floor((1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * (1 shl z)).toInt()
    }

    /** Danh sách ô cần tải, mức zoom thấp trước để bản đồ dùng được sớm. */
    private fun tiles(lat: Double, lon: Double, rKm: Int, zMin: Int, zMax: Int): LongArray {
        val dLat = rKm / 111.32
        val dLon = rKm / (111.32 * cos(Math.toRadians(lat)))
        val out = ArrayList<Long>()
        for (z in zMin..zMax) {
            val max = (1 shl z) - 1
            val x0 = tileX(lon - dLon, z).coerceIn(0, max)
            val x1 = tileX(lon + dLon, z).coerceIn(0, max)
            val y0 = tileY(lat + dLat, z).coerceIn(0, max)
            val y1 = tileY(lat - dLat, z).coerceIn(0, max)
            for (x in x0..x1) for (y in y0..y1) out.add(MapTileIndex.getTileIndex(z, x, y))
        }
        return out.toLongArray()
    }

    fun count(lat: Double, lon: Double, rKm: Int, zMin: Int, zMax: Int): Int =
        tiles(lat, lon, rKm, zMin, zMax).size

    fun stop() {
        cancel = true
        thread?.interrupt()
        synchronized(workers) { workers.forEach { it.interrupt() } }
    }

    @Synchronized
    fun start(
        lat: Double, lon: Double, rKm: Int, zMin: Int, zMax: Int,
        source: OnlineTileSourceBase, ua: String, onFinish: (completed: Boolean) -> Unit
    ) {
        if (running) return
        cancel = false
        running = true
        doneCount.set(0)
        status = "Đang chuẩn bị…"
        val list = tiles(lat, lon, rKm, zMin, zMax)
        total = list.size
        val next = AtomicInteger(0)
        val delay = AtomicLong(BASE_DELAY_MS)

        // Một kết nối: lấy ô kế tiếp trong danh sách, tải, nghỉ, lặp lại
        fun worker(w: SqlTileWriter) {
            while (!cancel) {
                val i = next.getAndIncrement()
                if (i >= list.size) return
                val idx = list[i]
                if (w.exists(source, idx)) { doneCount.incrementAndGet(); continue }
                var attempt = 0
                while (!cancel) {
                    var wait = 0L
                    try {
                        val c = URL(source.getTileURLString(idx)).openConnection() as HttpURLConnection
                        c.connectTimeout = 15000
                        c.readTimeout = 20000
                        c.setRequestProperty("User-Agent", ua)
                        try {
                            val code = c.responseCode
                            if (code == 200) {
                                val bytes = c.inputStream.use { it.readBytes() }
                                synchronized(w) {
                                    w.saveFile(source, idx, ByteArrayInputStream(bytes),
                                        System.currentTimeMillis() + EXPIRE_MS)
                                }
                                doneCount.incrementAndGet()
                                status = "Đang tải"
                                attempt = 0
                                pause(delay.get())
                                break
                            } else if (code == 404) {
                                doneCount.incrementAndGet(); break
                            } else {
                                val ra = (c.getHeaderField("Retry-After")?.toLongOrNull() ?: 0L) * 1000
                                wait = max(ra, min(30000L * (1L shl min(attempt, 5)), MAX_BACKOFF_MS))
                                delay.set(min(delay.get() + 500, MAX_DELAY_MS)) // bị chặn thì chậm lại
                                status = "OSM báo HTTP $code, chờ ${wait / 1000}s rồi tải tiếp"
                            }
                        } finally {
                            c.disconnect()
                        }
                    } catch (e: InterruptedException) {
                        throw e
                    } catch (e: IOException) {
                        wait = min(15000L * (attempt + 1), 120000L)
                        status = "Mất mạng, chờ ${wait / 1000}s rồi tải tiếp"
                    }
                    attempt++
                    pause(wait)
                }
            }
        }

        thread = Thread {
            var completed = false
            try {
                val w = writer ?: SqlTileWriter().also { writer = it }
                val ts = (1..WORKERS).map { Thread { try { worker(w) } catch (_: Exception) {} }.also { t -> t.isDaemon = true } }
                synchronized(workers) { workers.clear(); workers.addAll(ts) }
                ts.forEach { it.start() }
                ts.forEach { it.join() }
                completed = !cancel && doneCount.get() >= list.size
            } catch (_: InterruptedException) {
                synchronized(workers) { workers.forEach { it.interrupt() } }
            } catch (_: Exception) {
            } finally {
                running = false
                status = if (completed) "Đã tải xong" else "Đã dừng"
                onFinish(completed)
            }
        }.also { it.isDaemon = true; it.start() }
    }

    @Throws(InterruptedException::class)
    private fun pause(ms: Long) {
        if (ms <= 0) return
        var left = ms
        while (left > 0 && !cancel) {
            val s = min(left, 500L)
            Thread.sleep(s)
            left -= s
        }
    }
}
