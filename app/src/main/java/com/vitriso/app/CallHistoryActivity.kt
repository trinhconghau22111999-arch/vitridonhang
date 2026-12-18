package com.vitriso.app

import android.Manifest
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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

/**
 * Lịch sử cuộc gọi, giao diện như trang chi tiết số của máy:
 * - không có số: danh sách tất cả cuộc gọi; bấm một dòng để mở trang của số đó.
 * - có số (EXTRA_NUMBER): trang chi tiết số: gọi / nhắn tin / vị trí, tạo liên hệ, nhật ký cuộc gọi + Xóa.
 */
class CallHistoryActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_NUMBER = "number"
    }

    private lateinit var list: LinearLayout
    private var recs: List<SysCallRecs.Rec> = emptyList()
    private var askedAudio = false
    private var number: String? = null
    private var all: List<Entry> = emptyList()
    private var query: String = ""

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) load() else showMessage("Cần cấp quyền đọc nhật ký cuộc gọi để xem lịch sử")
        }

    // Quyền đọc file âm thanh để nghe bản ghi âm của máy (Recordings/sound_recorder/call_rec)
    private val audioPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { load() }

    private val delPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) confirmDelete() else Toast.makeText(this, "Cần cấp quyền để xóa nhật ký", Toast.LENGTH_LONG).show()
        }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun card(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        val bg = GradientDrawable()
        bg.setColor(Color.WHITE)
        bg.cornerRadius = dp(20).toFloat()
        c.background = bg
        val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lp.setMargins(0, dp(6), 0, dp(6))
        c.layoutParams = lp
        return c
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        number = intent.getStringExtra(EXTRA_NUMBER)?.let { Phone.normalize(it) }
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#F1F1F1"))
        root.setPadding(dp(14), dp(36), dp(14), dp(8))

        // Nút quay lại tròn ở góc trái
        // Dùng hình vẽ mũi tên thay cho ký tự "←" (một số máy thiếu glyph nên hiện thành "IJ")
        val back = android.widget.ImageView(this)
        back.setImageResource(R.drawable.ic_back_arrow)
        back.scaleType = android.widget.ImageView.ScaleType.CENTER
        val bb = GradientDrawable()
        bb.shape = GradientDrawable.OVAL
        bb.setColor(Color.WHITE)
        back.background = bb
        back.elevation = dp(4).toFloat()
        back.setOnClickListener { finish() }
        if (number == null) {
            val top = LinearLayout(this)
            top.orientation = LinearLayout.HORIZONTAL
            top.gravity = Gravity.CENTER_VERTICAL
            top.addView(back, LinearLayout.LayoutParams(dp(48), dp(48)))

            // Ô nhập số để lọc lịch sử cuộc gọi
            val et = android.widget.EditText(this)
            et.hint = "Nhập số để tìm lịch sử"
            et.setHintTextColor(Color.GRAY)
            et.setTextColor(Color.BLACK)
            et.textSize = 16f
            et.setSingleLine(true)
            et.inputType = android.text.InputType.TYPE_CLASS_PHONE
            et.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
            et.setPadding(dp(16), 0, dp(16), 0)
            val eb = GradientDrawable()
            eb.setColor(Color.WHITE)
            eb.cornerRadius = dp(24).toFloat()
            et.background = eb
            et.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    query = (s?.toString() ?: "").filter { it.isDigit() }
                    render(filtered())
                }
            })
            val elp = LinearLayout.LayoutParams(0, dp(48), 1f)
            elp.marginStart = dp(12)
            top.addView(et, elp)
            root.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            window.setSoftInputMode(
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN or
                    android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            )
        } else {
            root.addView(back, LinearLayout.LayoutParams(dp(48), dp(48)))
        }

        val sv = ScrollView(this)
        list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        sv.addView(list, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        root.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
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

    private class Entry(val raw: String, val date: Long, val type: Int, val duration: Long)

    private fun load() {
        showMessage("Đang tải…")
        if (!SysCallRecs.hasPermission(this) && !askedAudio) {
            askedAudio = true
            audioPermLauncher.launch(SysCallRecs.permission())
        }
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
                    while (c.moveToNext()) {
                        val raw = c.getString(0) ?: ""
                        if (number != null && Phone.normalize(raw) != number) continue
                        out.add(Entry(raw, c.getLong(1), c.getInt(2), c.getLong(3)))
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { showMessage("Không đọc được nhật ký cuộc gọi") }
                return@Thread
            }
            recs = if (SysCallRecs.hasPermission(this)) SysCallRecs.list(this) else emptyList()
            runOnUiThread { all = out; render(filtered()) }
        }.start()
    }

    private fun dayLabel(t: Long): String {
        val c = Calendar.getInstance()
        fun key(ms: Long): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(ms))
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

    private fun arrow(e: Entry): String = when (e.type) {
        CallLog.Calls.OUTGOING_TYPE -> "↗ "
        CallLog.Calls.INCOMING_TYPE -> "↙ "
        CallLog.Calls.MISSED_TYPE -> "↙ "
        else -> "✕ "
    }

    private fun fmtDur(s: Long): String =
        if (s >= 60) "${s / 60} phút ${s % 60} giây" else "$s giây"

    /** Lọc theo số đã gõ (khớp một phần, bỏ qua dấu cách/+; 0xxx khớp cả +84xxx). */
    private fun filtered(): List<Entry> {
        val q = query
        // Không tìm: chỉ hiện 500 cuộc gần nhất cho nhẹ; có gõ số: tìm trong toàn bộ nhật ký
        if (q.isEmpty()) return if (number == null) all.take(500) else all
        val alt = if (q.startsWith("0")) "84" + q.substring(1) else null
        return all.filter { e ->
            val d = e.raw.filter { it.isDigit() }
            val norm = Phone.normalize(e.raw) ?: d
            d.contains(q) || norm.contains(q) || (alt != null && d.contains(alt))
        }
    }

    private fun render(items: List<Entry>) {
        list.removeAllViews()
        val n = number
        if (n != null) renderHeader(n)
        if (items.isEmpty()) {
            val tv = TextView(this)
            tv.text = if (query.isNotEmpty()) "Không tìm thấy cuộc gọi nào" else "Chưa có cuộc gọi nào"
            tv.textSize = 16f
            tv.setPadding(dp(8), dp(20), dp(8), dp(20))
            list.addView(tv)
            return
        }
        if (n != null) {
            // Tiêu đề "Nhật ký cuộc gọi" + Xóa
            val bar = LinearLayout(this)
            bar.orientation = LinearLayout.HORIZONTAL
            bar.setPadding(dp(8), dp(18), dp(8), dp(4))
            val t = TextView(this)
            t.text = "Nhật ký cuộc gọi"
            t.textSize = 16f
            t.setTextColor(Color.GRAY)
            bar.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val x = TextView(this)
            x.text = "Xóa"
            x.textSize = 16f
            x.setTextColor(Color.parseColor("#1A6BFF"))
            x.setOnClickListener {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_CALL_LOG) ==
                    PackageManager.PERMISSION_GRANTED
                ) confirmDelete() else delPermLauncher.launch(Manifest.permission.WRITE_CALL_LOG)
            }
            bar.addView(x)
            list.addView(bar)
            val c = card()
            items.forEach { c.addView(logRow(it, true)) }
            list.addView(c)
            return
        }
        // Danh sách tất cả cuộc gọi, chia theo ngày
        val timeFmt = SimpleDateFormat("HH:mm", Locale.US)
        var lastDay = ""
        var c: LinearLayout? = null
        for (e in items) {
            val day = dayLabel(e.date)
            if (day != lastDay) {
                lastDay = day
                val h = TextView(this)
                h.text = day
                h.textSize = 15f
                h.setTextColor(Color.GRAY)
                h.setPadding(dp(8), dp(14), 0, dp(4))
                list.addView(h)
                c = card()
                list.addView(c)
            }
            c!!.addView(logRow(e, false))
        }
    }

    /** Bản ghi âm của máy khớp với cuộc gọi này (tên file chứa số hoặc tên danh bạ, giờ lưu khớp giờ gọi). */
    private fun findRec(e: Entry): SysCallRecs.Rec? {
        if (recs.isEmpty()) return null
        return SysCallRecs.find(recs, e.raw, e.date, e.duration) {
            CallerName.resolve(applicationContext, SyncHub.db(applicationContext), e.raw)
        }
    }

    /** Một dòng nhật ký: giờ, mũi tên + số, loại cuộc gọi bên phải. */
    private fun logRow(e: Entry, detail: Boolean): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(dp(18), dp(14), dp(18), dp(14))
        val left = LinearLayout(this)
        left.orientation = LinearLayout.VERTICAL
        // Số ở trên, giờ ở dưới
        val tn = TextView(this)
        tn.text = arrow(e) + (if (e.raw.isBlank()) "Số ẩn" else e.raw)
        tn.textSize = 20f
        tn.setTextColor(
            if (e.type == CallLog.Calls.MISSED_TYPE) Color.parseColor("#D32F2F") else Color.BLACK
        )
        left.addView(tn)
        val tt = TextView(this)
        tt.text = if (detail) SimpleDateFormat("HH:mm", Locale.US).format(Date(e.date)) +
            "  " + SimpleDateFormat("dd/MM", Locale.US).format(Date(e.date))
        else SimpleDateFormat("HH:mm", Locale.US).format(Date(e.date))
        tt.textSize = 15f
        tt.setTextColor(Color.GRAY)
        left.addView(tt)
        row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val rec = findRec(e)
        if (rec != null) {
            val b = TextView(this)
            b.text = "Nghe ghi âm"
            b.textSize = 13f
            b.setTextColor(Color.parseColor("#1A6BFF"))
            b.gravity = Gravity.CENTER
            b.setPadding(dp(10), dp(6), dp(10), dp(6))
            val bg = GradientDrawable()
            bg.setStroke(dp(1), Color.parseColor("#1A6BFF"))
            bg.cornerRadius = dp(16).toFloat()
            b.background = bg
            b.setOnClickListener {
                RecordPlayer.show(
                    this, rec.loc,
                    "Ghi âm " + SimpleDateFormat("HH:mm dd/MM", Locale.US).format(Date(e.date))
                )
            }
            val blp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            blp.gravity = Gravity.CENTER_VERTICAL
            blp.marginEnd = dp(8)
            row.addView(b, blp)
        }
        val right = TextView(this)
        right.text = typeLabel(e)
        right.textSize = 14f
        right.gravity = Gravity.END
        right.setTextColor(Color.GRAY)
        row.addView(right, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (!detail) {
            row.setOnClickListener {
                val norm = Phone.normalize(e.raw)
                if (norm == null) {
                    Toast.makeText(this, "Số này không có trang chi tiết", Toast.LENGTH_SHORT).show()
                } else {
                    val i = Intent(this, CallHistoryActivity::class.java)
                    i.putExtra(EXTRA_NUMBER, norm)
                    startActivity(i)
                }
            }
        }
        return row
    }

    private fun pretty(n: String): String =
        if (n.length == 10) "${n.substring(0, 4)} ${n.substring(4, 7)} ${n.substring(7)}" else n

    /** Đầu trang chi tiết: ảnh đại diện, số, thẻ hành động, tạo liên hệ. */
    private fun renderHeader(n: String) {
        val av = TextView(this)
        av.text = "👤"
        av.textSize = 54f
        av.gravity = Gravity.CENTER
        val ab = GradientDrawable()
        ab.shape = GradientDrawable.OVAL
        ab.setColor(Color.parseColor("#869EB9"))
        av.background = ab
        val alp = LinearLayout.LayoutParams(dp(110), dp(110))
        alp.gravity = Gravity.CENTER_HORIZONTAL
        alp.topMargin = dp(8)
        list.addView(av, alp)

        val tv = TextView(this)
        tv.text = pretty(n)
        tv.textSize = 30f
        tv.setTypeface(null, android.graphics.Typeface.BOLD)
        tv.setTextColor(Color.BLACK)
        tv.gravity = Gravity.CENTER
        tv.setPadding(0, dp(14), 0, dp(14))
        list.addView(tv)

        // Thẻ: số + Điện thoại | Gọi | Nhắn tin | Vị trí
        val c1 = card()
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(18), dp(16), dp(12), dp(16))
        val left = LinearLayout(this)
        left.orientation = LinearLayout.VERTICAL
        val a = TextView(this); a.text = pretty(n); a.textSize = 18f; a.setTextColor(Color.BLACK)
        val b = TextView(this); b.text = "Điện thoại"; b.textSize = 14f; b.setTextColor(Color.GRAY)
        left.addView(a); left.addView(b)
        row.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fun act(sym: String, onClick: () -> Unit) {
            val t = TextView(this)
            t.text = sym
            t.textSize = 26f
            t.gravity = Gravity.CENTER
            t.setOnClickListener { onClick() }
            row.addView(t, LinearLayout.LayoutParams(dp(52), dp(48)))
        }
        act("📞") {
            val i = Intent(this, DialerActivity::class.java)
            i.data = Uri.fromParts("tel", n, null)
            startActivity(i)
        }
        act("💬") { sendSms(n) }
        act("📍") {
            val i = Intent(this, MainActivity::class.java)
            i.action = Intent.ACTION_VIEW
            i.data = Uri.fromParts("tel", n, null)
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(i)
            finish()
        }
        c1.addView(row)
        list.addView(c1)

        // Thẻ: Tạo liên hệ mới | Thêm vào liên lạc hiện có
        val c2 = card()
        fun item(text: String, onClick: () -> Unit) {
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.setPadding(dp(18), dp(18), dp(18), dp(18))
            val t = TextView(this)
            t.text = text
            t.textSize = 18f
            t.setTextColor(Color.BLACK)
            r.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val g = TextView(this)
            g.text = "›"
            g.textSize = 22f
            g.setTextColor(Color.GRAY)
            r.addView(g)
            r.setOnClickListener { onClick() }
            c2.addView(r)
        }
        item("Tạo liên hệ mới") {
            try {
                startActivity(Intent(ContactsContract.Intents.Insert.ACTION).apply {
                    type = ContactsContract.RawContacts.CONTENT_TYPE
                    putExtra(ContactsContract.Intents.Insert.PHONE, n)
                })
            } catch (e: Exception) {
                Toast.makeText(this, "Không mở được danh bạ", Toast.LENGTH_SHORT).show()
            }
        }
        item("Thêm vào liên lạc hiện có") {
            try {
                startActivity(Intent(Intent.ACTION_INSERT_OR_EDIT).apply {
                    type = ContactsContract.Contacts.CONTENT_ITEM_TYPE
                    putExtra(ContactsContract.Intents.Insert.PHONE, n)
                })
            } catch (e: Exception) {
                Toast.makeText(this, "Không mở được danh bạ", Toast.LENGTH_SHORT).show()
            }
        }
        list.addView(c2)
    }

    private fun sendSms(n: String) {
        val body = getSharedPreferences(NoteActivity.PREFS, MODE_PRIVATE).getString(NoteActivity.KEY, "") ?: ""
        try {
            val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(n)))
            i.putExtra("sms_body", body)
            startActivity(i)
        } catch (e: Exception) {
            Toast.makeText(this, "Không mở được app tin nhắn", Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmDelete() {
        val n = number ?: return
        AlertDialog.Builder(this)
            .setTitle("Xóa nhật ký")
            .setMessage("Xóa toàn bộ nhật ký cuộc gọi của số ${pretty(n)}?")
            .setPositiveButton("Xóa") { _, _ ->
                Thread {
                    try {
                        val raws = ArrayList<String>()
                        contentResolver.query(
                            CallLog.Calls.CONTENT_URI, arrayOf(CallLog.Calls.NUMBER), null, null, null
                        )?.use { c ->
                            while (c.moveToNext()) {
                                val r = c.getString(0) ?: continue
                                if (Phone.normalize(r) == n && r !in raws) raws.add(r)
                            }
                        }
                        for (r in raws) {
                            contentResolver.delete(CallLog.Calls.CONTENT_URI, CallLog.Calls.NUMBER + "=?", arrayOf(r))
                        }
                    } catch (e: Exception) {
                    }
                    runOnUiThread { load() }
                }.start()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }
}
