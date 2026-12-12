package com.vitriso.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * Đồng bộ vị trí đã lưu (số, tên, tọa độ, ảnh) giữa các app dùng chung "Mã đồng bộ":
 *  - Qua internet: Firebase Firestore (REST), nằm trong rooms/<mã băm>/...
 *  - Cùng Wi-Fi (LAN): tự tìm nhau bằng UDP broadcast rồi trao đổi trực tiếp qua TCP.
 * Bản ghi nào sửa sau cùng thì thắng; xóa được ghi nhớ để bên kia cũng xóa theo.
 */
class Sync(private val ctx: Context, private val db: Db) {

    companion object {
        private const val PROJECT = "chiasevitrigiaohang"
        private const val API_KEY = "AIzaSyCjgriqpySXgOljuCkXIlYExoyHJekgi7I"
        private const val BASE = "https://firestore.googleapis.com/v1/projects/$PROJECT/databases/(default)/documents"
        private const val UDP_PORT = 45873
        private const val PROTO = "VITRISYNC1"
        private val SAFE_NAME = Regex("[A-Za-z0-9._-]+")
    }

    private val prefs = ctx.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val myId = java.util.UUID.randomUUID().toString().take(8)
    private val lock = Any()
    private val photosDir = File(ctx.filesDir, "photos").also { it.mkdirs() }

    /** Gọi trên luồng chính khi dữ liệu máy này vừa được đồng bộ thay đổi. */
    var onChanged: (() -> Unit)? = null

    @Volatile private var cloudStatus = "chưa chạy"
    @Volatile private var lanStatus = "chưa chạy"

    var code: String
        get() = prefs.getString("code", "") ?: ""
        set(v) {
            prefs.edit().putString("code", v.trim()).apply()
            lastCloudStamp = ""
            peerStamp.clear()
        }

    fun enabled() = code.isNotEmpty()

    fun statusText(): String = "Internet: $cloudStatus\nCùng Wi-Fi: $lanStatus"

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
    @Volatile private var lastCloudStamp = ""
    @Volatile private var lastCloudTry = 0L
    private val peerStamp = HashMap<String, String>()
    private val peerLast = HashMap<String, Long>()

    fun start() {
        if (running || !enabled()) return
        running = true
        startLan()
        val sch = Executors.newSingleThreadScheduledExecutor()
        scheduler = sch
        sch.scheduleWithFixedDelay({ try { tick() } catch (_: Throwable) {} }, 1, 5, TimeUnit.SECONDS)
    }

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

    /** Đồng bộ ngay lập tức (nút "Đồng bộ ngay"). */
    fun syncNow() {
        if (!enabled()) return
        lastCloudStamp = ""
        lastCloudTry = 0
        peerLast.clear()
        peerStamp.clear()
        if (!running) start()
    }

    private fun notifyChanged() {
        main.post { onChanged?.invoke() }
    }

    private fun tick() {
        val now = System.currentTimeMillis()
        val stamp = db.syncStamp()
        if (stamp != lastCloudStamp || now - lastCloudTry > 60_000) {
            if (now - lastCloudTry > 4_000) cloudSync()
        }
        announce()
    }

    // ------------------------------------------------------------------ snapshot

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
        val da = JSONArray()
        for ((phone, at) in db.syncTombstones()) {
            val j = JSONObject()
            j.put("phone", phone)
            j.put("at", at)
            da.put(j)
        }
        o.put("deleted", da)
        return o
    }

    /** Trộn dữ liệu nhận được vào máy. Trả true nếu máy có thay đổi. */
    private fun merge(o: JSONObject): Boolean {
        var changed = false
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
                if (db.applyRemotePlace(sp)) changed = true
            }
            val da = o.optJSONArray("deleted")
            if (da != null) for (i in 0 until da.length()) {
                val j = da.optJSONObject(i) ?: continue
                val phone = j.optString("phone")
                if (phone.isBlank()) continue
                val files = db.applyRemoteDelete(phone, j.optLong("at", 0))
                if (files != null) {
                    changed = true
                    files.forEach { File(photosDir, File(it).name).delete() }
                }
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

    // ------------------------------------------------------------------ INTERNET (Firestore)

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
    private fun fDbl(f: JSONObject, k: String): Double {
        val v = f.optJSONObject(k) ?: return Double.NaN
        return if (v.has("doubleValue")) v.optDouble("doubleValue", Double.NaN)
        else v.optString("integerValue").toDoubleOrNull() ?: Double.NaN
    }

    private fun lastSegment(name: String) = URLDecoder.decode(name.substringAfterLast('/'), "UTF-8")

    private fun listDocs(collection: String, mask: Boolean): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        var token: String? = null
        do {
            var url = "$BASE/rooms/${room()}/$collection?pageSize=300&key=$API_KEY"
            if (mask) url += "&mask.fieldPaths=x"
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

    private fun placeWrite(phone: String, name: String, lat: Double, lng: Double, photo: String?, updated: Long, deleted: Boolean): JSONObject {
        val f = JSONObject()
        f.put("name", JSONObject().put("stringValue", name))
        f.put("lat", JSONObject().put("doubleValue", lat))
        f.put("lng", JSONObject().put("doubleValue", lng))
        f.put("photo", JSONObject().put("stringValue", photo ?: ""))
        f.put("updated", JSONObject().put("integerValue", updated.toString()))
        f.put("deleted", JSONObject().put("booleanValue", deleted))
        return JSONObject().put("update", JSONObject().put("name", docName("places/$phone")).put("fields", f))
    }

    private fun cloudSync() {
        lastCloudTry = System.currentTimeMillis()
        try {
            var down = 0
            var up = 0
            // 1) kéo dữ liệu từ internet về máy
            val remote = HashMap<String, Long>()
            val docs = listDocs("places", false)
            val snap = JSONObject()
            val pa = JSONArray()
            val da = JSONArray()
            for (d in docs) {
                val phone = lastSegment(d.optString("name"))
                val f = d.optJSONObject("fields") ?: continue
                val updated = fLong(f, "updated")
                remote[phone] = updated
                if (f.optJSONObject("deleted")?.optBoolean("booleanValue", false) == true) {
                    da.put(JSONObject().put("phone", phone).put("at", updated))
                } else {
                    pa.put(
                        JSONObject().put("phone", phone).put("name", fStr(f, "name") ?: phone)
                            .put("lat", fDbl(f, "lat")).put("lng", fDbl(f, "lng"))
                            .put("photo", fStr(f, "photo") ?: "").put("updated", updated)
                    )
                }
            }
            snap.put("places", pa).put("deleted", da)
            if (merge(snap)) {
                down++
                notifyChanged()
            }
            // 2) đẩy dữ liệu mới của máy lên internet
            val writes = JSONArray()
            synchronized(lock) {
                for (p in db.syncPlaces()) {
                    if (p.phone.contains('/')) continue
                    val r = remote[p.phone]
                    if (r == null || r < p.updated) {
                        writes.put(placeWrite(p.phone, p.name, p.lat, p.lng, p.photo, p.updated, false))
                    }
                }
                for ((phone, at) in db.syncTombstones()) {
                    if (phone.contains('/')) continue
                    val r = remote[phone]
                    if (r == null || r < at) writes.put(placeWrite(phone, phone, 0.0, 0.0, null, at, true))
                }
            }
            var i = 0
            while (i < writes.length()) {
                val chunk = JSONArray()
                for (k in i until minOf(i + 100, writes.length())) chunk.put(writes.get(k))
                commit(chunk)
                up += chunk.length()
                i += 100
            }
            // 3) ảnh
            val remotePhotos = listDocs("photos", true).map { lastSegment(it.optString("name")) }.toHashSet()
            var uploaded = 0
            for (p in db.syncPlaces()) {
                val names = p.photo?.split(",")?.filter { it.isNotBlank() } ?: continue
                for (n in names) {
                    if (!SAFE_NAME.matches(n) || n in remotePhotos || uploaded >= 8) continue
                    val f = File(photosDir, n)
                    if (!f.isFile) continue
                    val b64 = encodeForCloud(f) ?: continue
                    val fields = JSONObject().put("data", JSONObject().put("stringValue", b64))
                    val w = JSONObject().put("update", JSONObject().put("name", docName("photos/$n")).put("fields", fields))
                    commit(JSONArray().put(w))
                    uploaded++
                }
            }
            var gotPhoto = 0
            for (n in missingPhotos()) {
                if (n !in remotePhotos || gotPhoto >= 15) continue
                val o = JSONObject(http("GET", "$BASE/rooms/${room()}/photos/$n?key=$API_KEY", null))
                val b64 = o.optJSONObject("fields")?.let { fStr(it, "data") } ?: continue
                val bytes = Base64.decode(b64, Base64.NO_WRAP)
                val tmp = File(photosDir, "$n.part")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(File(photosDir, n))) tmp.delete()
                gotPhoto++
            }
            if (gotPhoto > 0) notifyChanged()
            lastCloudStamp = db.syncStamp()
            val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
            cloudStatus = "đã đồng bộ lúc $t (nhận ${down}, gửi ${up}, ảnh ↑$uploaded ↓$gotPhoto)"
        } catch (e: Exception) {
            val m = e.message ?: e.javaClass.simpleName
            cloudStatus = when {
                m.contains("HTTP 403") -> "bị chặn (403): kiểm tra Quy tắc (Rules) của Firestore"
                m.contains("HTTP 404") || m.contains("NOT_FOUND") -> "chưa tạo Firestore Database trong Firebase"
                m.contains("Unable to resolve") || m.contains("timed out") || m.contains("Failed to connect") -> "không có internet"
                else -> m.take(120)
            }
        }
    }

    private fun encodeForCloud(f: File): String? {
        return try {
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            BitmapFactory.decodeFile(f.path, o)
            if (o.outWidth <= 0) return null
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / sample > 2000) sample *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = sample
            var bmp = BitmapFactory.decodeFile(f.path, o2) ?: return null
            val rot = when (ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (rot != 0f) {
                val m = Matrix()
                m.postRotate(rot)
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            }
            val longSide = maxOf(bmp.width, bmp.height)
            if (longSide > 1280) {
                val k = 1280f / longSide
                bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true)
            }
            for (q in intArrayOf(75, 60, 45)) {
                val bo = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, q, bo)
                if (bo.size() <= 650_000) return Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP)
            }
            null
        } catch (e: Exception) {
            null
        }
    }

    // ------------------------------------------------------------------ CÙNG WI-FI (LAN)

    private fun startLan() {
        try {
            val srv = ServerSocket(0)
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
            lanStatus = "không mở được cổng: ${e.message}"
            return
        }
        try {
            val sock = DatagramSocket(null)
            sock.reuseAddress = true
            sock.broadcast = true
            sock.bind(InetSocketAddress(UDP_PORT))
            udp = sock
            lanStatus = "đang tìm máy khác trong mạng…"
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
            lanStatus = "không nghe được mạng nội bộ: ${e.message}"
        }
    }

    private fun broadcastAddrs(): List<InetAddress> {
        val out = ArrayList<InetAddress>()
        try {
            out.add(InetAddress.getByName("255.255.255.255"))
            val wm = ctx.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            @Suppress("DEPRECATION")
            val d = wm?.dhcpInfo
            if (d != null && d.ipAddress != 0 && d.netmask != 0) {
                val b = (d.ipAddress and d.netmask) or d.netmask.inv()
                out.add(
                    InetAddress.getByAddress(
                        byteArrayOf(
                            (b and 0xff).toByte(), (b shr 8 and 0xff).toByte(),
                            (b shr 16 and 0xff).toByte(), (b shr 24 and 0xff).toByte()
                        )
                    )
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    private fun announce() {
        val sock = udp ?: return
        val port = server?.localPort ?: return
        val data = "$PROTO|${lanHash()}|$myId|$port".toByteArray()
        for (a in broadcastAddrs()) {
            try {
                sock.send(DatagramPacket(data, data.size, a, UDP_PORT))
            } catch (_: Exception) {
            }
        }
    }

    private fun onAnnounce(msg: String, ip: String) {
        val f = msg.split("|")
        if (f.size != 4 || f[0] != PROTO || f[1] != lanHash() || f[2] == myId) return
        val port = f[3].toIntOrNull() ?: return
        val now = System.currentTimeMillis()
        val stamp = db.syncStamp()
        val last = peerLast[ip] ?: 0L
        val changed = peerStamp[ip] != stamp
        val iAmInitiator = myId < f[2]
        if (now - last < 3_000) return
        if (!(changed || (iAmInitiator && now - last > 20_000))) return
        peerLast[ip] = now
        pool.execute { syncWithPeer(ip, port) }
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

    private fun lanDone(peer: String, changed: Boolean) {
        peerStamp[peer] = db.syncStamp()
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        lanStatus = "đã đồng bộ với máy $peer lúc $t"
        if (changed) notifyChanged()
    }

    private fun syncWithPeer(ip: String, port: Int) {
        try {
            Socket().use { s ->
                s.connect(InetSocketAddress(ip, port), 5000)
                s.soTimeout = 30000
                val out = DataOutputStream(s.getOutputStream().buffered())
                val inp = DataInputStream(s.getInputStream().buffered())
                out.writeUTF(PROTO)
                out.writeUTF(lanHash())
                writeBig(out, snapshot().toString())
                out.flush()
                if (inp.readUTF() != "OK") throw RuntimeException("mã đồng bộ không khớp")
                var changed = merge(JSONObject(readBig(inp)))
                val needB = readList(inp)
                writeList(out, missingPhotos())
                sendFiles(out, needB)
                if (receiveFiles(inp) > 0) changed = true
                lanDone(ip, changed)
            }
        } catch (e: Exception) {
            lanStatus = "lỗi với máy $ip: ${e.message}"
        }
    }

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
                var changed = merge(JSONObject(readBig(inp)))
                out.writeUTF("OK")
                writeBig(out, snapshot().toString())
                writeList(out, missingPhotos())
                out.flush()
                val needA = readList(inp)
                if (receiveFiles(inp) > 0) changed = true
                sendFiles(out, needA)
                lanDone(s.inetAddress.hostAddress ?: "?", changed)
            }
        } catch (e: Exception) {
            lanStatus = "lỗi khi nhận từ máy khác: ${e.message}"
        }
    }
}
