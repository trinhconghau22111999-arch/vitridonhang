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

/** Vẽ các dấu ">" nhỏ dọc theo đường đi để chỉ hướng di chuyển (xoay cùng bản đồ). */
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
        val sp = ArrayList<Point>(pts.size)
        for (g in pts) sp.add(pj.toPixels(g, Point()))

        var carry = spacing / 2f
        for (i in 0 until sp.size - 1) {
            val a = sp[i]
            val b = sp[i + 1]
            val dx = (b.x - a.x).toFloat()
            val dy = (b.y - a.y).toFloat()
            val len = hypot(dx, dy)
            if (len < 1f) continue
            val ang = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
            var pos = carry
            while (pos <= len) {
                val x = a.x + dx * pos / len
                val y = a.y + dy * pos / len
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
