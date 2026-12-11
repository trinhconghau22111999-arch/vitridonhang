package com.vitriso.app

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class RouteResult(val points: List<LL>, val meters: Double, val seconds: Double)

/** Gọi máy chủ OSRM công khai để lấy khoảng cách và đường đi theo đường thật. */
object Osrm {
    private const val BASE = "https://router.project-osrm.org"

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 25000
        c.setRequestProperty("User-Agent", "ViTriSo/1.0")
        try {
            if (c.responseCode != 200) throw IOException("HTTP " + c.responseCode)
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    private fun coords(pts: List<LL>): String =
        pts.joinToString(";") { "${it.lng},${it.lat}" }

    /** Ma trận khoảng cách (mét) theo đường thật; null nếu lỗi/mất mạng. */
    fun table(pts: List<LL>): Array<DoubleArray>? {
        return try {
            val j = JSONObject(get("$BASE/table/v1/driving/${coords(pts)}?annotations=distance"))
            if (j.optString("code") != "Ok") return null
            val arr = j.getJSONArray("distances")
            val n = pts.size
            Array(n) { i ->
                val row = arr.getJSONArray(i)
                DoubleArray(n) { k ->
                    if (row.isNull(k)) Geo.haversine(pts[i], pts[k]) * 1.3 else row.getDouble(k)
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Đường đi qua các điểm theo thứ tự; null nếu lỗi/mất mạng. */
    fun route(pts: List<LL>): RouteResult? {
        return try {
            val j = JSONObject(
                get("$BASE/route/v1/driving/${coords(pts)}?overview=full&geometries=geojson")
            )
            if (j.optString("code") != "Ok") return null
            val r = j.getJSONArray("routes").getJSONObject(0)
            val cs = r.getJSONObject("geometry").getJSONArray("coordinates")
            val list = ArrayList<LL>(cs.length())
            for (i in 0 until cs.length()) {
                val c = cs.getJSONArray(i)
                list.add(LL(c.getDouble(1), c.getDouble(0)))
            }
            RouteResult(list, r.getDouble("distance"), r.getDouble("duration"))
        } catch (e: Exception) {
            null
        }
    }
}
