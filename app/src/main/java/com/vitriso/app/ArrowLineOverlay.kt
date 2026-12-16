package com.vitriso.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Vẽ các dấu ">" nhỏ dọc theo đường đi để chỉ hướng di chuyển (xoay cùng bản đồ). Chỉ vẽ phần đang nhìn thấy. */
class ArrowLineOverlay(
    private val pts: List<GeoPoint>,
    private val density: Float
) : Overlay() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00B0FF") // xanh da trời
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val chevron = Path()
    private val spacing = 56f * density
    private val size = 5f * density

    override fun draw(c: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow || pts.size < 2) return
        val pj = mapView.projection
        val n = pts.size
        val xs = IntArray(n)
        val ys = IntArray(n)
        val tmp = Point()
        for (i in 0 until n) {
            pj.toPixels(pts[i], tmp)
            xs[i] = tmp.x
            ys[i] = tmp.y
        }
        val w = mapView.width
        val h = mapView.height
        // lề rộng bằng đường chéo màn hình để bản đồ xoay vẫn không bị cắt nhầm
        val m = hypot(w.toFloat(), h.toFloat()).toInt() + spacing.toInt()

        var carry = spacing / 2f
        for (i in 0 until n - 1) {
            val ax = xs[i]
            val ay = ys[i]
            val bx = xs[i + 1]
            val by = ys[i + 1]
            val dx = (bx - ax).toFloat()
            val dy = (by - ay).toFloat()
            val len = hypot(dx, dy)
            if (len < 1f) continue
            val off = max(ax, bx) < -m || min(ax, bx) > w + m || max(ay, by) < -m || min(ay, by) > h + m
            if (off) {
                // ngoài màn hình: không vẽ nhưng vẫn giữ đúng nhịp các dấu ">"
                if (carry > len) {
                    carry -= len
                } else {
                    val k = Math.floor(((len - carry) / spacing).toDouble()).toInt() + 1
                    carry = carry + k * spacing - len
                }
                continue
            }
            val ang = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
            var pos = carry
            while (pos <= len) {
                val x = ax + dx * pos / len
                val y = ay + dy * pos / len
                c.save()
                c.translate(x, y)
                c.rotate(ang)
                chevron.reset()
                chevron.moveTo(-size * 0.6f, -size)
                chevron.lineTo(size * 0.6f, 0f)
                chevron.lineTo(-size * 0.6f, size)
                c.drawPath(chevron, paint)
                c.restore()
                pos += spacing
            }
            carry = pos - len
        }
    }
}
