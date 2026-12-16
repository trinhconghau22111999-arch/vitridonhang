package com.vitriso.app

import android.Manifest
import android.content.ContentProviderOperation
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.ContactsContract
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Danh bạ cũ: nút "Sao lưu" (trái) chép danh bạ đã lưu trong app trở lại máy,
 * nút "Cập nhật" (phải) sao lưu danh bạ đang có trên máy vào app.
 * Danh sách đã sao lưu hiện bên dưới hai nút.
 */
class OldContactsActivity : AppCompatActivity() {

    private data class Item(val name: String, val phone: String)

    private var items: List<Item> = emptyList()
    private lateinit var title: TextView
    private lateinit var empty: TextView
    private lateinit var adapter: BaseAdapter
    private lateinit var btnUpdate: Button
    private lateinit var btnRestore: Button
    private var pending: (() -> Unit)? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { res ->
        if (res.values.all { it }) {
            pending?.invoke()
        } else {
            Toast.makeText(this, "Cần cấp quyền Danh bạ để thực hiện", Toast.LENGTH_LONG).show()
        }
        pending = null
    }

    private fun withPerms(action: () -> Unit) {
        val need = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
            .filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (need.isEmpty()) action() else {
            pending = action
            permLauncher.launch(need.toTypedArray())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        items = load(this)

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#F1F1F1"))
        root.setPadding(dp(14), dp(36), dp(14), dp(8))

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

        // Hàng nút: Sao lưu (trái) | Cập nhật (phải)
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        btnRestore = Button(this)
        btnRestore.text = "Sao lưu"
        btnRestore.isAllCaps = false
        btnRestore.setOnClickListener { withPerms { restoreToPhone() } }
        btnUpdate = Button(this)
        btnUpdate.text = "Cập nhật"
        btnUpdate.isAllCaps = false
        btnUpdate.setOnClickListener { withPerms { backupFromPhone() } }
        val l1 = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        l1.rightMargin = dp(6)
        val l2 = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        l2.leftMargin = dp(6)
        bar.addView(btnRestore, l1)
        bar.addView(btnUpdate, l2)
        val blp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        blp.topMargin = dp(12)
        blp.bottomMargin = dp(8)
        root.addView(bar, blp)

        val lv = ListView(this)
        lv.divider = null
        lv.dividerHeight = 0
        lv.setBackgroundColor(Color.TRANSPARENT)
        adapter = object : BaseAdapter() {
            override fun getCount(): Int = items.size
            override fun getItem(position: Int): Any = items[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val row: LinearLayout
                if (convertView == null) {
                    row = LinearLayout(this@OldContactsActivity)
                    row.orientation = LinearLayout.VERTICAL
                    row.setPadding(0, dp(4), 0, dp(4))
                    row.layoutParams = android.widget.AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    val card = LinearLayout(this@OldContactsActivity)
                    card.orientation = LinearLayout.VERTICAL
                    val bg = GradientDrawable()
                    bg.setColor(Color.WHITE)
                    bg.cornerRadius = dp(16).toFloat()
                    card.background = bg
                    card.setPadding(dp(18), dp(12), dp(18), dp(12))
                    val n = TextView(this@OldContactsActivity)
                    n.textSize = 17f
                    n.setTypeface(null, android.graphics.Typeface.BOLD)
                    n.setTextColor(Color.BLACK)
                    n.maxLines = 1
                    n.ellipsize = android.text.TextUtils.TruncateAt.END
                    val p = TextView(this@OldContactsActivity)
                    p.textSize = 15f
                    p.setTextColor(Color.parseColor("#C62828"))
                    card.addView(n)
                    card.addView(p)
                    row.addView(card, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ))
                    row.tag = arrayOf(n, p)
                } else row = convertView as LinearLayout
                @Suppress("UNCHECKED_CAST")
                val tv = row.tag as Array<TextView>
                val it = items[position]
                tv[0].text = it.name
                tv[1].text = "☎ ${it.phone}"
                return row
            }
        }
        lv.adapter = adapter
        root.addView(lv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        empty = TextView(this)
        empty.textSize = 16f
        empty.setTextColor(Color.GRAY)
        empty.gravity = Gravity.CENTER
        empty.setPadding(0, dp(24), 0, dp(24))
        root.addView(empty)
        setContentView(root)
        refresh()
    }

    private fun refresh() {
        title.text = "Danh bạ cũ (${items.size})"
        empty.text = if (items.isEmpty()) "Chưa có danh bạ sao lưu. Bấm \"Cập nhật\" để sao lưu danh bạ trên máy vào app." else ""
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    private fun busy(b: Boolean) {
        btnUpdate.isEnabled = !b
        btnRestore.isEnabled = !b
    }

    /** Cập nhật: đọc danh bạ trên máy, gộp vào bản sao lưu trong app (không xoá số đã sao lưu trước). */
    private fun backupFromPhone() {
        busy(true)
        val ctx = applicationContext
        Thread {
            var added = 0
            var total = 0
            var ok = true
            try {
                val merged = LinkedHashMap<String, Item>()
                for (it in load(ctx)) merged[key(it.phone)] = it
                val before = merged.size
                ctx.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER
                    ), null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE LOCALIZED ASC"
                )?.use { c ->
                    while (c.moveToNext()) {
                        val name = c.getString(0)?.trim().orEmpty()
                        val num = c.getString(1)?.trim().orEmpty()
                        if (num.isEmpty()) continue
                        val k = key(num)
                        if (k.isEmpty()) continue
                        merged[k] = Item(if (name.isEmpty()) num else name, num)
                    }
                }
                added = merged.size - before
                val list = merged.values.sortedWith { a, b ->
                    java.text.Collator.getInstance(Locale("vi", "VN")).compare(a.name, b.name)
                }
                save(ctx, list)
                total = list.size
            } catch (e: Exception) {
                ok = false
            }
            runOnUiThread {
                busy(false)
                if (ok) {
                    items = load(ctx)
                    refresh()
                    Toast.makeText(this, "Đã sao lưu: $total số (thêm mới $added)", Toast.LENGTH_LONG).show()
                } else Toast.makeText(this, "Không đọc được danh bạ trên máy", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    /** Sao lưu: chép danh bạ đã lưu trong app vào máy (bỏ qua số đã có trong máy). */
    private fun restoreToPhone() {
        if (items.isEmpty()) {
            Toast.makeText(this, "Chưa có danh bạ sao lưu trong app", Toast.LENGTH_LONG).show()
            return
        }
        busy(true)
        val ctx = applicationContext
        val list = items
        Thread {
            var added = 0
            for (it in list) {
                try {
                    if (!ContactSaver.exists(ctx, it.phone) && ContactSaver.insert(ctx, it.name, it.phone)) added++
                } catch (_: Exception) {
                }
            }
            runOnUiThread {
                busy(false)
                Toast.makeText(this, "Đã chép vào máy $added số (bỏ qua ${list.size - added} số đã có)", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    companion object {
        private fun key(phone: String): String = phone.filter { it.isDigit() }.let {
            // 0912... và +84912... coi là cùng một số
            if (it.startsWith("84") && it.length > 9) "0" + it.substring(2) else it
        }

        private fun file(ctx: Context) = File(ctx.filesDir, "old_contacts.json")

        private fun load(ctx: Context): List<Item> = try {
            val f = file(ctx)
            if (!f.exists()) emptyList() else {
                val a = JSONArray(f.readText())
                (0 until a.length()).map {
                    val o = a.getJSONObject(it)
                    Item(o.getString("n"), o.getString("p"))
                }
            }
        } catch (e: Exception) {
            emptyList()
        }

        private fun save(ctx: Context, list: List<Item>) {
            val a = JSONArray()
            for (i in list) a.put(JSONObject().put("n", i.name).put("p", i.phone))
            val tmp = File(ctx.filesDir, "old_contacts.json.tmp")
            tmp.writeText(a.toString())
            tmp.renameTo(file(ctx))
        }
    }
}
