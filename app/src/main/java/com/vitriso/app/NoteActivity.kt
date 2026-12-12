package com.vitriso.app

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/** Trang ghi chú: soạn sẵn nội dung tin nhắn, nút "Nhắn tin" sẽ dán nội dung này vào app tin nhắn. */
class NoteActivity : AppCompatActivity() {

    companion object {
        const val PREFS = "settings"
        const val KEY = "sms_template"
    }

    private lateinit var et: EditText

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.WHITE)
        root.setPadding(dp(14), dp(40), dp(14), dp(14))

        val title = TextView(this)
        title.text = "Nội dung tin nhắn soạn sẵn"
        title.textSize = 22f
        title.setTextColor(Color.BLACK)
        title.gravity = Gravity.CENTER
        root.addView(title)

        val hint = TextView(this)
        hint.text = "Bấm nút Nhắn tin ở màn hình chính để dán nội dung này vào app tin nhắn."
        hint.textSize = 13f
        hint.setTextColor(Color.GRAY)
        hint.setPadding(0, dp(6), 0, dp(10))
        root.addView(hint)

        et = EditText(this)
        et.hint = "Soạn nội dung tin nhắn ở đây…"
        et.gravity = Gravity.TOP or Gravity.START
        et.setBackgroundColor(Color.parseColor("#F5F5F5"))
        et.setPadding(dp(10), dp(10), dp(10), dp(10))
        et.setText(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY, "") ?: "")
        root.addView(et, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val save = Button(this)
        save.text = "Lưu"
        save.isAllCaps = false
        save.setOnClickListener {
            save()
            Toast.makeText(this, "Đã lưu nội dung", Toast.LENGTH_SHORT).show()
            finish()
        }
        row.addView(save, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val back = Button(this)
        back.text = "Quay lại"
        back.isAllCaps = false
        back.setOnClickListener { finish() }
        row.addView(back, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(row)
        setContentView(root)
    }

    private fun save() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY, et.text.toString()).apply()
    }

    // Thoát bằng nút Quay lại / vuốt về cũng giữ nội dung đang soạn
    override fun onPause() {
        super.onPause()
        save()
    }
}
