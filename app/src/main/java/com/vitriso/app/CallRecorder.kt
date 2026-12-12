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
 * Ghi âm cuộc gọi bằng nguồn VOICE_CALL (ghi cả hai chiều, chỉ một số máy cho phép).
 * Máy không hỗ trợ thì start() trả false, app không ghi và ẩn nút ghi âm.
 * File lưu vào Nhạc/CallRecords (Android 10+) hoặc thư mục riêng của app (máy cũ).
 */
class CallRecorder(private val ctx: Context) {
    private var mr: MediaRecorder? = null
    private var pfd: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var file: File? = null
    private var startMs = 0L
    private var recNumber = ""

    /** Lý do thất bại lần thử gần nhất (để báo cho người dùng). */
    var lastError = ""
        private set

    val isRecording: Boolean get() = mr != null

    /** Nguồn âm đang dùng: VOICE_CALL = ghi cả hai chiều; nguồn khác = chỉ thu qua micro (một chiều). */
    var source = -1
        private set

    val bothSides: Boolean get() = source == MediaRecorder.AudioSource.VOICE_CALL

    /**
     * Bắt đầu ghi. Thử lần lượt: VOICE_CALL (cả hai chiều) -> VOICE_COMMUNICATION -> MIC.
     * Trả false nếu máy không cho ghi bằng nguồn nào.
     */
    fun start(number: String): Boolean {
        if (mr != null) return true
        val errs = ArrayList<String>()
        for (src in intArrayOf(
            MediaRecorder.AudioSource.VOICE_CALL,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.MIC
        )) {
            if (tryStart(src, number)) {
                source = src
                return true
            }
            errs.add(lastError)
        }
        lastError = errs.firstOrNull() ?: lastError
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
            startMs = System.currentTimeMillis()
            recNumber = number
            return true
        } catch (e: Exception) {
            lastError = e.javaClass.simpleName + (e.message?.let { ": " + it.take(70) } ?: "")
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
            CallRecIndex.add(ctx, startMs, System.currentTimeMillis(), recNumber, u.toString())
            return "Nhạc/CallRecords"
        }
        if (f != null) CallRecIndex.add(ctx, startMs, System.currentTimeMillis(), recNumber, f.absolutePath)
        return f?.absolutePath
    }
}

/** Danh sách bản ghi âm (số, thời điểm, nơi lưu) để trang lịch sử cuộc gọi nối với từng cuộc gọi. */
object CallRecIndex {
    class Rec(val start: Long, val end: Long, val number: String, val loc: String)

    private const val PREFS = "callrec"
    private const val KEY = "index"

    @Synchronized
    fun add(ctx: Context, start: Long, end: Long, number: String, loc: String) {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val norm = Phone.normalize(number) ?: number
        val lines = ArrayList<String>((p.getString(KEY, "") ?: "").split("\n").filter { it.isNotBlank() })
        lines.add("$start\t$end\t$norm\t$loc")
        while (lines.size > 1000) lines.removeAt(0)
        p.edit().putString(KEY, lines.joinToString("\n")).apply()
    }

    @Synchronized
    fun all(ctx: Context): List<Rec> {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val out = ArrayList<Rec>()
        for (l in (p.getString(KEY, "") ?: "").split("\n")) {
            val f = l.split("\t")
            if (f.size < 4) continue
            val a = f[0].toLongOrNull() ?: continue
            val b = f[1].toLongOrNull() ?: continue
            out.add(Rec(a, b, f[2], f[3]))
        }
        return out
    }
}
