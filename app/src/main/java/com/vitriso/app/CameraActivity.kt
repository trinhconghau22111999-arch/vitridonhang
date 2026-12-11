package com.vitriso.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.File

/** Camera ngay trong app: xem trước trực tiếp, bấm nút tròn để chụp, ảnh ghi vào file được truyền vào. */
class CameraActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private lateinit var shutter: Button
    private var imageCapture: ImageCapture? = null
    private var outFile: File? = null
    private var busy = false

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            if (ok) startCamera() else {
                Toast.makeText(this, "Cần quyền camera để chụp ảnh", Toast.LENGTH_LONG).show()
                finish()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent.getStringExtra(EXTRA_PATH)
        if (path == null) {
            finish()
            return
        }
        outFile = File(path)

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        previewView = PreviewView(this)
        previewView.scaleType = PreviewView.ScaleType.FIT_CENTER
        root.addView(
            previewView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()

        shutter = Button(this)
        shutter.text = "●"
        shutter.textSize = 30f
        shutter.setTextColor(Color.parseColor("#1565C0"))
        shutter.setBackgroundResource(android.R.drawable.btn_default)
        shutter.background = android.graphics.drawable.GradientDrawable().also {
            it.shape = android.graphics.drawable.GradientDrawable.OVAL
            it.setColor(Color.WHITE)
            it.setStroke(dp(4), Color.parseColor("#BBBBBB"))
        }
        shutter.setOnClickListener { takePhoto() }
        root.addView(
            shutter,
            FrameLayout.LayoutParams(dp(76), dp(76), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).also {
                it.bottomMargin = dp(32)
            }
        )

        val cancel = TextView(this)
        cancel.text = "Hủy"
        cancel.textSize = 18f
        cancel.setTextColor(Color.WHITE)
        cancel.setTypeface(null, Typeface.BOLD)
        cancel.setPadding(dp(20), dp(16), dp(20), dp(16))
        cancel.setOnClickListener { finish() }
        root.addView(
            cancel,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START
            ).also { it.bottomMargin = dp(46); it.leftMargin = dp(12) }
        )
        setContentView(root)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            permLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(previewView.surfaceProvider)
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetRotation(previewView.display?.rotation ?: android.view.Surface.ROTATION_0)
                    .build()
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                imageCapture = capture
            } catch (e: Exception) {
                Toast.makeText(this, "Không mở được camera: ${e.message}", Toast.LENGTH_LONG).show()
                finish()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun takePhoto() {
        val cap = imageCapture ?: return
        val f = outFile ?: return
        if (busy) return
        busy = true
        shutter.isEnabled = false
        f.parentFile?.mkdirs()
        val opts = ImageCapture.OutputFileOptions.Builder(f).build()
        cap.takePicture(opts, ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                setResult(RESULT_OK)
                finish()
            }

            override fun onError(e: ImageCaptureException) {
                busy = false
                shutter.isEnabled = true
                Toast.makeText(this@CameraActivity, "Chụp lỗi: ${e.message}", Toast.LENGTH_LONG).show()
            }
        })
    }

    companion object {
        const val EXTRA_PATH = "path"
    }
}

/** Dùng thay cho ActivityResultContracts.TakePicture: đưa vào File đích, trả về true nếu đã chụp. */
class InAppCamera : ActivityResultContract<File, Boolean>() {
    override fun createIntent(context: Context, input: File): Intent =
        Intent(context, CameraActivity::class.java).putExtra(CameraActivity.EXTRA_PATH, input.absolutePath)

    override fun parseResult(resultCode: Int, intent: Intent?): Boolean =
        resultCode == android.app.Activity.RESULT_OK
}
