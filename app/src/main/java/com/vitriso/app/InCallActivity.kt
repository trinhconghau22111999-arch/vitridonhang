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
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** Màn hình cuộc gọi: nghe, từ chối, kết thúc, tắt tiếng, loa ngoài. */
class InCallActivity : AppCompatActivity() {

    private lateinit var tvName: TextView
    private lateinit var tvNumber: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnMute: Button
    private lateinit var btnSpeaker: Button
    private lateinit var btnAnswer: Button
    private lateinit var btnEnd: Button
    private lateinit var rowTools: LinearLayout
    private lateinit var db: Db
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun round(color: Int): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(color)
        return g
    }

    private fun circleBtn(text: String, color: Int, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.textSize = 13f
        b.isAllCaps = false
        b.setTextColor(Color.WHITE)
        b.background = round(color)
        b.setPadding(0, 0, 0, 0)
        b.setOnClickListener { onClick() }
        val lp = LinearLayout.LayoutParams(dp(84), dp(84))
        lp.leftMargin = dp(16)
        lp.rightMargin = dp(16)
        b.layoutParams = lp
        return b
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

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#101820"))
        root.gravity = Gravity.CENTER_HORIZONTAL
        root.setPadding(dp(20), dp(80), dp(20), dp(60))

        tvName = TextView(this)
        tvName.textSize = 30f
        tvName.setTextColor(Color.WHITE)
        tvName.gravity = Gravity.CENTER
        root.addView(tvName)

        tvNumber = TextView(this)
        tvNumber.textSize = 20f
        tvNumber.setTextColor(Color.parseColor("#B0BEC5"))
        tvNumber.gravity = Gravity.CENTER
        root.addView(tvNumber)

        tvStatus = TextView(this)
        tvStatus.textSize = 18f
        tvStatus.setTextColor(Color.parseColor("#80CBC4"))
        tvStatus.gravity = Gravity.CENTER
        tvStatus.setPadding(0, dp(16), 0, 0)
        root.addView(tvStatus)

        root.addView(
            android.view.View(this),
            LinearLayout.LayoutParams(1, 0, 1f)
        )

        rowTools = LinearLayout(this)
        rowTools.orientation = LinearLayout.HORIZONTAL
        rowTools.gravity = Gravity.CENTER
        btnMute = circleBtn("Tắt tiếng", Color.parseColor("#455A64")) { toggleMute() }
        btnSpeaker = circleBtn("Loa ngoài", Color.parseColor("#455A64")) { toggleSpeaker() }
        rowTools.addView(btnMute)
        rowTools.addView(btnSpeaker)
        val lpTools = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        lpTools.bottomMargin = dp(40)
        root.addView(rowTools, lpTools)

        val rowMain = LinearLayout(this)
        rowMain.orientation = LinearLayout.HORIZONTAL
        rowMain.gravity = Gravity.CENTER
        btnAnswer = circleBtn("Trả lời", Color.parseColor("#2E7D32")) { answer() }
        btnEnd = circleBtn("Kết thúc", Color.parseColor("#C62828")) { endOrReject() }
        rowMain.addView(btnAnswer)
        rowMain.addView(btnEnd)
        root.addView(
            rowMain,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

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
        tvNumber.text = if (num.isEmpty()) "Số không rõ" else num
        val saved = Phone.normalize(num)?.let { db.getPlace(it) }
        tvName.text = saved?.name ?: ""
        tvName.visibility = if (saved != null) android.view.View.VISIBLE else android.view.View.GONE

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
        btnAnswer.visibility = if (ringing) android.view.View.VISIBLE else android.view.View.GONE
        btnEnd.text = if (ringing) "Từ chối" else "Kết thúc"
        rowTools.visibility = if (ringing) android.view.View.GONE else android.view.View.VISIBLE
        val st = CallHolder.service?.callAudioState
        btnMute.text = if (st?.isMuted == true) "Bật tiếng" else "Tắt tiếng"
        btnSpeaker.text = if (st?.route == CallAudioState.ROUTE_SPEAKER) "Tắt loa" else "Loa ngoài"
    }
}
