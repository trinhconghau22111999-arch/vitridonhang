package com.vitriso.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Khi bôi chọn một số điện thoại (hoặc gõ số trong app gọi), hiện ngay một biểu tượng nổi của app.
 * Bấm vào biểu tượng để mở app với số đó. Có thể kéo biểu tượng đi chỗ khác.
 * App chỉ xem chuỗi đang chọn để biết có phải số điện thoại không, không lưu hay gửi đi đâu.
 */
class PhoneSelectService : AccessibilityService() {

    private var wm: WindowManager? = null
    private var bubble: View? = null
    private var lp: WindowManager.LayoutParams? = null
    private var number: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private val hide = Runnable { hideBubble() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onServiceConnected() {
        super.onServiceConnected()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onInterrupt() {
        hideBubble()
    }

    override fun onDestroy() {
        hideBubble()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.packageName?.toString() == packageName) {
            hideBubble()
            return
        }
        when (e.eventType) {
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> onSelection(e)
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> onTyping(e)
        }
    }

    private fun onSelection(e: AccessibilityEvent) {
        val node = e.source
        val text = node?.text?.toString()
        if (node == null || text == null) {
            hideBubble()
            return
        }
        var s = node.textSelectionStart
        var t = node.textSelectionEnd
        if (s < 0 || t < 0) {
            s = e.fromIndex
            t = e.toIndex
        }
        if (s < 0 || t < 0 || s == t) {
            hideBubble()
            return
        }
        val a = min(s, t).coerceIn(0, text.length)
        val b = max(s, t).coerceIn(0, text.length)
        val num = Phone.looksLikePhone(text.substring(a, b))
        if (num == null) {
            hideBubble()
            return
        }
        show(num, charRect(node, a))
    }

    private fun onTyping(e: AccessibilityEvent) {
        val pkg = e.packageName?.toString() ?: return
        val dialerLike = pkg.contains("dialer") || pkg.contains("contacts") ||
            pkg.contains("incallui") || pkg.contains("phone")
        if (!dialerLike) return
        val text = e.text?.joinToString("") ?: ""
        val num = Phone.looksLikePhone(text)
        if (num == null) hideBubble() else show(num, null)
    }

    /** Vị trí ký tự (nếu app cho phép) để đặt biểu tượng gần chỗ bôi chọn. */
    private fun charRect(node: AccessibilityNodeInfo, index: Int): Rect? {
        if (Build.VERSION.SDK_INT < 26) return null
        return try {
            val args = Bundle()
            args.putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_START_INDEX, index)
            args.putInt(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_ARG_LENGTH, 1)
            if (node.refreshWithExtraData(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY, args)) {
                @Suppress("DEPRECATION")
                val arr = node.extras.getParcelableArray(AccessibilityNodeInfo.EXTRA_DATA_TEXT_CHARACTER_LOCATION_KEY)
                val rf = arr?.firstOrNull() as? RectF
                if (rf != null) Rect(rf.left.toInt(), rf.top.toInt(), rf.right.toInt(), rf.bottom.toInt()) else null
            } else {
                null
            }
        } catch (ex: Exception) {
            null
        }
    }

    private fun show(num: String, r: Rect?) {
        number = num
        handler.removeCallbacks(hide)
        handler.postDelayed(hide, 15000L)
        if (bubble != null) return

        val size = dp(52)
        val circle = GradientDrawable()
        circle.shape = GradientDrawable.OVAL
        circle.setColor(Color.WHITE)
        circle.setStroke(dp(2), Color.parseColor("#FF9800"))

        val box = FrameLayout(this)
        box.background = circle
        box.elevation = dp(6).toFloat()
        val img = ImageView(this)
        img.setImageResource(R.drawable.ic_launcher)
        img.scaleType = ImageView.ScaleType.CENTER_CROP
        val inset = dp(8)
        box.addView(img, FrameLayout.LayoutParams(size - inset * 2, size - inset * 2, Gravity.CENTER))

        val params = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.TOP or Gravity.START
        val sw = resources.displayMetrics.widthPixels
        val sh = resources.displayMetrics.heightPixels
        params.x = sw - size - dp(10)
        params.y = if (r != null) (r.top - size - dp(6)).coerceIn(dp(28), sh - size - dp(80)) else sh / 5
        lp = params

        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        box.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) moved = true
                    if (moved) {
                        params.x = (startX + dx).toInt()
                        params.y = (startY + dy).toInt()
                        try {
                            wm?.updateViewLayout(box, params)
                        } catch (ex: Exception) {
                        }
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) openApp()
            }
            true
        }
        try {
            wm?.addView(box, params)
            bubble = box
        } catch (ex: Exception) {
            bubble = null
        }
    }

    private fun openApp() {
        val n = number ?: return
        hideBubble()
        val i = Intent(this, MainActivity::class.java)
        i.action = Intent.ACTION_VIEW
        i.data = Uri.parse("tel:$n")
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(i)
    }

    private fun hideBubble() {
        handler.removeCallbacks(hide)
        val b = bubble ?: return
        bubble = null
        try {
            wm?.removeView(b)
        } catch (ex: Exception) {
        }
    }
}
