package com.vitriso.app

import android.content.ContentValues
import android.content.Context
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ghi âm cuộc gọi. Thử nguồn VOICE_CALL trước (ghi cả hai chiều, chỉ một số máy cho phép).
 * Máy không hỗ trợ thì lùi về micro (cần bật loa ngoài mới thu được tiếng người kia).
 * File lưu vào Nhạc/CallRecords (Android 10+) hoặc thư mục riêng của app (máy cũ).
 */
class CallRecorder(private val ctx: Context) {
    private var mr: MediaRecorder? = null
    private var pfd: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var file: File? = null

    val isRecording: Boolean get() = mr != null

    /** true: ghi trực tiếp cả hai chiều (VOICE_CALL); false: ghi qua micro. */
    var twoWay = false
        private set

    /** Bắt đầu ghi. Trả false nếu máy không ghi được bằng cách nào. */
    fun start(number: String): Boolean {
        if (mr != null) return true
        val sources = intArrayOf(MediaRecorder.AudioSource.VOICE_CALL, MediaRecorder.AudioSource.MIC)
        for (src in sources) {
            if (tryStart(src, number)) {
                twoWay = src == MediaRecorder.AudioSource.VOICE_CALL
                return true
            }
        }
        return false
    }

    private fun tryStart(src: Int, number: String): Boolean {
        var r: MediaRecorder? = null
        try {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val safe = number.filter { it.isDigit() || it == '+' }.ifEmpty { "khong_ro" }
            openTarget("GoiDien_${safe}_$stamp.m4a")
            r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else @Suppress("DEPRECATION") MediaRecorder()
            r.setAudioSource(src)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(96000)
            r.setAudioSamplingRate(44100)
            val p = pfd
            if (p != null) r.setOutputFile(p.fileDescriptor) else r.setOutputFile(file!!.absolutePath)
            r.prepare()
            r.start()
            mr = r
            return true
        } catch (e: Exception) {
            try { r?.release() } catch (_: Exception) {}
            discardTarget()
            return false
        }
    }

    private fun openTarget(name: String) {
        if (Build.VERSION.SDK_INT >= 29) {
            val v = ContentValues()
            v.put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            v.put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            v.put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/CallRecords")
            v.put(MediaStore.Audio.Media.IS_PENDING, 1)
            val u = ctx.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, v)
                ?: throw IllegalStateException("không tạo được file")
            uri = u
            pfd = ctx.contentResolver.openFileDescriptor(u, "w")
        } else {
            val dir = ctx.getExternalFilesDir("CallRecords") ?: ctx.filesDir
            dir.mkdirs()
            file = File(dir, name)
        }
    }

    private fun discardTarget() {
        try { pfd?.close() } catch (_: Exception) {}
        pfd = null
        try { uri?.let { ctx.contentResolver.delete(it, null, null) } } catch (_: Exception) {}
        uri = null
        try { file?.delete() } catch (_: Exception) {}
        file = null
    }

    /** Dừng ghi. Trả nơi lưu file, hoặc null nếu bản ghi quá ngắn / lỗi. */
    fun stop(): String? {
        val r = mr ?: return null
        mr = null
        var ok = true
        try { r.stop() } catch (e: Exception) { ok = false }
        try { r.release() } catch (_: Exception) {}
        try { pfd?.close() } catch (_: Exception) {}
        pfd = null
        if (!ok) {
            discardTarget()
            return null
        }
        val u = uri
        val f = file
        uri = null
        file = null
        if (u != null) {
            try {
                val v = ContentValues()
                v.put(MediaStore.Audio.Media.IS_PENDING, 0)
                ctx.contentResolver.update(u, v, null, null)
            } catch (_: Exception) {}
            return "Nhạc/CallRecords"
        }
        return f?.absolutePath
    }
}
