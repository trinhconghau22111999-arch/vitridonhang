package com.vitriso.app

import org.osmdroid.tileprovider.modules.SqlTileWriter
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.MapTileIndex
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/**
 * Tải bản đồ offline theo đúng giới hạn của máy chủ OSM:
 * - chỉ 1 kết nối, mỗi ô cách nhau >= 1 giây (không tải dồn dập như CacheManager)
 * - ô đã có trong máy thì bỏ qua, không tải lại
 * - bị 429/403/5xx thì dừng chờ (theo Retry-After nếu có, không thì tăng dần) rồi tải tiếp,
 *   không bỏ cuộc cho tới khi tải xong hoặc người dùng bấm dừng
 */
object TileDownloader {
    private const val BASE_DELAY_MS = 1000L
    private const val MAX_DELAY_MS = 3000L
    private const val MAX_BACKOFF_MS = 10 * 60 * 1000L
    private const val EXPIRE_MS = 90L * 24 * 3600 * 1000

    @Volatile
    var total = 0
        private set
    @Volatile
    var done = 0
        private set
    @Volatile
    var running = false
        private set
    @Volatile
    var status: String = ""
        private set
    @Volatile private var cancel = false
    private var thread: Thread? = null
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
    }

    @Synchronized
    fun start(
        lat: Double, lon: Double, rKm: Int, zMin: Int, zMax: Int,
        source: OnlineTileSourceBase, ua: String, onFinish: (completed: Boolean) -> Unit
    ) {
        if (running) return
        cancel = false
        running = true
        done = 0
        status = "Đang chuẩn bị…"
        val list = tiles(lat, lon, rKm, zMin, zMax)
        total = list.size
        thread = Thread {
            var completed = false
            try {
                val w = writer ?: SqlTileWriter().also { writer = it }
                var delay = BASE_DELAY_MS
                for (idx in list) {
                    if (cancel) break
                    if (w.exists(source, idx)) { done++; continue }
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
                                    w.saveFile(source, idx, ByteArrayInputStream(bytes),
                                        System.currentTimeMillis() + EXPIRE_MS)
                                    done++
                                    status = "Đang tải"
                                    attempt = 0
                                    pause(delay)
                                    break
                                } else if (code == 404) {
                                    done++; break
                                } else {
                                    val ra = (c.getHeaderField("Retry-After")?.toLongOrNull() ?: 0L) * 1000
                                    wait = max(ra, min(30000L * (1L shl min(attempt, 5)), MAX_BACKOFF_MS))
                                    delay = min(delay + 500, MAX_DELAY_MS) // chậm lại thêm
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
                completed = !cancel
            } catch (_: InterruptedException) {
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
