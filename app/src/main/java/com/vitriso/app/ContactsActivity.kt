package com.vitriso.app

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.text.Normalizer
import java.util.Locale

/**
 * Danh bạ: cả trang liệt kê tất cả số điện thoại + địa điểm đã lưu.
 * Bấm một dòng thì trả số đó về trang chính để mở vị trí; mũi tên góc trái để thoát.
 */
class ContactsActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PHONE = "phone"
    }

    private lateinit var db: Db
    private var all: List<Place> = emptyList()
    private var shown: List<Place> = emptyList()
    private lateinit var title: TextView
    private lateinit var empty: TextView
    private lateinit var adapter: BaseAdapter

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /** Bỏ dấu + chữ thường để tìm không phân biệt dấu. */
    private fun fold(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace('đ', 'd').replace('Đ', 'D')
            .lowercase(Locale.ROOT)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = SyncHub.db(applicationContext)
        val collator = java.text.Collator.getInstance(Locale("vi", "VN"))
        all = db.allPlaces().sortedWith { a, b -> collator.compare(a.name, b.name) }
        shown = all

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#F1F1F1"))
        root.setPadding(dp(14), dp(36), dp(14), dp(8))

        // Hàng đầu: mũi tên thoát + tiêu đề
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        val back = ImageView(this)
        back.setImageResource(R.drawable.ic_back_arrow)
        back.scaleType = ImageView.ScaleType.CENTER
        val bb = GradientDrawable()
        bb.shape = GradientDrawable.OVAL
        bb.setColor(Color.WHITE)
        back.background = bb
        back.elevation = dp(4).toFloat()
        back.setOnClickListener { finish() }
        top.addView(back, LinearLayout.LayoutParams(dp(48), dp(48)))
        title = TextView(this)
        title.textSize = 22f
        title.setTypeface(null, android.graphics.Typeface.BOLD)
        title.setTextColor(Color.BLACK)
        title.setPadding(dp(14), 0, 0, 0)
        top.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(top)

        // Ô tìm theo tên hoặc số
        val search = EditText(this)
        search.hint = "Tìm tên hoặc số điện thoại"
        search.setSingleLine(true)
        search.textSize = 16f
        val sb = GradientDrawable()
        sb.setColor(Color.WHITE)
        sb.cornerRadius = dp(24).toFloat()
        search.background = sb
        search.setPadding(dp(18), dp(10), dp(18), dp(10))
        val slp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        slp.topMargin = dp(12)
        slp.bottomMargin = dp(8)
        root.addView(search, slp)

        val lv = ListView(this)
        lv.divider = null
        lv.dividerHeight = 0
        lv.setBackgroundColor(Color.TRANSPARENT)
        adapter = object : BaseAdapter() {
            override fun getCount(): Int = shown.size
            override fun getItem(position: Int): Any = shown[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val row: LinearLayout
                val tvName: TextView
                val tvPhone: TextView
                if (convertView == null) {
                    // Khung ngoài chỉ để chừa khoảng cách giữa các dòng; thẻ trắng bo góc nằm bên trong
                    row = LinearLayout(this@ContactsActivity)
                    row.orientation = LinearLayout.VERTICAL
                    row.setPadding(0, dp(4), 0, dp(4))
                    row.layoutParams = android.widget.AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    val card = LinearLayout(this@ContactsActivity)
                    card.orientation = LinearLayout.VERTICAL
                    val bg = GradientDrawable()
                    bg.setColor(Color.WHITE)
                    bg.cornerRadius = dp(16).toFloat()
                    card.background = bg
                    card.setPadding(dp(18), dp(12), dp(18), dp(12))
                    tvName = TextView(this@ContactsActivity)
                    tvName.textSize = 17f
                    tvName.setTypeface(null, android.graphics.Typeface.BOLD)
                    tvName.setTextColor(Color.BLACK)
                    tvName.maxLines = 1
                    tvName.ellipsize = android.text.TextUtils.TruncateAt.END
                    tvPhone = TextView(this@ContactsActivity)
                    tvPhone.textSize = 15f
                    tvPhone.setTextColor(Color.parseColor("#C62828"))
                    card.addView(tvName)
                    card.addView(tvPhone)
                    row.addView(card, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ))
                    row.tag = arrayOf(tvName, tvPhone)
                } else {
                    row = convertView as LinearLayout
                }
                @Suppress("UNCHECKED_CAST")
                val tv = row.tag as Array<TextView>
                val p = shown[position]
                tv[0].text = p.name
                tv[1].text = if (Phone.isNoPhone(p.phone)) "Không có số" else "☎ ${p.phone}"
                return row
            }
        }
        lv.adapter = adapter
        lv.setOnItemClickListener { _, _, position, _ ->
            val p = shown.getOrNull(position) ?: return@setOnItemClickListener
            setResult(RESULT_OK, Intent().putExtra(EXTRA_PHONE, p.phone))
            finish()
        }
        root.addView(lv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        empty = TextView(this)
        empty.textSize = 16f
        empty.setTextColor(Color.GRAY)
        empty.gravity = Gravity.CENTER
        empty.setPadding(0, dp(24), 0, dp(24))
        root.addView(empty)

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = fold(s?.toString()?.trim() ?: "")
                shown = if (q.isEmpty()) all else all.filter {
                    fold(it.name).contains(q) || it.phone.contains(q)
                }
                update()
            }
        })
        setContentView(root)
        update()
    }

    private fun update() {
        title.text = "Danh bạ (${all.size})"
        empty.text = when {
            all.isEmpty() -> "Chưa lưu số điện thoại nào"
            shown.isEmpty() -> "Không tìm thấy"
            else -> ""
        }
        empty.visibility = if (empty.text.isEmpty()) View.GONE else View.VISIBLE
        adapter.notifyDataSetChanged()
    }
}
