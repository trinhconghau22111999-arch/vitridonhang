package com.vitriso.app

import android.content.Context
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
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
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.appcompat.app.AppCompatActivity

/**
 * Màn hình cuộc gọi của app, bố cục giống màn hình gọi của máy:
 * tên và số ở trên, lưới nút ở giữa (ghi âm, im lặng, giữ, chống ồn, thêm...),
 * hàng dưới có loa ngoài, kết thúc và bàn phím. Khi có cuộc gọi đến: từ chối và trả lời.
 */
class InCallActivity : AppCompatActivity() {

    private class Btn(val box: LinearLayout, val circle: FrameLayout, val label: TextView, val glyph: Glyph?)

    private lateinit var tvName: TextView
    private lateinit var tvNumber: TextView
    private lateinit var tvStatus: TextView
    private lateinit var gridRows: LinearLayout
    private lateinit var rowBottom: LinearLayout
    private lateinit var rowRinging: LinearLayout
    private lateinit var btnMute: Btn
    private lateinit var btnHold: Btn
    private lateinit var btnSpeaker: Btn
    private lateinit var btnRec: Btn
    private lateinit var db: Db

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    private val REQ_RECORD = 77

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun circleBg(color: Int): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(color)
        return g
    }

    /**
     * Nút tròn có biểu tượng và nhãn bên dưới. kind: tên biểu tượng vẽ (xem Glyph),
     * hoặc phone_end / phone_up cho nút gọi bằng chữ ✆. onClick = null thì nút mờ, không bấm được.
     */
    private fun makeBtn(kind: String, label: String, bg: Int, fg: Int, onClick: (() -> Unit)?): Btn {
        val circle = FrameLayout(this)
        circle.background = circleBg(bg)
        var glyph: Glyph? = null
        if (kind.startsWith("phone")) {
            val phoneTv = TextView(this)
            phoneTv.text = "✆"
            phoneTv.textSize = 28f
            phoneTv.setTextColor(fg)
            phoneTv.gravity = Gravity.CENTER
            if (kind == "phone_end") phoneTv.rotation = 135f
            circle.addView(phoneTv, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
            ))
        } else {
            val g = Glyph(this, kind, fg, resources.displayMetrics.density)
            glyph = g
            circle.addView(g, FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER))
        }
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL
        box.addView(circle, LinearLayout.LayoutParams(dp(78), dp(78)))
        val labelTv = TextView(this)
        labelTv.text = label
        labelTv.textSize = 13f
        labelTv.setTextColor(Color.WHITE)
        labelTv.gravity = Gravity.CENTER
        labelTv.setPadding(0, dp(8), 0, 0)
        box.addView(labelTv, LinearLayout.LayoutParams(dp(104), ViewGroup.LayoutParams.WRAP_CONTENT))
        if (onClick != null) {
            circle.setOnClickListener { onClick() }
        } else {
            box.alpha = 0.35f
        }
        return Btn(box, circle, labelTv, glyph)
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
        btnMute = makeBtn("mic", "Im lặng", dim, white) { toggleMute() }
        btnHold = makeBtn("pause", "Giữ", dim, white) { toggleHold() }
        btnRec = makeBtn("rec", "Bắt đầu ghi âm", dim, white) { toggleRecord() }
        val noise = makeBtn("person", "Chống ồn thông minh", dim, white, null)
        val add = makeBtn("plus", "Thêm cuộc gọi", dim, white, null)
        val more = makeBtn("chevron", "Thêm", dim, white, null)

        gridRows = LinearLayout(this)
        gridRows.orientation = LinearLayout.VERTICAL
        gridRows.addView(rowOf(btnRec, btnMute, btnHold))
        gridRows.addView(rowOf(noise, add, more), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(28)
        })
        col.addView(gridRows, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        btnSpeaker = makeBtn("speaker", "Loa ngoài", dim, white) { toggleSpeaker() }
        val endBtn = makeBtn("phone_end", "Kết thúc", Color.parseColor("#E53935"), white) { endOrReject() }
        val keypad = makeBtn("dots", "Bàn phím", dim, white, null)
        rowBottom = rowOf(btnSpeaker, endBtn, keypad)
        rowBottom.setPadding(0, dp(40), 0, 0)
        col.addView(rowBottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val green = Color.parseColor("#2E7D32")
        val red = Color.parseColor("#E53935")
        val reject = makeBtn("phone_end", "Từ chối", red, white) { endOrReject() }
        val answerBtn = makeBtn("phone_up", "Trả lời", green, white) { answer() }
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

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

    private fun toggleRecord() {
        val s = CallHolder.service as? CallService ?: return
        if (s.isRecording()) {
            val where = s.stopRecording()
            toast(if (where != null) "Đã lưu ghi âm cuộc gọi: $where" else "Bản ghi âm quá ngắn, không lưu")
            refresh()
            return
        }
        val c = CallHolder.current() ?: return
        if (c.state != Call.STATE_ACTIVE && c.state != Call.STATE_HOLDING) {
            toast("Chỉ ghi âm được khi cuộc gọi đã kết nối")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQ_RECORD)
            return
        }
        if (!s.startRecording()) {
            toast("Máy này không hỗ trợ ghi âm cuộc gọi")
        } else if (s.recordingTwoWay()) {
            toast("Đang ghi âm cuộc gọi")
        } else {
            toast("Máy không cho ghi trực tiếp cuộc gọi: đang ghi qua micro, hãy bật Loa ngoài để thu cả tiếng người kia")
        }
        refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_RECORD) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                toggleRecord()
            } else {
                toast("Cần cấp quyền Micro để ghi âm cuộc gọi")
            }
        }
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

    // Loa ngoài: hệ thống báo trạng thái mới hơi trễ, nên nút đổi ngay khi chạm; khi hệ thống xác nhận (hoặc quá 1,5 giây) thì theo trạng thái thật
    private var pendingSpeaker: Boolean? = null
    private var pendingSpeakerAt = 0L

    @Suppress("DEPRECATION")
    private fun toggleSpeaker() {
        val s = CallHolder.service ?: return
        val on = pendingSpeaker ?: (s.callAudioState?.route == CallAudioState.ROUTE_SPEAKER)
        val want = !on
        pendingSpeaker = want
        pendingSpeakerAt = System.currentTimeMillis()
        setToggle(btnSpeaker, want, "speaker", "Loa ngoài", "speaker", "Loa ngoài")
        s.setAudioRoute(if (want) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_WIRED_OR_EARPIECE)
    }

    /** Nút bật/tắt: đang bật thì nền trắng, biểu tượng tối (giống màn hình gọi của máy). */
    private fun setToggle(b: Btn, on: Boolean, kindOn: String, labelOn: String, kindOff: String, labelOff: String) {
        b.glyph?.let {
            it.kind = if (on) kindOn else kindOff
            it.color = if (on) Color.parseColor("#1E2B4F") else Color.WHITE
            it.invalidate()
        }
        b.label.text = if (on) labelOn else labelOff
        b.circle.background = circleBg(if (on) Color.WHITE else Color.parseColor("#33FFFFFF"))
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
        setToggle(btnMute, st?.isMuted == true, "mic_off", "Bật tiếng", "mic", "Im lặng")
        val realSpeaker = st?.route == CallAudioState.ROUTE_SPEAKER
        val pend = pendingSpeaker
        if (pend != null && (pend == realSpeaker || System.currentTimeMillis() - pendingSpeakerAt > 1500)) {
            pendingSpeaker = null
        }
        setToggle(btnSpeaker, pendingSpeaker ?: realSpeaker, "speaker", "Loa ngoài", "speaker", "Loa ngoài")
        val holding = c.state == Call.STATE_HOLDING
        setToggle(btnHold, holding, "play", "Tiếp tục", "pause", "Giữ")
        val canHold = c.state == Call.STATE_ACTIVE || holding
        btnHold.box.alpha = if (canHold) 1f else 0.35f
        val recOn = (CallHolder.service as? CallService)?.isRecording() == true
        setToggle(btnRec, recOn, "rec", "Đang ghi âm", "rec", "Bắt đầu ghi âm")
        btnRec.box.alpha = if (canHold || recOn) 1f else 0.35f
    }
}

/**
 * Biểu tượng vẽ bằng nét trắng (giống màn hình gọi của máy), không dùng emoji nên không bị lệch kiểu.
 * kind: rec, mic, mic_off, pause, play, person, plus, chevron, speaker, dots.
 */
private class Glyph(ctx: Context, var kind: String, var color: Int, private val density: Float) : View(ctx) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.6f * density
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val s = minOf(width, height) / 2f * 0.78f
        val cx = width / 2f
        val cy = height / 2f
        stroke.color = color
        fill.color = color
        when (kind) {
            "rec" -> {
                val hs = floatArrayOf(0.35f, 0.7f, 1f, 0.6f, 0.3f)
                for (i in hs.indices) {
                    val x = cx + (i - 2) * 0.32f * s
                    canvas.drawLine(x, cy - hs[i] * s, x, cy + hs[i] * s, stroke)
                }
            }
            "mic", "mic_off" -> {
                rect.set(cx - 0.3f * s, cy - 0.95f * s, cx + 0.3f * s, cy + 0.1f * s)
                canvas.drawRoundRect(rect, 0.3f * s, 0.3f * s, stroke)
                rect.set(cx - 0.55f * s, cy - 0.45f * s, cx + 0.55f * s, cy + 0.65f * s)
                canvas.drawArc(rect, 0f, 180f, false, stroke)
                canvas.drawLine(cx, cy + 0.65f * s, cx, cy + 0.95f * s, stroke)
                canvas.drawLine(cx - 0.35f * s, cy + 0.95f * s, cx + 0.35f * s, cy + 0.95f * s, stroke)
                if (kind == "mic_off") {
                    canvas.drawLine(cx - 0.9f * s, cy - 0.9f * s, cx + 0.9f * s, cy + 0.9f * s, stroke)
                }
            }
            "pause" -> {
                rect.set(cx - 0.38f * s, cy - 0.7f * s, cx - 0.1f * s, cy + 0.7f * s)
                canvas.drawRoundRect(rect, 0.05f * s, 0.05f * s, fill)
                rect.set(cx + 0.1f * s, cy - 0.7f * s, cx + 0.38f * s, cy + 0.7f * s)
                canvas.drawRoundRect(rect, 0.05f * s, 0.05f * s, fill)
            }
            "play" -> {
                val path = Path()
                path.moveTo(cx - 0.4f * s, cy - 0.7f * s)
                path.lineTo(cx + 0.6f * s, cy)
                path.lineTo(cx - 0.4f * s, cy + 0.7f * s)
                path.close()
                canvas.drawPath(path, fill)
            }
            "person" -> {
                canvas.drawCircle(cx, cy - 0.4f * s, 0.3f * s, stroke)
                rect.set(cx - 0.6f * s, cy + 0.1f * s, cx + 0.6f * s, cy + 1.3f * s)
                canvas.drawArc(rect, 180f, 180f, false, stroke)
            }
            "plus" -> {
                canvas.drawLine(cx - 0.7f * s, cy, cx + 0.7f * s, cy, stroke)
                canvas.drawLine(cx, cy - 0.7f * s, cx, cy + 0.7f * s, stroke)
            }
            "chevron" -> {
                val path = Path()
                path.moveTo(cx - 0.55f * s, cy - 0.25f * s)
                path.lineTo(cx, cy + 0.3f * s)
                path.lineTo(cx + 0.55f * s, cy - 0.25f * s)
                canvas.drawPath(path, stroke)
            }
            "speaker" -> {
                val path = Path()
                path.moveTo(cx - 0.65f * s, cy - 0.25f * s)
                path.lineTo(cx - 0.3f * s, cy - 0.25f * s)
                path.lineTo(cx + 0.05f * s, cy - 0.6f * s)
                path.lineTo(cx + 0.05f * s, cy + 0.6f * s)
                path.lineTo(cx - 0.3f * s, cy + 0.25f * s)
                path.lineTo(cx - 0.65f * s, cy + 0.25f * s)
                path.close()
                canvas.drawPath(path, stroke)
                rect.set(cx + 0.05f * s - 0.45f * s, cy - 0.45f * s, cx + 0.05f * s + 0.45f * s, cy + 0.45f * s)
                canvas.drawArc(rect, -45f, 90f, false, stroke)
                rect.set(cx + 0.05f * s - 0.8f * s, cy - 0.8f * s, cx + 0.05f * s + 0.8f * s, cy + 0.8f * s)
                canvas.drawArc(rect, -45f, 90f, false, stroke)
            }
            "dots" -> {
                for (r in -1..1) for (c in -1..1) {
                    canvas.drawCircle(cx + c * 0.5f * s, cy + r * 0.5f * s, 0.11f * s, fill)
                }
            }
        }
    }
}
