package com.vitriso.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.CallLog
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Trang lịch sử cuộc gọi: giờ, số, loại cuộc gọi; bấm một dòng để xem vị trí của số đó. */
class CallHistoryActivity : AppCompatActivity() {

    private lateinit var list: LinearLayout
    private lateinit var db: Db

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) load() else showMessage("Cần cấp quyền đọc nhật ký cuộc gọi để xem lịch sử")
        }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = Db(this)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#F1F1F1"))
        root.setPadding(dp(12), dp(40), dp(12), dp(12))

        val title = TextView(this)
        title.text = "Lịch sử cuộc gọi"
        title.textSize = 24f
        title.setTextColor(Color.BLACK)
        title.gravity = Gravity.CENTER
        title.setPadding(0, 0, 0, dp(10))
        root.addView(title)

        val sv = ScrollView(this)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        sv.addView(list, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val back = Button(this)
        back.text = "Quay lại bàn phím"
        back.isAllCaps = false
        back.setOnClickListener { finish() }
        root.addView(back)
        setContentView(root)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED
        ) load() else permLauncher.launch(Manifest.permission.READ_CALL_LOG)
    }

    private fun showMessage(s: String) {
        list.removeAllViews()
        val tv = TextView(this)
        tv.text = s
        tv.textSize = 16f
        tv.setPadding(dp(8), dp(20), dp(8), dp(20))
        list.addView(tv)
    }

    private class Entry(val number: String, val date: Long, val type: Int, val duration: Long)

    private fun load() {
        showMessage("Đang tải…")
        Thread {
            val out = ArrayList<Entry>()
            try {
                contentResolver.query(
                    CallLog.Calls.CONTENT_URI,
                    arrayOf(
                        CallLog.Calls.NUMBER, CallLog.Calls.DATE,
                        CallLog.Calls.TYPE, CallLog.Calls.DURATION
                    ),
                    null, null, CallLog.Calls.DATE + " DESC"
                )?.use { c ->
                    while (c.moveToNext() && out.size < 300) {
                        out.add(Entry(c.getString(0) ?: "", c.getLong(1), c.getInt(2), c.getLong(3)))
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { showMessage("Không đọc được nhật ký cuộc gọi") }
                return@Thread
            }
            runOnUiThread { render(out) }
        }.start()
    }

    private fun dayLabel(t: Long): String {
        val c = Calendar.getInstance()
        fun key(ms: Long): String =
            SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(ms))
        val today = key(c.timeInMillis)
        c.add(Calendar.DAY_OF_YEAR, -1)
        val yesterday = key(c.timeInMillis)
        return when (key(t)) {
            today -> "Hôm nay"
            yesterday -> "Hôm qua"
            else -> SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date(t))
        }
    }

    private fun typeLabel(e: Entry): String = when (e.type) {
        CallLog.Calls.OUTGOING_TYPE ->
            if (e.duration <= 0) "Cuộc gọi đi\nChưa được kết nối" else "Cuộc gọi đi\n${fmtDur(e.duration)}"
        CallLog.Calls.INCOMING_TYPE ->
            if (e.duration <= 0) "Cuộc gọi đến\nChưa trả lời" else "Cuộc gọi đến\n${fmtDur(e.duration)}"
        CallLog.Calls.MISSED_TYPE -> "Cuộc gọi nhỡ"
        CallLog.Calls.REJECTED_TYPE -> "Đã từ chối"
        CallLog.Calls.BLOCKED_TYPE -> "Đã chặn"
        else -> "Cuộc gọi"
    }

    private fun fmtDur(s: Long): String =
        if (s >= 60) "${s / 60} phút ${s % 60} giây" else "$s giây"

    private fun render(items: List<Entry>) {
        list.removeAllViews()
        if (items.isEmpty()) {
            showMessage("Chưa có cuộc gọi nào")
            return
        }
        val timeFmt = SimpleDateFormat("HH:mm", Locale.US)
        var lastDay = ""
        var card: LinearLayout? = null
        for (e in items) {
            val day = dayLabel(e.date)
            if (day != lastDay) {
                lastDay = day
                val h = TextView(this)
                h.text = day
                h.textSize = 15f
                h.setTextColor(Color.GRAY)
                h.setPadding(dp(6), dp(14), 0, dp(6))
                list.addView(h)
                card = LinearLayout(this)
                card!!.orientation = LinearLayout.VERTICAL
                card!!.setBackgroundColor(Color.WHITE)
                list.addView(card)
            }
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.setPadding(dp(14), dp(12), dp(14), dp(12))

            val left = LinearLayout(this)
            left.orientation = LinearLayout.VERTICAL
            val tt = TextView(this)
            tt.text = timeFmt.format(Date(e.date))
            tt.textSize = 20f
            tt.setTextColor(Color.BLACK)
            left.addView(tt)
            val norm = Phone.normalize(e.number)
            val place = norm?.let { db.getPlace(it) }
            val tn = TextView(this)
            tn.text = if (e.number.isBlank()) "Số ẩn" else e.number
            tn.textSize = 15f
            tn.setTextColor(
                if (e.type == CallLog.Calls.MISSED_TYPE) Color.parseColor("#D32F2F") else Color.GRAY
            )
            left.addView(tn)
            if (place != null) {
                val tp = TextView(this)
                tp.text = "📍 ${place.name}"
                tp.textSize = 14f
                tp.setTextColor(Color.parseColor("#2E7D32"))
                left.addView(tp)
            }
            row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            val right = TextView(this)
            right.text = typeLabel(e)
            right.textSize = 13f
            right.gravity = Gravity.END
            right.setTextColor(Color.GRAY)
            row.addView(right, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            row.setOnClickListener {
                if (norm == null) {
                    Toast.makeText(this, "Số này không xem được vị trí", Toast.LENGTH_SHORT).show()
                } else {
                    val i = Intent(this, MainActivity::class.java)
                    i.action = Intent.ACTION_VIEW
                    i.data = Uri.fromParts("tel", norm, null)
                    i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    startActivity(i)
                    finish()
                }
            }
            card!!.addView(row)
        }
    }
}
