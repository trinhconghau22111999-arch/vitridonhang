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
 * Tìm thứ tự đi qua TẤT CẢ các điểm, xuất phát từ nút 0 (vị trí hiện tại).
 * Mỗi đoạn đường được nhân với số đơn xe CÒN PHẢI GIAO (+1): lúc xe còn nhiều hàng, nặng
 * thì đoạn đi tốn "nặng" hơn -> điểm gần, cụm đông được giao TRƯỚC, điểm xa, thưa giao SAU,
 * và các điểm sát nhau được nối liền nhau thay vì nhảy qua lại.
 * d là ma trận (n+1)x(n+1); nút 0 = vị trí hiện tại, nút i+1 = điểm thứ i.
 * Trả về thứ tự các chỉ số điểm (0..n-1).
 */
object Tsp {
    /**
     * d[0] = điểm xuất phát, d[1..n] = các điểm giao.
     * [closed] = true: d có thêm nút CUỐI (d[n+1]) là điểm kết thúc cố định; tuyến đi từ nút 0,
     * qua hết các điểm giao rồi về nút kết thúc (tuyến vòng). Trả về thứ tự các điểm giao (0..n-1).
     */
    fun solve(d: Array<DoubleArray>, closed: Boolean = false): IntArray {
        val n = d.size - (if (closed) 2 else 1)
        val end = if (closed) d.size - 1 else -1
        if (n <= 0) return IntArray(0)
        if (n == 1) return intArrayOf(0)
        return if (n <= 15) heldKarp(d, n, end) else heuristic(d, n, end)
    }

    /** Điểm chèn thêm vào một chặng mà phát sinh không quá ngần này mét thì coi là "nằm sẵn trên đường đi". */
    private const val PASS_BY = 20.0

    /**
     * Điểm nằm sẵn trên đường đi (chèn vào chặng trước đó chỉ tốn thêm <= 20 m, và tổng tuyến không dài thêm)
     * thì dời lên giao ngay lần đầu xe đi ngang qua, thay vì để đến lần đi qua sau. Điểm phải rẽ xa (lệch đường
     * hơn 20 m) giữ nguyên chỗ, không bị kéo lên.
     * [end] = nút kết thúc của tuyến vòng (hoặc -1). Trả về thứ tự mới.
     */
    fun pullEarly(d: Array<DoubleArray>, seq: List<Int>, end: Int): List<Int> {
        val o = ArrayList(seq)
        var moved = true
        var guard = 0
        while (moved && guard++ < 5) {
            moved = false
            var pos = 1
            while (pos < o.size) {
                val k = o[pos]
                val nk = k + 1
                val prevNode = o[pos - 1] + 1
                val nextNode = if (pos + 1 < o.size) o[pos + 1] + 1 else end
                val removeSaving =
                    if (nextNode >= 0) d[prevNode][nk] + d[nk][nextNode] - d[prevNode][nextNode]
                    else d[prevNode][nk]
                var slot = -1
                for (q in 0 until pos) {
                    val a = if (q == 0) 0 else o[q - 1] + 1
                    val b = o[q] + 1
                    val ins = d[a][nk] + d[nk][b] - d[a][b]
                    if (ins <= PASS_BY && ins - removeSaving <= 5.0) {
                        slot = q
                        break
                    }
                }
                if (slot >= 0) {
                    o.removeAt(pos)
                    o.add(slot, k)
                    moved = true
                }
                pos++
            }
        }
        return o
    }

    // Tối ưu tuyệt đối (quy hoạch động Held-Karp)
    private fun heldKarp(d: Array<DoubleArray>, n: Int, end: Int): IntArray {
        val full = (1 shl n) - 1
        val inf = Double.MAX_VALUE / 4
        val dp = Array(1 shl n) { DoubleArray(n) { inf } }
        val par = Array(1 shl n) { IntArray(n) { -1 } }
        for (j in 0 until n) dp[1 shl j][j] = d[0][j + 1] * (n + 1)
        for (mask in 1..full) {
            for (j in 0 until n) {
                if ((mask and (1 shl j)) == 0) continue
                val cur = dp[mask][j]
                if (cur >= inf) continue
                for (k in 0 until n) {
                    if ((mask and (1 shl k)) != 0) continue
                    val nm = mask or (1 shl k)
                    val c = cur + d[j + 1][k + 1] * (n - Integer.bitCount(mask) + 1)
                    if (c < dp[nm][k]) {
                        dp[nm][k] = c
                        par[nm][k] = j
                    }
                }
            }
        }
        fun fin(j: Int) = dp[full][j] + (if (end >= 0) d[j + 1][end] else 0.0)
        var best = 0
        for (j in 1 until n) if (fin(j) < fin(best)) best = j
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

    /** Chi phí có trọng số: đoạn thứ i (i = số điểm đã giao trước đó) nhân với (n - i + 1) đơn còn trên xe. */
    private fun cost(d: Array<DoubleArray>, o: List<Int>, end: Int): Double {
        val n = o.size
        var c = d[0][o[0] + 1] * (n + 1)
        for (i in 0 until n - 1) c += d[o[i] + 1][o[i + 1] + 1] * (n - i)
        if (end >= 0) c += d[o[n - 1] + 1][end]
        return c
    }

    /** Tuyến tham lam: đi điểm gần nhất chưa qua, bắt đầu từ điểm xuất phát s. */
    private fun greedy(d: Array<DoubleArray>, n: Int, s: Int): ArrayList<Int> {
        val used = BooleanArray(n)
        val o = ArrayList<Int>(n)
        used[s] = true
        o.add(s)
        var cur = s + 1
        for (step in 1 until n) {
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
        return o
    }

    /** Cải tiến tuyến bằng 2-opt (đảo đoạn) và Or-opt (dời một điểm) cho tới khi không giảm được nữa. */
    private fun improve(d: Array<DoubleArray>, n: Int, o: ArrayList<Int>, end: Int): ArrayList<Int> {
        var best = cost(d, o, end)
        var improved = true
        var rounds = 0
        while (improved && rounds < 300) {
            improved = false
            rounds++
            for (i in 0 until n - 1) {
                for (j in i + 1 until n) {
                    o.subList(i, j + 1).reverse()
                    val c = cost(d, o, end)
                    if (c < best - 1e-9) {
                        best = c
                        improved = true
                    } else {
                        o.subList(i, j + 1).reverse()
                    }
                }
            }
            for (i in 0 until n) {
                for (p in 0 until n) {
                    if (p == i) continue
                    val x = o.removeAt(i)
                    o.add(p, x)
                    val c = cost(d, o, end)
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
        return o
    }

    // Nhiều điểm: thử nhiều điểm xuất phát (6 điểm gần vị trí hiện tại nhất), giữ tuyến ngắn nhất
    private fun heuristic(d: Array<DoubleArray>, n: Int, end: Int): IntArray {
        val starts = (0 until n).sortedBy { d[0][it + 1] }.take(6)
        var bestOrder: ArrayList<Int>? = null
        var bestCost = Double.MAX_VALUE
        for (s in starts) {
            val o = improve(d, n, greedy(d, n, s), end)
            val c = cost(d, o, end)
            if (c < bestCost) {
                bestCost = c
                bestOrder = o
            }
        }
        return bestOrder!!.toIntArray()
    }
}
