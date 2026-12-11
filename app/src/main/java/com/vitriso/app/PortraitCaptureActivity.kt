package com.vitriso.app

import android.graphics.Typeface
import android.os.Bundle
import android.widget.TextView
import com.journeyapps.barcodescanner.CaptureActivity

/** Màn hình quét mã luôn hiển thị dọc (portrait), không xoay ngang. */
class PortraitCaptureActivity : CaptureActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Chữ hướng dẫn ("Quét mã lần 1 · tên") phóng to cho dễ đọc
        val id = resources.getIdentifier("zxing_status_view", "id", packageName)
        if (id != 0) {
            findViewById<TextView>(id)?.let {
                it.textSize = 26f
                it.setTypeface(it.typeface, Typeface.BOLD)
            }
        }
    }
}
