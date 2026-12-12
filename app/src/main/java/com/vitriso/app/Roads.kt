package com.vitriso.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class RouteResult(val points: List<LL>, val meters: Double, val seconds: Double)

/** Đường đi nhiều chặng: [roadLegs] trên tổng số [legs] chặng đi theo đường thật, còn lại là chim bay. */
data class MultiRoute(val points: List<LL>, val meters: Double, val roadLegs: Int, val legs: Int)

/**
 * Khoảng cách và đường đi cho XE MÁY theo đường thật, lấy từ máy chủ Valhalla
 * (costing "motorcycle": tôn trọng đường một chiều, đường cấm xe máy, hẻm xe máy đi được).
 * Mất mạng hoặc máy chủ lỗi thì trả về null, app dùng đường chim bay.
 */
object Roads {
    private const val BASE = "https://valhalla1.openstreetmap.de"
    private const val COSTING = "motorcycle"

    private fun post(path: String, body: JSONObject): String {
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 25000
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", "ViTriSo/1.0")
        try {
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (c.responseCode != 200) throw IOException("HTTP " + c.responseCode)
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun locs(pts: List<LL>, radius: Int? = null): JSONArray {
        val a = JSONArray()
        pts.forEach {
            val o = JSONObject().put("lat", it.lat).put("lon", it.lng)
            // Cho phép "bắt" vào đường gần nhất trong bán kính (điểm lưu hơi lệch khỏi đường)
            if (radius != null) o.put("radius", radius)
            a.put(o)
        }
        return a
    }

    /**
     * Ma trận khoảng cách (mét) theo đường xe máy; null nếu lỗi/mất mạng.
     * Cặp không đi tới được thì dùng đường chim bay nhân 1.3.
     */
    fun table(pts: List<LL>): Array<DoubleArray>? {
        return try {
            val body = JSONObject()
                .put("sources", locs(pts))
                .put("targets", locs(pts))
                .put("costing", COSTING)
                .put("units", "kilometers")
            val rows = JSONObject(post("/sources_to_targets", body)).getJSONArray("sources_to_targets")
            val n = pts.size
            Array(n) { i ->
                val row = rows.getJSONArray(i)
                DoubleArray(n) { k ->
                    val km = row.optJSONObject(k)?.optDouble("distance", Double.NaN) ?: Double.NaN
                    if (km.isNaN()) Geo.haversine(pts[i], pts[k]) * 1.3 else km * 1000.0
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Đường đi xe máy qua các điểm theo thứ tự; null nếu lỗi/mất mạng. */
    fun route(pts: List<LL>): RouteResult? {
        return try {
            val body = JSONObject()
                .put("locations", locs(pts, 50))
                .put("costing", COSTING)
                .put("directions_options", JSONObject().put("units", "kilometers"))
            val trip = JSONObject(post("/route", body)).getJSONObject("trip")
            val legs = trip.getJSONArray("legs")
            val points = ArrayList<LL>()
            for (i in 0 until legs.length()) {
                points.addAll(decode(legs.getJSONObject(i).getString("shape")))
            }
            val summary = trip.getJSONObject("summary")
            RouteResult(points, summary.getDouble("length") * 1000.0, summary.getDouble("time"))
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Đường đi qua các điểm theo thứ tự. Thử một lần cho cả chuỗi; nếu lỗi (thường vì một điểm
     * không đi được bằng xe máy) thì tính từng chặng: chặng nào lỗi mới dùng đường chim bay,
     * các chặng còn lại vẫn theo đường thật.
     */
    fun routeAll(pts: List<LL>): MultiRoute {
        if (pts.size < 2) return MultiRoute(pts, 0.0, 0, 0)
        route(pts)?.let { return MultiRoute(it.points, it.meters, pts.size - 1, pts.size - 1) }
        val out = ArrayList<LL>()
        var meters = 0.0
        var ok = 0
        for (i in 0 until pts.size - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            val r = route(listOf(a, b))
            if (r != null && r.points.isNotEmpty()) {
                out.addAll(r.points)
                meters += r.meters
                ok++
            } else {
                if (out.isEmpty()) out.add(a)
                out.add(b)
                meters += Geo.haversine(a, b)
            }
        }
        return MultiRoute(out, meters, ok, pts.size - 1)
    }

    /** Giải mã polyline (độ chính xác 1e-6) của Valhalla. */
    private fun decode(s: String): List<LL> {
        val out = ArrayList<LL>()
        var index = 0
        var lat = 0
        var lng = 0
        while (index < s.length) {
            var result = 0
            var shift = 0
            var b = 0
            do {
                b = s[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            lat += if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)

            result = 0
            shift = 0
            do {
                b = s[index++].code - 63
                result = result or ((b and 0x1f) shl shift)
                shift += 5
            } while (b >= 0x20)
            lng += if ((result and 1) != 0) (result shr 1).inv() else (result shr 1)

            out.add(LL(lat / 1e6, lng / 1e6))
        }
        return out
    }
}
