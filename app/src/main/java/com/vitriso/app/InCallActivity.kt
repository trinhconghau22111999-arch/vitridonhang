package com.vitriso.app

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Màn hình cuộc gọi của app, bố cục giống màn hình gọi của máy:
 * tên và số ở trên, lưới nút ở giữa (ghi âm, im lặng, giữ, chống ồn, thêm...),
 * hàng dưới có loa ngoài, kết thúc và bàn phím. Khi có cuộc gọi đến: từ chối và trả lời.
 */
class InCallActivity : AppCompatActivity() {

    private class Btn(val box: LinearLayout, val circle: TextView, val label: TextView)

    private lateinit var tvName: TextView
    private lateinit var tvNumber: TextView
    private lateinit var tvStatus: TextView
    private lateinit var gridRows: LinearLayout
    private lateinit var rowBottom: LinearLayout
    private lateinit var rowRinging: LinearLayout
    private lateinit var btnMute: Btn
    private lateinit var btnHold: Btn
    private lateinit var btnSpeaker: Btn
    private lateinit var db: Db

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun circleBg(color: Int): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(color)
        return g
    }

    /** Nút tròn có biểu tượng và nhãn bên dưới. onClick = null thì nút mờ, không bấm được. */
    private fun makeBtn(icon: String, label: String, bg: Int, fg: Int, onClick: (() -> Unit)?): Btn {
        val circle = TextView(this)
        circle.text = icon
        circle.textSize = 26f
        circle.gravity = Gravity.CENTER
        circle.setTextColor(fg)
        circle.background = circleBg(bg)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        box.addView(circle, LinearLayout.LayoutParams(dp(78), dp(78)))
        val tv = TextView(this)
        tv.text = label
        tv.textSize = 13f
        tv.setTextColor(Color.WHITE)
        tv.gravity = Gravity.CENTER
        tv.setPadding(0, dp(8), 0, 0)
        box.addView(tv, LinearLayout.LayoutParams(dp(104), ViewGroup.LayoutParams.WRAP_CONTENT))
        if (onClick != null) {
            circle.setOnClickListener { onClick() }
        } else {
            box.alpha = 0.35f
        }
        return Btn(box, circle, tv)
    }

    private fun rowOf(vararg btns: Btn): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER
        btns.forEach { r.addView(it.box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
        return r
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        db = Db(this)

        val root = FrameLayout(this)
        root.background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.parseColor("#0E1220"), Color.parseColor("#26365F"), Color.parseColor("#4A3B45"))
        )

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(16), dp(72), dp(16), dp(48))

        tvName = TextView(this)
        tvName.textSize = 30f
        tvName.setTextColor(Color.WHITE)
        tvName.gravity = Gravity.CENTER
        tvName.maxLines = 2
        col.addView(tvName, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        tvNumber = TextView(this)
        tvNumber.textSize = 18f
        tvNumber.setTextColor(Color.parseColor("#C5CCE0"))
        tvNumber.gravity = Gravity.CENTER
        tvNumber.setPadding(0, dp(8), 0, 0)
        col.addView(tvNumber, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        tvStatus = TextView(this)
        tvStatus.textSize = 18f
        tvStatus.setTextColor(Color.parseColor("#E3E8F5"))
        tvStatus.gravity = Gravity.CENTER
        tvStatus.setPadding(0, dp(20), 0, 0)
        col.addView(tvStatus, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        col.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        val dim = Color.parseColor("#33FFFFFF")
        val white = Color.WHITE
        btnMute = makeBtn("🎙", "Im lặng", dim, white) { toggleMute() }
        btnHold = makeBtn("⏸", "Giữ", dim, white) { toggleHold() }
        val rec = makeBtn("⏺", "Bắt đầu ghi âm", dim, white, null)
        val noise = makeBtn("👤", "Chống ồn thông minh", dim, white, null)
        val add = makeBtn("+", "Thêm cuộc gọi", dim, white, null)
        val more = makeBtn("⌄", "Thêm", dim, white, null)

        gridRows = LinearLayout(this)
        gridRows.orientation = LinearLayout.VERTICAL
        gridRows.addView(rowOf(rec, btnMute, btnHold))
        gridRows.addView(rowOf(noise, add, more), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(28)
        })
        col.addView(gridRows, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        btnSpeaker = makeBtn("🔊", "Loa ngoài", dim, white) { toggleSpeaker() }
        val endBtn = makeBtn("✆", "Kết thúc", Color.parseColor("#E53935"), white) { endOrReject() }
        endBtn.circle.rotation = 135f
        val keypad = makeBtn("⌨", "Bàn phím", dim, white, null)
        rowBottom = rowOf(btnSpeaker, endBtn, keypad)
        rowBottom.setPadding(0, dp(40), 0, 0)
        col.addView(rowBottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val green = Color.parseColor("#2E7D32")
        val red = Color.parseColor("#E53935")
        val reject = makeBtn("✆", "Từ chối", red, white) { endOrReject() }
        reject.circle.rotation = 135f
        val answerBtn = makeBtn("✆", "Trả lời", green, white) { answer() }
        rowRinging = rowOf(reject, answerBtn)
        rowRinging.setPadding(0, dp(40), 0, 0)
        rowRinging.visibility = View.GONE
        col.addView(rowRinging, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(col, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.getBooleanExtra("answer", false) == true) {
            i.removeExtra("answer")
            answer()
        }
    }

    override fun onStart() {
        super.onStart()
        CallHolder.onChange = { refresh() }
        handler.post(tick)
    }

    override fun onStop() {
        CallHolder.onChange = null
        handler.removeCallbacks(tick)
        super.onStop()
    }

    override fun onDestroy() {
        db.close()
        super.onDestroy()
    }

    private fun answer() {
        CallHolder.current()?.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    private fun endOrReject() {
        val c = CallHolder.current() ?: return
        if (c.state == Call.STATE_RINGING) c.reject(false, null) else c.disconnect()
    }

    private fun toggleHold() {
        val c = CallHolder.current() ?: return
        when (c.state) {
            Call.STATE_ACTIVE -> c.hold()
            Call.STATE_HOLDING -> c.unhold()
        }
    }

    @Suppress("DEPRECATION")
    private fun toggleMute() {
        val s = CallHolder.service ?: return
        val muted = s.callAudioState?.isMuted == true
        s.setMuted(!muted)
    }

    @Suppress("DEPRECATION")
    private fun toggleSpeaker() {
        val s = CallHolder.service ?: return
        val on = s.callAudioState?.route == CallAudioState.ROUTE_SPEAKER
        s.setAudioRoute(if (on) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER)
    }

    /** Nút bật/tắt: đang bật thì nền trắng, biểu tượng tối (giống màn hình gọi của máy). */
    private fun setToggle(b: Btn, on: Boolean, iconOn: String, labelOn: String, iconOff: String, labelOff: String) {
        b.circle.text = if (on) iconOn else iconOff
        b.label.text = if (on) labelOn else labelOff
        b.circle.background = circleBg(if (on) Color.WHITE else Color.parseColor("#33FFFFFF"))
        b.circle.setTextColor(if (on) Color.parseColor("#1E2B4F") else Color.WHITE)
    }

    @Suppress("DEPRECATION")
    private fun refresh() {
        val c = CallHolder.current()
        if (c == null) {
            handler.removeCallbacks(tick)
            handler.postDelayed({ if (CallHolder.current() == null) finish() }, 500)
            tvStatus.text = "Đã kết thúc"
            return
        }
        val num = c.details?.handle?.schemeSpecificPart ?: ""
        val shown = if (num.isEmpty()) "Số không rõ" else num
        val saved = Phone.normalize(num)?.let { db.getPlace(it) }
        tvName.text = saved?.name ?: shown
        tvNumber.text = shown
        tvNumber.visibility = if (saved != null) View.VISIBLE else View.GONE

        val ringing = c.state == Call.STATE_RINGING
        tvStatus.text = when (c.state) {
            Call.STATE_RINGING -> "Cuộc gọi đến…"
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "Đang gọi…"
            Call.STATE_ACTIVE -> {
                val t = c.details?.connectTimeMillis ?: 0L
                val sec = if (t > 0) ((System.currentTimeMillis() - t) / 1000).coerceAtLeast(0) else 0
                String.format("%02d:%02d", sec / 60, sec % 60)
            }
            Call.STATE_HOLDING -> "Đang giữ cuộc gọi"
            Call.STATE_DISCONNECTING, Call.STATE_DISCONNECTED -> "Đã kết thúc"
            else -> ""
        }
        gridRows.visibility = if (ringing) View.GONE else View.VISIBLE
        rowBottom.visibility = if (ringing) View.GONE else View.VISIBLE
        rowRinging.visibility = if (ringing) View.VISIBLE else View.GONE

        val st = CallHolder.service?.callAudioState
        setToggle(btnMute, st?.isMuted == true, "🔇", "Bật tiếng", "🎙", "Im lặng")
        setToggle(btnSpeaker, st?.route == CallAudioState.ROUTE_SPEAKER, "🔊", "Loa ngoài", "🔈", "Loa ngoài")
        val holding = c.state == Call.STATE_HOLDING
        setToggle(btnHold, holding, "▶", "Tiếp tục", "⏸", "Giữ")
        val canHold = c.state == Call.STATE_ACTIVE || holding
        btnHold.box.alpha = if (canHold) 1f else 0.35f
    }
}
