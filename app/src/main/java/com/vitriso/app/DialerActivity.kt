package com.vitriso.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/** Trang bàn phím gọi điện. */
class DialerActivity : AppCompatActivity() {

    private lateinit var tvNumber: TextView
    private val sb = StringBuilder()
    private var pendingNumber: String? = null

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            val n = pendingNumber
            pendingNumber = null
            if (n != null) {
                if (ok) call(n) else Toast.makeText(this, "Cần cấp quyền gọi điện", Toast.LENGTH_LONG).show()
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.WHITE)
        root.setPadding(dp(12), dp(40), dp(12), dp(16))

        tvNumber = TextView(this)
        tvNumber.textSize = 34f
        tvNumber.gravity = Gravity.CENTER
        tvNumber.setTextColor(Color.BLACK)
        tvNumber.hint = "Nhập số"
        root.addView(
            tvNumber,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(80))
        )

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
        }

        val last = LinearLayout(this)
        last.orientation = LinearLayout.HORIZONTAL
        last.addView(key("Vị trí", { openLocation() }).also { it.textSize = 14f })
        val callBtn = key("Gọi", { startCall() })
        callBtn.textSize = 18f
        callBtn.setTextColor(Color.WHITE)
        callBtn.setBackgroundColor(Color.parseColor("#2E7D32"))
        last.addView(callBtn)
        last.addView(
            key("\u232B", { del() }, { clear() })
        )
        root.addView(last)

        val back = Button(this)
        back.text = "Về bản đồ"
        back.isAllCaps = false
        back.setOnClickListener { finish() }
        root.addView(back)

        setContentView(root)

        val d = intent?.data
        if (d?.scheme == "tel") {
            sb.append(d.schemeSpecificPart ?: "")
            show()
        }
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
        tvNumber.text = sb.toString()
    }

    private fun startCall() {
        val n = sb.toString()
        if (n.isEmpty()) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            call(n)
        } else {
            pendingNumber = n
            permLauncher.launch(Manifest.permission.CALL_PHONE)
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun call(n: String) {
        try {
            startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", n, null)))
        } catch (e: Exception) {
            Toast.makeText(this, "Không gọi được", Toast.LENGTH_LONG).show()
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
