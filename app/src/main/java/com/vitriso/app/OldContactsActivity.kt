package com.vitriso.app

import android.Manifest
import android.content.ContentProviderOperation
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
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
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Danh bạ cũ: nút "Sao lưu" (trái) chọn tệp danh bạ được chia sẻ rồi lưu vào app,
 * nút "Chia sẻ danh bạ máy" (phải) xuất danh bạ đang có trên máy ra tệp .vcf để gửi đi.
 * Danh sách vừa chia sẻ / vừa đọc từ tệp hiện bên dưới hai nút.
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
        val need = arrayOf(Manifest.permission.READ_CONTACTS)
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
        btnRestore.setOnClickListener { pickFile.launch(arrayOf("*/*")) }
        btnUpdate = Button(this)
        btnUpdate.text = "Chia sẻ danh bạ máy"
        btnUpdate.isAllCaps = false
        btnUpdate.setOnClickListener { withPerms { shareFromPhone() } }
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
        empty.text = if (items.isEmpty()) "Máy này bấm \"Chia sẻ danh bạ máy\" để gửi danh bạ; máy kia bấm \"Sao lưu\" rồi chọn tệp vừa được chia sẻ để lưu vào app." else ""
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
    }

    private fun busy(b: Boolean) {
        btnUpdate.isEnabled = !b
        btnRestore.isEnabled = !b
    }

    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importFrom(uri)
    }

    /** Chia sẻ danh bạ máy: xuất ra tệp .vcf rồi mở bảng chia sẻ. */
    private fun shareFromPhone() {
        busy(true)
        val ctx = applicationContext
        Thread {
            var list: List<Item> = emptyList()
            var f: File? = null
            try {
                val map = LinkedHashMap<String, Item>()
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
                        val k = key(num)
                        if (k.isEmpty() || map.containsKey(k)) continue
                        map[k] = Item(if (name.isEmpty()) num else name, num)
                    }
                }
                list = map.values.toList()
                if (list.isNotEmpty()) {
                    val dir = File(ctx.cacheDir, "share")
                    dir.mkdirs()
                    f = File(dir, "danh_ba.vcf")
                    val sb = StringBuilder()
                    for (i in list) {
                        sb.append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
                        sb.append("FN:").append(esc(i.name)).append("\r\n")
                        sb.append("TEL;TYPE=CELL:").append(i.phone).append("\r\n")
                        sb.append("END:VCARD\r\n")
                    }
                    f.writeText(sb.toString(), Charsets.UTF_8)
                }
            } catch (e: Exception) {
                f = null
            }
            runOnUiThread {
                busy(false)
                val file = f
                if (file == null) {
                    Toast.makeText(this, "Không có danh bạ trên máy hoặc không đọc được", Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
                val send = Intent(Intent.ACTION_SEND)
                send.type = "text/x-vcard"
                send.putExtra(Intent.EXTRA_STREAM, uri)
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                startActivity(Intent.createChooser(send, "Chia sẻ danh bạ (${list.size} số)"))
            }
        }.start()
    }

    /** Sao lưu: đọc tệp .vcf được chia sẻ rồi lưu vào app (gộp theo số điện thoại). */
    private fun importFrom(uri: Uri) {
        busy(true)
        val ctx = applicationContext
        Thread {
            var list: List<Item> = emptyList()
            var added = 0
            var ok = true
            try {
                val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
                list = parse(text)
                val merged = LinkedHashMap<String, Item>()
                for (it in load(ctx)) merged[key(it.phone)] = it
                val before = merged.size
                for (it in list) merged[key(it.phone)] = it
                added = merged.size - before
                val sorted = merged.values.sortedWith { a, b ->
                    java.text.Collator.getInstance(Locale("vi", "VN")).compare(a.name, b.name)
                }
                save(ctx, sorted)
            } catch (e: Exception) {
                ok = false
            }
            runOnUiThread {
                busy(false)
                if (!ok || list.isEmpty()) {
                    Toast.makeText(this, "Tệp không có danh bạ hợp lệ (cần tệp .vcf được chia sẻ)", Toast.LENGTH_LONG).show()
                } else {
                    items = load(ctx)
                    refresh()
                    Toast.makeText(this, "Đã lưu vào app: ${list.size} số (thêm mới $added)", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    companion object {
        /** Danh bạ đã sao lưu trong app: danh sách (tên, số) để trang bàn phím tìm. */
        fun loadPairs(ctx: Context): List<Pair<String, String>> = load(ctx).map { it.name to it.phone }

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

        private fun key(phone: String): String = phone.filter { it.isDigit() }.let {
            // 0912... và +84912... coi là cùng một số
            if (it.startsWith("84") && it.length > 9) "0" + it.substring(2) else it
        }

        private fun esc(s: String) = s.replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;").replace("\r", " ").replace("\n", " ")
        private fun unesc(s: String) = s.replace("\\,", ",").replace("\\;", ";").replace("\\n", " ").replace("\\\\", "\\")

        /** Đọc vCard đơn giản: lấy FN (hoặc N) và các dòng TEL. */
        private fun parse(text: String): List<Item> {
            val out = ArrayList<Item>()
            var name = ""
            var nFallback = ""
            val tels = ArrayList<String>()
            fun flush() {
                val n = if (name.isNotEmpty()) name else nFallback
                for (t in tels) out.add(Item(if (n.isEmpty()) t else n, t))
                name = ""; nFallback = ""; tels.clear()
            }
            // gộp dòng bị gấp (bắt đầu bằng khoảng trắng)
            val lines = text.replace("\r\n", "\n").replace("\n ", "").replace("\n\t", "").split("\n")
            for (raw in lines) {
                val line = raw.trim()
                val up = line.uppercase(Locale.ROOT)
                when {
                    up == "BEGIN:VCARD" -> { name = ""; nFallback = ""; tels.clear() }
                    up == "END:VCARD" -> flush()
                    up.startsWith("FN") && line.indexOf(':') > 0 && (up[2] == ':' || up[2] == ';') ->
                        name = unesc(line.substring(line.indexOf(':') + 1).trim())
                    up.startsWith("N:") || up.startsWith("N;") ->
                        nFallback = line.substring(line.indexOf(':') + 1).split(";")
                            .filter { it.isNotBlank() }.reversed().joinToString(" ") { unesc(it.trim()) }
                    up.startsWith("TEL") && line.indexOf(':') > 0 -> {
                        val t = line.substring(line.indexOf(':') + 1).trim()
                        if (key(t).isNotEmpty()) tels.add(t)
                    }
                }
            }
            return out
        }
    }
}
