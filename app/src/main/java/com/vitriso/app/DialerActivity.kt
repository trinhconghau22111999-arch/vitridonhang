package com.vitriso.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.provider.ContactsContract
import android.os.Bundle
import android.content.ClipData
import android.content.ClipboardManager
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat

/** Trang bàn phím gọi điện. */
class DialerActivity : AppCompatActivity() {

    private lateinit var tvNumber: TextView
    private lateinit var tvName: TextView
    private lateinit var nameScroll: android.widget.HorizontalScrollView
    private var askedContacts = false
    private val sb = StringBuilder()
    private var pendingNumber: String? = null
    private var pendingHandle: PhoneAccountHandle? = null
    private lateinit var last: LinearLayout
    private var callBtn: Button? = null
    private val simBtns = ArrayList<Button>()

    // Gợi ý số: tìm trong danh bạ máy, địa điểm đã lưu trong app và danh bạ cũ (sao lưu) của app
    private data class Cand(val name: String, val phone: String, val k: String, val src: String = "") {
        /** Tên đã bỏ dấu + chữ thường, tính một lần để mỗi lần gõ chỉ phải so chuỗi. */
        val f: String by lazy(LazyThreadSafetyMode.NONE) { foldText(name) }
        val digits: String by lazy(LazyThreadSafetyMode.NONE) { phone.filter { it.isDigit() } }
    }
    private var phoneCands: List<Cand> = emptyList()
    private var appCands: List<Cand> = emptyList()
    private var loadingPhone = false
    private lateinit var sugg: LinearLayout
    private lateinit var etSearch: android.widget.EditText
    // Các phần bàn phím (số, phím bấm, Gọi, Về bản đồ, nhắn tin...) được ẩn khi đang tìm kiếm để nhường chỗ cho kết quả
    private val searchHide = ArrayList<View>()
    private var btnClear: TextView? = null
    private fun applySearchMode() {
        val searching = etSearch.text.toString().trim().isNotEmpty()
        btnClear?.visibility = if (etSearch.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        val v = if (searching) View.GONE else View.VISIBLE
        for (x in searchHide) if (x.visibility != v) x.visibility = v
    }
    private val searchHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val searchRun = Runnable {
        val sq = etSearch.text.toString().trim()
        if (sq.isNotEmpty()) showSearchResults(sq) else show()
    }

    /** Chỉ giữ chữ số; 84xxxxxxxxx coi như 0xxxxxxxxx để +84 và 0 đều khớp. */
    private fun numKey(s: String): String = s.filter { it.isDigit() }.let {
        if (it.startsWith("84") && it.length > 9) "0" + it.substring(2) else it
    }

    private val phonePermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            loadSimButtons(false)
            askContactsPermission()
        }

    private val contactsPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            loadPhoneContacts()
            show()
        }

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            val n = pendingNumber
            pendingNumber = null
            if (n != null) {
                val h = pendingHandle
                pendingHandle = null
                if (ok) call(n, h) else Toast.makeText(this, "Cần cấp quyền gọi điện", Toast.LENGTH_LONG).show()
            }
        }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun key(label: String, onClick: () -> Unit, onLong: (() -> Unit)? = null): Button {
        val b = Button(this)
        b.text = label
        b.textSize = 24f
        b.isAllCaps = false
        b.setOnClickListener { onClick() }
        if (onLong != null) {
            b.setOnLongClickListener {
                onLong()
                true
            }
        }
        val lp = LinearLayout.LayoutParams(0, dp(68), 1f)
        lp.setMargins(dp(6), dp(5), dp(6), dp(5))
        b.layoutParams = lp
        return b
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("number", sb.toString())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.getString("number")?.let { sb.append(it) }
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.WHITE)
        root.setPadding(dp(12), dp(12), dp(12), dp(16))

        // Ô tìm kiếm: gõ chữ hoặc số để tìm tên / số trong danh bạ máy, vị trí đã lưu và danh bạ app
        etSearch = android.widget.EditText(this)
        etSearch.hint = "🔍 Tìm tên hoặc số (danh bạ, vị trí, danh bạ app)"
        etSearch.textSize = 17f
        etSearch.setTextColor(Color.BLACK)
        etSearch.setHintTextColor(Color.GRAY)
        etSearch.isSingleLine = true
        etSearch.inputType = android.text.InputType.TYPE_CLASS_TEXT
        etSearch.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        etSearch.setPadding(dp(14), dp(10), dp(48), dp(10))
        val searchBg = android.graphics.drawable.GradientDrawable()
        searchBg.setColor(Color.WHITE)
        searchBg.setStroke(dp(1), Color.parseColor("#9E9E9E"))
        searchBg.cornerRadius = dp(10).toFloat()
        etSearch.background = searchBg
        etSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                applySearchMode()
                searchHandler.removeCallbacks(searchRun)
                searchHandler.postDelayed(searchRun, 200L)
            }
        })
        etSearch.setOnEditorActionListener { _, _, _ ->
            hideKeyboard()
            true
        }
        val searchLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        searchLp.setMargins(dp(4), dp(4), dp(4), dp(6))
        // Dấu ✕ ở cuối ô: xoá hết chữ, bàn phím số hiện lại
        val searchBox = android.widget.FrameLayout(this)
        searchBox.addView(
            etSearch,
            android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        val clearBtn = TextView(this)
        clearBtn.text = "✕"
        clearBtn.textSize = 20f
        clearBtn.setTextColor(Color.DKGRAY)
        clearBtn.gravity = Gravity.CENTER
        clearBtn.visibility = View.GONE
        clearBtn.setOnClickListener {
            etSearch.setText("")
            hideKeyboard()
        }
        btnClear = clearBtn
        searchBox.addView(
            clearBtn,
            android.widget.FrameLayout.LayoutParams(dp(44), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)
        )
        root.addView(searchBox, searchLp)

        // Tên đã lưu trong danh bạ (nếu số này có trong danh bạ)
        tvName = TextView(this)
        tvName.textSize = 22f
        tvName.gravity = Gravity.CENTER
        tvName.setTextColor(Color.parseColor("#2E7D32"))
        tvName.setTypeface(tvName.typeface, android.graphics.Typeface.BOLD)
        // Một dòng, không cắt chữ: thu nhỏ chữ trước, nếu vẫn dài thì vuốt ngang để xem hết
        tvName.setSingleLine(true)
        tvName.ellipsize = null
        tvName.setHorizontallyScrolling(true)
        nameScroll = android.widget.HorizontalScrollView(this)
        nameScroll.isHorizontalScrollBarEnabled = false
        nameScroll.overScrollMode = View.OVER_SCROLL_NEVER
        nameScroll.addView(
            tvName,
            android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        root.addView(
            nameScroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
        )
        searchHide.add(nameScroll)

        tvNumber = TextView(this)
        tvNumber.textSize = 34f
        tvNumber.gravity = Gravity.CENTER
        tvNumber.setTextColor(Color.BLACK)
        tvNumber.hint = "Nhập số"
        tvNumber.text = sb.toString()
        // Chạm 2 lần vào số để sao chép
        val copyDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true
            // Nhấn giữ ~0,5 giây vào ô số: hiện nút Dán
            override fun onLongPress(e: MotionEvent) {
                showPasteButton()
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                val num = sb.toString()
                if (num.isEmpty()) return true
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("so dien thoai", num))
                Toast.makeText(this@DialerActivity, "Đã sao chép số $num", Toast.LENGTH_SHORT).show()
                return true
            }
        })
        tvNumber.setOnTouchListener { _, ev -> copyDetector.onTouchEvent(ev) }
        root.addView(
            tvNumber,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(80))
        )
        searchHide.add(tvNumber)

        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("*", "0", "#")
        )
        for (r in rows) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            for (k in r) {
                row.addView(
                    if (k == "0") key(k, { add("0") }, { add("+") })
                    else key(k, { add(k) })
                )
            }
            root.addView(row)
            searchHide.add(row)
        }

        last = LinearLayout(this)
        last.orientation = LinearLayout.HORIZONTAL
        last.addView(key("Vị trí", { openLocation() }).also { it.textSize = 14f })
        val callBtn = key("Gọi", { startCall() })
        this.callBtn = callBtn
        callBtn.textSize = 18f
        callBtn.setTextColor(Color.WHITE)
        callBtn.setBackgroundColor(Color.parseColor("#2E7D32"))
        last.addView(callBtn)
        last.addView(
            key("\u232B", { del() }, { clear() })
        )
        root.addView(last)
        searchHide.add(last)

        val back = Button(this)
        back.text = "Về bản đồ"
        back.isAllCaps = false
        back.setOnClickListener { finish() }
        root.addView(back)
        searchHide.add(back)


        // Nhắn tin (dán nội dung soạn sẵn vào app tin nhắn) | Nội dung (trang soạn sẵn)
        val msgRow = LinearLayout(this)
        msgRow.orientation = LinearLayout.HORIZONTAL
        val sms = Button(this)
        sms.text = "💬 Gửi tin nhắn"
        sms.isAllCaps = false
        sms.setOnClickListener { sendSms() }
        msgRow.addView(sms, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val note = Button(this)
        note.text = "📝 Nội dung"
        note.isAllCaps = false
        note.setOnClickListener { startActivity(Intent(this, NoteActivity::class.java)) }
        msgRow.addView(note, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(msgRow)
        searchHide.add(msgRow)

        // Đẩy nút Lịch sử cuộc gọi xuống dưới cùng màn hình
        // Vùng gợi ý số khớp (danh bạ máy + danh bạ app), cuộn được
        sugg = LinearLayout(this)
        sugg.orientation = LinearLayout.VERTICAL
        val suggScroll = android.widget.ScrollView(this)
        suggScroll.addView(sugg, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(suggScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val hist = Button(this)
        hist.text = "Lịch sử cuộc gọi"
        hist.isAllCaps = false
        hist.setOnClickListener {
            // Đang nhập số thì mở trang chi tiết của số đó; chưa nhập thì mở danh sách tất cả
            val i = Intent(this, CallHistoryActivity::class.java)
            Phone.normalize(sb.toString())?.let { i.putExtra(CallHistoryActivity.EXTRA_NUMBER, it) }
            startActivity(i)
        }
        root.addView(hist)

        setContentView(root)
        reloadAppCands()
        loadPhoneContacts()
        loadSimButtons()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
        ) askContactsPermission()
        show()

        val d = intent?.data
        if (d?.scheme == "tel") {
            sb.append(d.schemeSpecificPart ?: "")
            show()
        }
    }

    override fun onResume() {
        super.onResume()
        CallService.clearStaleNotifications(applicationContext)
        reloadAppCands()
        loadPhoneContacts()
        show()
    }

    /** Địa điểm đã lưu + danh bạ cũ đã sao lưu trong app. */
    private fun reloadAppCands() {
        try {
            val list = ArrayList<Cand>()
            for (p in SyncHub.db(applicationContext).allPlaces()) {
                if (Phone.isNoPhone(p.phone)) continue
                list.add(Cand(p.name, p.phone, numKey(p.phone), "Vị trí"))
            }
            for ((n, ph) in OldContactsActivity.loadPairs(this)) list.add(Cand(n, ph, numKey(ph), "Danh bạ app"))
            appCands = list
        } catch (e: Exception) {
        }
    }

    /** Đọc toàn bộ danh bạ máy một lần (nền) để tìm số khi gõ. */
    private fun loadPhoneContacts() {
        if (loadingPhone) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        loadingPhone = true
        val cr = applicationContext.contentResolver
        Thread {
            val list = ArrayList<Cand>()
            try {
                cr.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER
                    ), null, null, null
                )?.use { c ->
                    while (c.moveToNext()) {
                        val n = c.getString(0)?.trim().orEmpty()
                        val ph = c.getString(1)?.trim().orEmpty()
                        val k = numKey(ph)
                        if (k.isNotEmpty()) list.add(Cand(if (n.isEmpty()) ph else n, ph, k, "Danh bạ máy"))
                    }
                }
            } catch (e: Exception) {
            }
            // Tính sẵn tên đã bỏ dấu ở luồng nền để lần gõ đầu tiên không bị khựng
            for (c in list) { c.f; c.digits }
            runOnUiThread {
                phoneCands = list
                loadingPhone = false
                if (!isFinishing) show()
            }
        }.start()
    }

    /** Nút Dán nổi ngay dưới ô số: dán số điện thoại (chỉ giữ chữ số và dấu +) từ bộ nhớ tạm. */
    private fun showPasteButton() {
        val btn = Button(this)
        btn.text = "Dán"
        btn.isAllCaps = false
        btn.textSize = 18f
        val pw = android.widget.PopupWindow(
            btn, dp(140), ViewGroup.LayoutParams.WRAP_CONTENT, true
        )
        pw.elevation = dp(8).toFloat()
        pw.isOutsideTouchable = true
        pw.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        btn.setOnClickListener {
            pw.dismiss()
            pasteNumber()
        }
        pw.showAsDropDown(tvNumber, (tvNumber.width - dp(140)) / 2, -dp(20))
    }

    private fun pasteNumber() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = try {
            cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        } catch (e: Exception) {
            null
        }.orEmpty()
        val num = text.filter { it.isDigit() || it == '+' }.take(30)
        if (num.isEmpty()) {
            Toast.makeText(this, "Bộ nhớ tạm chưa có số điện thoại", Toast.LENGTH_SHORT).show()
            return
        }
        sb.setLength(0)
        sb.append(num)
        show()
    }

    private fun add(s: String) {
        if (sb.length < 30) sb.append(s)
        show()
    }

    private fun del() {
        if (sb.isNotEmpty()) sb.deleteCharAt(sb.length - 1)
        show()
    }

    private fun clear() {
        sb.setLength(0)
        show()
    }

    private fun show() {
        applySearchMode()
        tvNumber.text = sb.toString()
        val q = numKey(sb.toString())
        val all = if (q.length >= 3) phoneCands + appCands else emptyList()
        val exact = all.firstOrNull { it.k == q }
        showName(contactName(sb.toString()) ?: exact?.name ?: "")
        val sq = etSearch.text.toString().trim()
        if (sq.isNotEmpty()) showSearchResults(sq) else showSuggestions(q, all)
    }

    private fun hideKeyboard() {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
            imm.hideSoftInputFromWindow(etSearch.windowToken, 0)
            etSearch.clearFocus()
        } catch (e: Exception) {
        }
    }

    /** Kết quả tìm theo tên hoặc số trong danh bạ máy, vị trí đã lưu và danh bạ app; bấm vào để điền số. */
    private fun showSearchResults(sq: String) {
        sugg.removeAllViews()
        val qn = foldText(sq)
        val qd = sq.filter { it.isDigit() }
        val digitsOnly = qd.isNotEmpty() && sq.all { it.isDigit() || it == '+' || it == ' ' || it == '.' || it == '-' }
        val seen = HashSet<String>()
        val found = (phoneCands + appCands).filter { c ->
            val byName = c.f.contains(qn)
            val byNum = digitsOnly && qd.length >= 2 && (c.k.contains(numKey(qd)) || c.digits.contains(qd))
            (byName || byNum) && seen.add(c.name + "|" + c.k)
        }.take(25)
        if (found.isEmpty()) {
            val t = TextView(this)
            t.text = "Không tìm thấy"
            t.textSize = 16f
            t.setTextColor(Color.GRAY)
            t.gravity = Gravity.CENTER
            t.setPadding(dp(16), dp(16), dp(16), dp(16))
            sugg.addView(t)
            return
        }
        for (c in found) {
            val t = TextView(this)
            t.text = c.name + "\n☎ " + c.phone + (if (c.src.isNotEmpty()) "  ·  " + c.src else "")
            t.textSize = 16f
            t.setTextColor(Color.BLACK)
            t.setPadding(dp(16), dp(8), dp(16), dp(8))
            val bg = android.graphics.drawable.GradientDrawable()
            bg.setColor(Color.parseColor("#EEEEEE"))
            bg.cornerRadius = dp(12).toFloat()
            t.background = bg
            t.setOnClickListener {
                sb.setLength(0)
                sb.append(c.phone.filter { ch -> ch.isDigit() || ch == '+' }.take(30))
                etSearch.setText("")
                hideKeyboard()
                show()
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(dp(6), dp(3), dp(6), dp(3))
            sugg.addView(t, lp)
        }
    }

    /** Hiện tối đa 6 số có chứa dãy số đang gõ, bấm vào để điền số đó. */
    private fun showSuggestions(q: String, all: List<Cand>) {
        sugg.removeAllViews()
        if (q.length < 3) return
        val seen = HashSet<String>()
        val found = all.filter { it.k != q && it.k.contains(q) && seen.add(it.k) }.take(6)
        for (c in found) {
            val t = TextView(this)
            t.text = c.name + "\n☎ " + c.phone
            t.textSize = 16f
            t.setTextColor(Color.BLACK)
            t.setPadding(dp(16), dp(8), dp(16), dp(8))
            val bg = android.graphics.drawable.GradientDrawable()
            bg.setColor(Color.parseColor("#EEEEEE"))
            bg.cornerRadius = dp(12).toFloat()
            t.background = bg
            t.setOnClickListener {
                sb.setLength(0)
                sb.append(c.phone.filter { ch -> ch.isDigit() || ch == '+' }.take(30))
                show()
            }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.setMargins(dp(6), dp(3), dp(6), dp(3))
            sugg.addView(t, lp)
        }
    }

    /** Tên dài: thu nhỏ chữ (22sp → 14sp) cho vừa 1 dòng; vẫn dài thì để 14sp và cho vuốt ngang. */
    private fun showName(name: String) {
        tvName.text = name
        nameScroll.scrollTo(0, 0)
        val lp = tvName.layoutParams as android.widget.FrameLayout.LayoutParams
        if (name.isEmpty()) {
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT
            tvName.layoutParams = lp
            return
        }
        nameScroll.post {
            val avail = nameScroll.width - nameScroll.paddingLeft - nameScroll.paddingRight
            if (avail <= 0) return@post
            val paint = android.text.TextPaint(tvName.paint)
            paint.typeface = tvName.typeface
            var size = 22f
            val min = 14f
            val d = resources.displayMetrics.scaledDensity
            paint.textSize = size * d
            while (paint.measureText(name) > avail && size > min) {
                size -= 1f
                paint.textSize = size * d
            }
            tvName.textSize = size
            if (paint.measureText(name) > avail) {
                // vẫn quá dài: rộng đúng bằng chữ, canh trái để vuốt xem hết
                lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
                tvName.gravity = Gravity.CENTER_VERTICAL or Gravity.START
            } else {
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                tvName.gravity = Gravity.CENTER
            }
            tvName.layoutParams = lp
        }
    }

    /** Xin quyền đọc danh bạ một lần để hiện tên người đã lưu số này. */
    private fun askContactsPermission() {
        if (askedContacts) return
        askedContacts = true
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) contactsPermLauncher.launch(Manifest.permission.READ_CONTACTS)
    }

    /** Tên trong danh bạ của số đang nhập, null nếu chưa lưu hoặc chưa có quyền. */
    private fun contactName(number: String): String? {
        if (number.length < 3) return null
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) return null
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)
            )
            contentResolver.query(
                uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null }
        } catch (e: Exception) {
            null
        }
    }

    private fun startCall(h: PhoneAccountHandle? = null) {
        val n = sb.toString()
        if (n.isEmpty()) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            call(n, h)
        } else {
            pendingNumber = n
            pendingHandle = h
            permLauncher.launch(Manifest.permission.CALL_PHONE)
        }
    }

    /** Các SIM đang dùng để gọi (máy hai SIM sẽ có hai tài khoản). */
    private fun simAccounts(): List<PhoneAccountHandle> = Sims.accounts(this)

    /** Máy hai SIM: hiện Gọi SIM 1 và Gọi SIM 2 để chọn. Máy một SIM: giữ nút Gọi như cũ. */
    private fun loadSimButtons(askPerm: Boolean = true) {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted && askPerm) {
            phonePermLauncher.launch(Manifest.permission.READ_PHONE_STATE)
            return
        }
        simBtns.forEach { last.removeView(it) }
        simBtns.clear()
        val sims = if (granted) simAccounts() else emptyList()
        val single = callBtn
        if (sims.size >= 2) {
            single?.visibility = View.GONE
            sims.take(2).forEachIndexed { i, h ->
                val b = key("Gọi SIM ${i + 1}", { startCall(h) })
                b.textSize = 15f
                b.setTextColor(Color.WHITE)
                b.setBackgroundColor(Color.parseColor("#2E7D32"))
                last.addView(b, 1 + i)
                simBtns.add(b)
            }
        } else {
            single?.visibility = View.VISIBLE
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun call(n: String, h: PhoneAccountHandle?) {
        try {
            val i = Intent(Intent.ACTION_CALL, Uri.fromParts("tel", n, null))
            if (h != null) i.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, h)
            startActivity(i)
            CallHolder.closeAppSoon(this)
        } catch (e: Exception) {
            Toast.makeText(this, "Không gọi được", Toast.LENGTH_LONG).show()
        }
    }

    /** Mở app tin nhắn: số đang nhập đã điền sẵn, nội dung soạn sẵn được dán vào ô soạn. */
    private fun sendSms() {
        val n = sb.toString()
        if (n.isEmpty()) {
            Toast.makeText(this, "Nhập số trước khi nhắn tin", Toast.LENGTH_SHORT).show()
            return
        }
        val body = getSharedPreferences(NoteActivity.PREFS, MODE_PRIVATE).getString(NoteActivity.KEY, "") ?: ""
        if (body.isBlank()) {
            Toast.makeText(this, "Chưa có nội dung soạn sẵn, bấm nút Nội dung để soạn", Toast.LENGTH_LONG).show()
        }
        try {
            val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(n)))
            i.putExtra("sms_body", body)
            startActivity(i)
        } catch (e: Exception) {
            Toast.makeText(this, "Không mở được app tin nhắn", Toast.LENGTH_LONG).show()
        }
    }

    private fun openLocation() {
        val n = sb.toString()
        if (Phone.normalize(n) == null) {
            Toast.makeText(this, "Nhập đủ số điện thoại để xem vị trí", Toast.LENGTH_SHORT).show()
            return
        }
        val i = Intent(this, MainActivity::class.java)
        i.action = Intent.ACTION_VIEW
        i.data = Uri.fromParts("tel", n, null)
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(i)
        finish()
    }
}

private val MARKS = Regex("\\p{Mn}+")

/** Bỏ dấu, chữ thường, để gõ "nguyen" vẫn tìm ra "Nguyễn". */
private fun foldText(s: String): String {
    val n = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
    return MARKS.replace(n, "").replace('đ', 'd')
}
