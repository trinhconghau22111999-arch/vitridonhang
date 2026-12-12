package com.vitriso.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Đồng bộ MỘT CHIỀU: các máy phụ (vitridonhang2) gửi vị trí đã lưu (số, tên, tọa độ, ảnh) sang
 * máy chính (vitridonhang) dùng chung "Mã đồng bộ". Máy chính KHÔNG gửi gì sang máy phụ.
 *
 *  - Firebase Firestore chỉ làm CẦU NỐI TÌM NHAU: máy chính ghi "tôi ở IP:cổng này" vào
 *    rooms/<mã băm>/peers/<id>; máy phụ đọc ra rồi nối thẳng TCP qua cùng Wi-Fi để gửi dữ liệu.
 *    Không có vị trí / ảnh nào được đưa lên Firebase. (Máy chính còn phát UDP để máy phụ tìm
 *    thấy cả khi không có internet.)
 *  - Máy phụ thêm / sửa vị trí thì máy chính nhận theo (bản sửa sau cùng thắng).
 *  - XÓA chỉ xóa ở máy đang xóa, không lan sang máy khác.
 *  - Chạy trong SyncService (dịch vụ nền) nên không cần mở app.
 */
class Sync(private val ctx: Context, private val db: Db) {

    companion object {
        private const val PROJECT = "chiasevitrigiaohang"
        private const val API_KEY = "AIzaSyCjgriqpySXgOljuCkXIlYExoyHJekgi7I"
        private const val BASE = "https://firestore.googleapis.com/v1/projects/$PROJECT/databases/(default)/documents"
        const val DEFAULT_CODE = "xulyGHN"
        private const val UDP_PORT = 45873
        private const val TCP_PORT = 45874
        private const val PROTO = "VITRISYNC2"
        private const val REGISTRY_EVERY = 30_000L
        private val SAFE_NAME = Regex("[A-Za-z0-9._-]+")
    }

    private class Net(val ip: String, val addr: Int, val prefix: Int) {
        val mask: Int get() = if (prefix <= 0) 0 else (-1 shl (32 - prefix.coerceAtMost(32)))
    }

    private class Peer(var ip: String, var port: Int) {
        @Volatile var seenAt = System.currentTimeMillis()
        @Volatile var lastTry = 0L
        @Volatile var stamp = ""
        @Volatile var fails = 0
        val busy = AtomicBoolean(false)
    }

    private val prefs = ctx.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()

    /** vitridonhang (com.vitriso.app) là máy CHÍNH, nối được nhiều máy phụ; vitridonhang2 là máy PHỤ, chỉ nối với máy chính. */
    private val role: String = if (ctx.packageName == "com.vitriso.app") "main" else "sub"
    val isMain: Boolean get() = role == "main"
    private val photosDir = File(ctx.filesDir, "photos").also { it.mkdirs() }

    /** Mã riêng của bản cài này, giữ nguyên qua các lần mở app (để danh sách Firebase không bị rác). */
    private val myId: String = prefs.getString("myId", null) ?: java.util.UUID.randomUUID().toString().take(12).also {
        prefs.edit().putString("myId", it).apply()
    }

    /** Gọi trên luồng chính khi dữ liệu máy này vừa được đồng bộ thay đổi. */
    @Volatile var onChanged: (() -> Unit)? = null

    @Volatile private var cloudError = ""
    @Volatile private var lanError = ""
    @Volatile private var lastRecvAt = 0L
    @Volatile private var lastRecvCount = 0
    private val subSeen = ConcurrentHashMap<String, Long>()

    var code: String
        // Mặc định "xulyGHN". Chỉ khi người dùng bấm "Tắt đồng bộ" (cờ off) mới thật sự tắt.
        get() {
            if (prefs.getBoolean("off", false)) return ""
            return (prefs.getString("code", "") ?: "").ifEmpty { DEFAULT_CODE }
        }
        set(v) {
            val t = v.trim()
            prefs.edit().putBoolean("off", t.isEmpty()).putString("code", t).apply()
            lastRegistry = 0
            peers.clear()
            subSeen.clear()
        }

    fun enabled() = code.isNotEmpty()

    fun statusText(): String {
        if (!isMain) return "Đồng bộ chạy nền, tự gửi vị trí sang máy chính."
        val now = System.currentTimeMillis()
        val n = subSeen.values.count { now - it < 90_000 }
        val total = prefs.getInt("recv", 0)
        var t = "Đang kết nối với $n máy phụ\nĐã nhận $total vị trí từ máy phụ"
        if (lastRecvAt > 0) {
            val hm = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(lastRecvAt))
            t += " (gần nhất +$lastRecvCount lúc $hm)"
        }
        if (cloudError.isNotEmpty()) t += "\nFirebase: $cloudError"
        if (lanError.isNotEmpty()) t += "\nWi-Fi: $lanError"
        return t
    }

    private fun sha(s: String) =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun room() = sha("vitriso-cloud:" + code).take(32)
    private fun lanHash() = sha("vitriso-lan:" + code).take(32)

    // ------------------------------------------------------------------ vòng đời

    private var scheduler: ScheduledExecutorService? = null
    private val pool = Executors.newCachedThreadPool()
    @Volatile private var running = false
    private var udp: DatagramSocket? = null
    private var server: ServerSocket? = null
    @Volatile private var lastRegistry = 0L
    @Volatile private var lastIp = ""
    private val registryBusy = AtomicBoolean(false)
    private val peers = ConcurrentHashMap<String, Peer>()

    @Synchronized
    fun start() {
        if (running || !enabled()) return
        running = true
        startLan()
        val sch = Executors.newSingleThreadScheduledExecutor()
        scheduler = sch
        sch.scheduleWithFixedDelay({ try { tick() } catch (_: Throwable) {} }, 1, 5, TimeUnit.SECONDS)
    }

    @Synchronized
    fun stop() {
        running = false
        scheduler?.shutdownNow()
        scheduler = null
        try { udp?.close() } catch (_: Exception) {}
        try { server?.close() } catch (_: Exception) {}
        udp = null
        server = null
    }

    fun restart() {
        stop()
        start()
    }

    /** Đồng bộ ngay lập tức (nút "Lưu & đồng bộ"). */
    fun syncNow() {
        if (!enabled()) return
        lastRegistry = 0
        for (p in peers.values) {
            p.stamp = ""
            p.lastTry = 0
            p.fails = 0
        }
        if (!running) start()
    }

    private fun notifyChanged() {
        main.post { onChanged?.invoke() }
    }

    private fun tick() {
        val now = System.currentTimeMillis()
        val ip = localNet()?.ip ?: ""
        if (now - lastRegistry > REGISTRY_EVERY || ip != lastIp) {
            lastRegistry = now
            lastIp = ip
            pool.execute { registry() }
        }
        if (isMain) {
            announce()
        } else {
            for ((id, p) in peers) {
                if (now - p.seenAt > 15 * 60_000L) { peers.remove(id); continue }
                maybeSync(id, p)
            }
        }
    }

    // ------------------------------------------------------------------ snapshot

    /** Chỉ gửi vị trí đang có; lệnh xóa KHÔNG được gửi đi (xóa chỉ có tác dụng ở máy này). */
    private fun snapshot(): JSONObject {
        val o = JSONObject()
        val pa = JSONArray()
        for (p in db.syncPlaces()) {
            val j = JSONObject()
            j.put("phone", p.phone)
            j.put("name", p.name)
            j.put("lat", p.lat)
            j.put("lng", p.lng)
            j.put("photo", p.photo ?: "")
            j.put("updated", p.updated)
            pa.put(j)
        }
        o.put("places", pa)
        o.put("deleted", JSONArray())
        return o
    }

    /** Trộn vị trí nhận được vào máy (bỏ qua mọi lệnh xóa từ máy khác). Trả true nếu máy có thay đổi. */
    private fun merge(o: JSONObject): Int {
        var changed = 0
        synchronized(lock) {
            val pa = o.optJSONArray("places")
            if (pa != null) for (i in 0 until pa.length()) {
                val j = pa.optJSONObject(i) ?: continue
                val phone = j.optString("phone")
                val lat = j.optDouble("lat", Double.NaN)
                val lng = j.optDouble("lng", Double.NaN)
                if (phone.isBlank() || lat.isNaN() || lng.isNaN()) continue
                val sp = Db.SyncPlace(
                    phone, j.optString("name").ifBlank { phone }, lat, lng,
                    j.optString("photo").ifBlank { null }, j.optLong("updated", 0)
                )
                if (db.applyRemotePlace(sp)) changed++
            }
        }
        return changed
    }

    private fun missingPhotos(): List<String> {
        val out = LinkedHashSet<String>()
        for (p in db.syncPlaces()) {
            val names = p.photo?.split(",")?.filter { it.isNotBlank() } ?: continue
            for (n in names) if (SAFE_NAME.matches(n) && !File(photosDir, n).isFile) out.add(n)
        }
        return out.toList()
    }

    // ------------------------------------------------------------------ mạng nội bộ của máy này

    private fun ipToInt(s: String): Int? {
        val p = s.split(".")
        if (p.size != 4) return null
        var v = 0
        for (x in p) v = (v shl 8) or (x.toIntOrNull()?.takeIf { it in 0..255 } ?: return null)
        return v
    }

    private fun intToIp(v: Int) = "${v ushr 24 and 255}.${v ushr 16 and 255}.${v ushr 8 and 255}.${v and 255}"

    /** IP Wi-Fi (hoặc điểm phát Wi-Fi / cáp mạng) hiện tại của máy. Không có Wi-Fi thì null. */
    private fun localNet(): Net? {
        try {
            val ifs = NetworkInterface.getNetworkInterfaces() ?: return null
            for (ni in ifs) {
                if (!ni.isUp || ni.isLoopback) continue
                val n = ni.name.lowercase()
                if (!(n.startsWith("wlan") || n.startsWith("eth") || n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("br"))) continue
                for (ia in ni.interfaceAddresses) {
                    val a = ia.address
                    if (a !is Inet4Address || a.isLoopbackAddress) continue
                    val b = a.address
                    val v = ((b[0].toInt() and 255) shl 24) or ((b[1].toInt() and 255) shl 16) or
                        ((b[2].toInt() and 255) shl 8) or (b[3].toInt() and 255)
                    return Net(a.hostAddress ?: continue, v, ia.networkPrefixLength.toInt())
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    private fun sameSubnet(me: Net, ip: String): Boolean {
        val v = ipToInt(ip) ?: return false
        return (v and me.mask) == (me.addr and me.mask)
    }

    // ------------------------------------------------------------------ FIREBASE: chỉ để tìm nhau

    private fun http(method: String, url: String, body: String?): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15000
            c.readTimeout = 30000
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw RuntimeException("HTTP $code ${text.take(160)}")
            return text
        } finally {
            c.disconnect()
        }
    }

    private fun docName(path: String) = "projects/$PROJECT/databases/(default)/documents/rooms/${room()}/$path"

    private fun fStr(f: JSONObject, k: String): String? = f.optJSONObject(k)?.let { if (it.has("stringValue")) it.optString("stringValue") else null }
    private fun fLong(f: JSONObject, k: String): Long {
        val v = f.optJSONObject(k) ?: return 0
        return if (v.has("integerValue")) v.optString("integerValue").toLongOrNull() ?: 0 else v.optDouble("doubleValue", 0.0).toLong()
    }

    private fun lastSegment(name: String) = URLDecoder.decode(name.substringAfterLast('/'), "UTF-8")

    private fun listDocs(collection: String): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        var token: String? = null
        do {
            var url = "$BASE/rooms/${room()}/$collection?pageSize=300&key=$API_KEY"
            if (token != null) url += "&pageToken=" + URLEncoder.encode(token, "UTF-8")
            val o = JSONObject(http("GET", url, null))
            val docs = o.optJSONArray("documents")
            if (docs != null) for (i in 0 until docs.length()) out.add(docs.getJSONObject(i))
            token = o.optString("nextPageToken", "").ifEmpty { null }
        } while (token != null)
        return out
    }

    private fun commit(writes: JSONArray) {
        val body = JSONObject().put("writes", writes).toString()
        http("POST", "$BASE:commit?key=$API_KEY", body)
    }

    private fun updateTimeMs(s: String): Long {
        return try {
            val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US)
            f.timeZone = java.util.TimeZone.getTimeZone("UTC")
            f.parse(s.take(19))?.time ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    /**
     * Máy chính: báo "tôi ở IP:cổng này" lên Firebase.
     * Máy phụ: đọc danh sách, máy chính nào cùng Wi-Fi thì nối thẳng để gửi dữ liệu.
     */
    private fun registry() {
        if (!running || !registryBusy.compareAndSet(false, true)) return
        try {
            val now = System.currentTimeMillis()
            val me = localNet()
            if (isMain) {
                val port = server?.localPort ?: 0
                if (me != null && port > 0) {
                    val f = JSONObject()
                    f.put("ip", JSONObject().put("stringValue", me.ip))
                    f.put("port", JSONObject().put("integerValue", port.toString()))
                    f.put("seen", JSONObject().put("integerValue", now.toString()))
                    f.put("app", JSONObject().put("stringValue", ctx.packageName))
                    f.put("role", JSONObject().put("stringValue", "main"))
                    val w = JSONObject().put("update", JSONObject().put("name", docName("peers/$myId")).put("fields", f))
                    commit(JSONArray().put(w))
                }
            } else {
                val stale = JSONArray()
                for (d in listDocs("peers")) {
                    val id = lastSegment(d.optString("name"))
                    val upd = updateTimeMs(d.optString("updateTime"))
                    if (upd > 0 && now - upd > 7 * 24 * 3600_000L) {
                        stale.put(JSONObject().put("delete", d.optString("name")))
                        continue
                    }
                    val f = d.optJSONObject("fields") ?: continue
                    if (fStr(f, "role") != "main") continue
                    val pip = fStr(f, "ip") ?: continue
                    val pport = fLong(f, "port").toInt()
                    if (pport <= 0 || me == null || !sameSubnet(me, pip)) continue
                    consider(id, pip, pport, "main")
                }
                if (stale.length() > 0) try { commit(stale) } catch (_: Exception) {}
            }
            cloudError = ""
        } catch (e: Exception) {
            val m = e.message ?: e.javaClass.simpleName
            cloudError = when {
                m.contains("HTTP 403") -> "bị chặn (403): kiểm tra Quy tắc (Rules) của Firestore"
                m.contains("HTTP 404") || m.contains("NOT_FOUND") -> "chưa tạo Firestore Database trong Firebase"
                m.contains("Unable to resolve") || m.contains("timed out") || m.contains("Failed to connect") -> "không có internet (vẫn dò trong Wi-Fi được)"
                else -> m.take(120)
            }
        } finally {
            registryBusy.set(false)
        }
    }

    // ------------------------------------------------------------------ CÙNG WI-FI (LAN)

    /** Có máy khác (từ Firebase hoặc UDP) -> ghi nhớ rồi đồng bộ nếu cần. */
    private fun consider(id: String, ip: String, port: Int, peerRole: String) {
        if (id == myId) return
        // Chỉ máy phụ chủ động nối, và chỉ nối với máy chính; máy chính không nối ra ngoài
        if (isMain || peerRole != "main") return
        val p = peers.getOrPut(id) { Peer(ip, port) }
        if (p.ip != ip || p.port != port) {
            p.ip = ip
            p.port = port
            p.fails = 0
        }
        p.seenAt = System.currentTimeMillis()
        maybeSync(id, p)
    }

    private fun maybeSync(id: String, p: Peer) {
        if (!running) return
        val now = System.currentTimeMillis()
        if (now - p.lastTry < 3_000) return
        if (p.fails > 0 && now - p.lastTry < minOf(300_000L, 5_000L shl minOf(p.fails, 6))) return
        val changed = p.stamp != db.syncStamp()
        val due = now - p.lastTry > 30_000 // định kỳ để máy chính biết máy phụ còn kết nối
        if (!changed && !due) return
        if (!p.busy.compareAndSet(false, true)) return
        p.lastTry = now
        pool.execute {
            try {
                syncWithPeer(p)
            } finally {
                p.busy.set(false)
            }
        }
    }

    private fun startLan() {
        if (isMain) try {
            val srv = ServerSocket()
            srv.reuseAddress = true
            try {
                srv.bind(InetSocketAddress(TCP_PORT))
            } catch (_: Exception) {
                srv.bind(InetSocketAddress(0))
            }
            server = srv
            pool.execute {
                while (running && !srv.isClosed) {
                    try {
                        val s = srv.accept()
                        pool.execute { handleIncoming(s) }
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (e: Exception) {
            lanError = "không mở được cổng: ${e.message}"
            return
        }
        try {
            val sock = DatagramSocket(null)
            sock.reuseAddress = true
            sock.broadcast = true
            sock.bind(InetSocketAddress(UDP_PORT))
            udp = sock
            pool.execute {
                val buf = ByteArray(512)
                while (running && !sock.isClosed) {
                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        sock.receive(pkt)
                        onAnnounce(String(pkt.data, 0, pkt.length), pkt.address.hostAddress ?: continue)
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (e: Exception) {
            lanError = "không nghe được UDP (vẫn nối được qua Firebase): ${e.message}"
        }
    }

    private fun broadcastAddrs(): List<InetAddress> {
        val out = ArrayList<InetAddress>()
        try {
            out.add(InetAddress.getByName("255.255.255.255"))
            val me = localNet()
            if (me != null) out.add(InetAddress.getByName(intToIp(me.addr or me.mask.inv())))
        } catch (_: Exception) {
        }
        return out
    }

    private fun announce() {
        if (!isMain) return
        val sock = udp ?: return
        val port = server?.localPort ?: return
        val data = "$PROTO|${lanHash()}|$myId|$port|$role".toByteArray()
        for (a in broadcastAddrs()) {
            try {
                sock.send(DatagramPacket(data, data.size, a, UDP_PORT))
            } catch (_: Exception) {
            }
        }
    }

    private fun onAnnounce(msg: String, ip: String) {
        val f = msg.split("|")
        if (f.size != 5 || f[0] != PROTO || f[1] != lanHash() || f[2] == myId) return
        val port = f[3].toIntOrNull() ?: return
        consider(f[2], ip, port, f[4])
    }

    private fun writeBig(out: DataOutputStream, s: String) {
        val b = s.toByteArray(Charsets.UTF_8)
        out.writeInt(b.size)
        out.write(b)
    }

    private fun readBig(inp: DataInputStream): String {
        val n = inp.readInt()
        if (n < 0 || n > 64_000_000) throw RuntimeException("dữ liệu quá lớn")
        val b = ByteArray(n)
        inp.readFully(b)
        return String(b, Charsets.UTF_8)
    }

    private fun writeList(out: DataOutputStream, l: List<String>) {
        out.writeInt(l.size)
        l.forEach { out.writeUTF(it) }
    }

    private fun readList(inp: DataInputStream): List<String> {
        val n = inp.readInt()
        if (n < 0 || n > 100000) throw RuntimeException("danh sách lỗi")
        return List(n) { inp.readUTF() }
    }

    private fun sendFiles(out: DataOutputStream, names: List<String>) {
        val files = names.map { File(it).name }.filter { SAFE_NAME.matches(it) && File(photosDir, it).isFile }
        out.writeInt(files.size)
        for (n in files) {
            val f = File(photosDir, n)
            out.writeUTF(n)
            out.writeLong(f.length())
            f.inputStream().use { it.copyTo(out) }
        }
        out.flush()
    }

    /** Nhận ảnh, trả số ảnh mới chép vào máy. */
    private fun receiveFiles(inp: DataInputStream): Int {
        val n = inp.readInt()
        var got = 0
        for (i in 0 until n) {
            val name = File(inp.readUTF()).name
            var len = inp.readLong()
            val ok = SAFE_NAME.matches(name) && len in 0..40_000_000L
            val dst = File(photosDir, name)
            val tmp = File(photosDir, "$name.part")
            val os = if (ok && !dst.exists()) tmp.outputStream() else null
            val buf = ByteArray(16384)
            while (len > 0) {
                val r = inp.read(buf, 0, minOf(buf.size.toLong(), len).toInt())
                if (r < 0) throw RuntimeException("mất kết nối")
                os?.write(buf, 0, r)
                len -= r
            }
            os?.close()
            if (os != null) {
                if (tmp.renameTo(dst)) got++ else tmp.delete()
            }
        }
        return got
    }

    /** Máy phụ -> máy chính: gửi vị trí + ảnh; máy chính không gửi lại gì. */
    private fun syncWithPeer(p: Peer) {
        try {
            Socket().use { s ->
                s.connect(InetSocketAddress(p.ip, p.port), 4000)
                s.soTimeout = 30000
                val out = DataOutputStream(s.getOutputStream().buffered())
                val inp = DataInputStream(s.getInputStream().buffered())
                out.writeUTF(PROTO)
                out.writeUTF(lanHash())
                out.writeUTF(myId)
                writeBig(out, snapshot().toString())
                out.flush()
                if (inp.readUTF() != "OK") throw RuntimeException("mã đồng bộ không khớp")
                readBig(inp) // máy chính không gửi dữ liệu, bỏ qua
                val needB = readList(inp)
                writeList(out, emptyList())
                sendFiles(out, needB)
                receiveFiles(inp)
                p.stamp = db.syncStamp()
                p.fails = 0
            }
        } catch (e: Exception) {
            p.fails++
        }
    }

    /** Máy chính nhận dữ liệu từ máy phụ. Máy phụ không nhận kết nối nào (không mở cổng). */
    private fun handleIncoming(s: Socket) {
        try {
            s.use {
                s.soTimeout = 30000
                val out = DataOutputStream(s.getOutputStream().buffered())
                val inp = DataInputStream(s.getInputStream().buffered())
                if (inp.readUTF() != PROTO || inp.readUTF() != lanHash()) {
                    out.writeUTF("NO")
                    out.flush()
                    return
                }
                val subId = inp.readUTF()
                val n = merge(JSONObject(readBig(inp)))
                subSeen[subId] = System.currentTimeMillis()
                out.writeUTF("OK")
                writeBig(out, "{\"places\":[],\"deleted\":[]}")
                writeList(out, missingPhotos())
                out.flush()
                readList(inp)
                val photos = receiveFiles(inp)
                sendFiles(out, emptyList())
                if (n > 0) {
                    prefs.edit().putInt("recv", prefs.getInt("recv", 0) + n).apply()
                    lastRecvAt = System.currentTimeMillis()
                    lastRecvCount = n
                }
                if (n > 0 || photos > 0) notifyChanged()
            }
        } catch (e: Exception) {
            lanError = "lỗi khi nhận từ máy phụ: ${e.message}"
        }
    }
}
