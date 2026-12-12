package com.vitriso.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import java.io.File
import java.io.FileOutputStream
import android.os.Bundle
import android.os.SystemClock
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.zxing.BarcodeFormat
import com.google.zxing.client.android.BeepManager
import com.google.zxing.client.android.Intents
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import com.journeyapps.barcodescanner.camera.CameraSettings

/**
 * Quét liên tục trong MỘT lần mở camera: quét lần 1, vẫn giữ camera và tự quét lần 2.
 * Đủ 2 lần cùng một mã thì tự đóng và trả mã về (không tắt/mở lại giữa chừng).
 */
class ContinuousScanActivity : AppCompatActivity() {

    private lateinit var view: DecoratedBarcodeView
    private lateinit var beep: BeepManager
    companion object {
        const val EXTRA_PHOTO_PATH = "PACK_PHOTO_PATH"
        /** true: chỉ cần 1 lần quét hợp lệ (dùng cho Tìm bằng mã). */
        const val EXTRA_SINGLE = "SCAN_SINGLE"

        /** Chỉ nhận mã gồm chữ IN HOA, số và dấu "_" (không chữ thường, không ký tự khác). */
        private val VALID = Regex("^[A-Z0-9_]+$")
        fun isValidCode(code: String): Boolean = VALID.matches(code)
    }

    private var single = false
    }

    private var photoPath: String? = null
    private var title = ""
    private var first: String? = null
    private var firstAt = 0L
    private var finished = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = intent.getStringExtra(Intents.Scan.PROMPT_MESSAGE) ?: ""
        photoPath = intent.getStringExtra(EXTRA_PHOTO_PATH)
        single = intent.getBooleanExtra(EXTRA_SINGLE, false)
        view = DecoratedBarcodeView(this)
        setContentView(view)

        // Chỉ giải các loại mã vận đơn hay gặp + lấy nét liên tục => nhận nhanh hơn
        val bv = view.barcodeView
        bv.decoderFactory = DefaultDecoderFactory(
            listOf(
                BarcodeFormat.CODE_128, BarcodeFormat.QR_CODE, BarcodeFormat.CODE_39,
                BarcodeFormat.CODE_93, BarcodeFormat.EAN_13, BarcodeFormat.ITF,
                BarcodeFormat.DATA_MATRIX
            )
        )
        bv.cameraSettings = CameraSettings().apply {
            isContinuousFocusEnabled = true
            isBarcodeSceneModeEnabled = true
            isMeteringEnabled = true
            isExposureEnabled = false
        }

        val id = resources.getIdentifier("zxing_status_view", "id", packageName)
        if (id != 0) {
            findViewById<TextView>(id)?.let {
                it.textSize = 24f
                it.setTypeface(it.typeface, Typeface.BOLD)
            }
        }
        beep = BeepManager(this)
        beep.isBeepEnabled = true
        beep.isVibrateEnabled = true
        view.setStatusText("Quét lần 1 · $title")

        view.decodeContinuous(object : BarcodeCallback {
            override fun barcodeResult(result: BarcodeResult) = onCode(result.text?.trim().orEmpty(), result)
            override fun possibleResultPoints(resultPoints: MutableList<com.google.zxing.ResultPoint>?) {}
        })
    }

    private fun onCode(code: String, result: BarcodeResult) {
        if (finished || code.isEmpty()) return
        if (!isValidCode(code)) {
            // Mã có chữ thường / ký tự khác: bỏ qua, tiếp tục quét
            if (first == null) view.setStatusText("Bỏ qua mã không hợp lệ (chỉ nhận chữ HOA, số, _)\n$title")
            return
        }
        if (single) {
            finished = true
            beep.playBeepSoundAndVibrate()
            setResult(RESULT_OK, Intent().putExtra(Intents.Scan.RESULT, code))
            finish()
            return
        }
        val now = SystemClock.elapsedRealtime()
        val f = first
        when {
            f == null -> {
                first = code
                firstAt = now
                beep.playBeepSoundAndVibrate()
                val shot = savePhoto(result)
                view.setStatusText(
                    "Đã quét lần 1: $code" + (if (shot) " · đã chụp ảnh cục hàng" else "") +
                        "\nGiữ nguyên, đang quét lần 2…"
                )
            }
            code == f -> {
                // Cùng một khung hình thì không tính là lần 2: cần cách lần 1 một nhịp ngắn
                if (now - firstAt < 500) return
                finished = true
                beep.playBeepSoundAndVibrate()
                setResult(RESULT_OK, Intent().putExtra(Intents.Scan.RESULT, code))
                finish()
            }
            else -> {
                first = code
                firstAt = now
                beep.playBeepSoundAndVibrate()
                savePhoto(result)
                view.setStatusText("Khác mã lần 1, tính lại lần 1: $code\nĐang quét lần 2…")
            }
        }
    }

    /** Chụp ảnh cục hàng ngay khi quét lần 1: lấy luôn khung hình camera lúc đọc được mã. */
    private fun savePhoto(result: BarcodeResult): Boolean {
        val path = photoPath ?: return false
        return try {
            val bmp = result.bitmap ?: return false
            FileOutputStream(File(path)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            true
        } catch (e: Exception) {
            false
        }
    }

    override fun onResume() {
        super.onResume()
        view.resume()
    }

    override fun onPause() {
        super.onPause()
        view.pause()
    }
}
