package com.vitriso.app

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class LL(val lat: Double, val lng: Double)

object Geo {
    /** Khoảng cách đường chim bay, đơn vị mét. */
    fun haversine(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val r = 6371000.0
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = Math.toRadians(lat2 - lat1)
        val dl = Math.toRadians(lng2 - lng1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * asin(min(1.0, sqrt(a)))
    }

    fun haversine(a: LL, b: LL): Double = haversine(a.lat, a.lng, b.lat, b.lng)
}

/**
 * Tìm thứ tự đi qua TẤT CẢ các điểm sao cho tổng quãng đường NGẮN NHẤT,
 * xuất phát từ nút 0 (vị trí hiện tại), không cần quay về.
 * d là ma trận (n+1)x(n+1); nút 0 = vị trí hiện tại, nút i+1 = điểm thứ i.
 * Trả về thứ tự các chỉ số điểm (0..n-1).
 */
object Tsp {
    fun solve(d: Array<DoubleArray>): IntArray {
        val n = d.size - 1
        if (n <= 0) return IntArray(0)
        if (n == 1) return intArrayOf(0)
        return if (n <= 13) heldKarp(d, n) else heuristic(d, n)
    }

    // Tối ưu tuyệt đối (quy hoạch động Held-Karp)
    private fun heldKarp(d: Array<DoubleArray>, n: Int): IntArray {
        val full = (1 shl n) - 1
        val inf = Double.MAX_VALUE / 4
        val dp = Array(1 shl n) { DoubleArray(n) { inf } }
        val par = Array(1 shl n) { IntArray(n) { -1 } }
        for (j in 0 until n) dp[1 shl j][j] = d[0][j + 1]
        for (mask in 1..full) {
            for (j in 0 until n) {
                if ((mask and (1 shl j)) == 0) continue
                val cur = dp[mask][j]
                if (cur >= inf) continue
                for (k in 0 until n) {
                    if ((mask and (1 shl k)) != 0) continue
                    val nm = mask or (1 shl k)
                    val c = cur + d[j + 1][k + 1]
                    if (c < dp[nm][k]) {
                        dp[nm][k] = c
                        par[nm][k] = j
                    }
                }
            }
        }
        var best = 0
        for (j in 1 until n) if (dp[full][j] < dp[full][best]) best = j
        val order = IntArray(n)
        var mask = full
        var j = best
        for (i in n - 1 downTo 0) {
            order[i] = j
            val p = par[mask][j]
            mask = mask xor (1 shl j)
            j = p
        }
        return order
    }

    private fun cost(d: Array<DoubleArray>, o: List<Int>): Double {
        var c = d[0][o[0] + 1]
        for (i in 0 until o.size - 1) c += d[o[i] + 1][o[i + 1] + 1]
        return c
    }

    // Nhiều điểm: gần nhất + cải tiến 2-opt và Or-opt (rất sát tối ưu)
    private fun heuristic(d: Array<DoubleArray>, n: Int): IntArray {
        val used = BooleanArray(n)
        val o = ArrayList<Int>(n)
        var cur = 0
        for (i in 0 until n) {
            var b = -1
            var bd = Double.MAX_VALUE
            for (j in 0 until n) {
                if (!used[j] && d[cur][j + 1] < bd) {
                    bd = d[cur][j + 1]
                    b = j
                }
            }
            used[b] = true
            o.add(b)
            cur = b + 1
        }
        var best = cost(d, o)
        var improved = true
        var rounds = 0
        while (improved && rounds < 300) {
            improved = false
            rounds++
            // 2-opt: đảo một đoạn
            for (i in 0 until n - 1) {
                for (j in i + 1 until n) {
                    o.subList(i, j + 1).reverse()
                    val c = cost(d, o)
                    if (c < best - 1e-9) {
                        best = c
                        improved = true
                    } else {
                        o.subList(i, j + 1).reverse()
                    }
                }
            }
            // Or-opt: dời một điểm sang vị trí khác
            for (i in 0 until n) {
                for (p in 0 until n) {
                    if (p == i) continue
                    val x = o.removeAt(i)
                    o.add(p, x)
                    val c = cost(d, o)
                    if (c < best - 1e-9) {
                        best = c
                        improved = true
                    } else {
                        o.removeAt(p)
                        o.add(i, x)
                    }
                }
            }
        }
        return o.toIntArray()
    }
}
