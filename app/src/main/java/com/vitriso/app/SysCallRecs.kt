package com.vitriso.app

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.Normalizer

/**
 * Bản ghi âm cuộc gọi do app ghi âm của máy tạo, nằm ở bộ nhớ trong:
 * Recordings/sound_recorder/call_rec. Tên file thường là số điện thoại hoặc tên lưu trong danh bạ.
 * App chỉ đọc để nghe lại, không tự ghi âm.
 */
object SysCallRecs {
    const val DIR = "Recordings/sound_recorder/call_rec"

    class Rec(val name: String, val modified: Long, val loc: String)

    fun permission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasPermission(ctx: Context): Boolean =
        ctx.checkSelfPermission(permission()) == PackageManager.PERMISSION_GRANTED

    /** Toàn bộ file trong thư mục ghi âm cuộc gọi của máy. */
    fun list(ctx: Context): List<Rec> {
        val out = ArrayList<Rec>()
        val seen = HashSet<String>()
        try {
            val sel: String
            val args: Array<String>
            if (Build.VERSION.SDK_INT >= 29) {
                sel = MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?"
                args = arrayOf("$DIR%")
            } else {
                @Suppress("DEPRECATION")
                sel = MediaStore.MediaColumns.DATA + " LIKE ?"
                args = arrayOf("%/$DIR/%")
            }
            val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            ctx.contentResolver.query(
                base,
                arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.DISPLAY_NAME,
                    MediaStore.Audio.Media.DATE_MODIFIED
                ),
                sel, args, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    val uri = ContentUris.withAppendedId(base, c.getLong(0)).toString()
                    if (seen.add(name)) out.add(Rec(name, c.getLong(2) * 1000L, uri))
                }
            }
        } catch (e: Exception) {
        }
        // Dự phòng: đọc thẳng thư mục (khi MediaStore chưa kịp quét file)
        try {
            val root = File(Environment.getExternalStorageDirectory(), DIR)
            root.walkTopDown().maxDepth(3).filter { it.isFile }.forEach {
                if (seen.add(it.name)) out.add(Rec(it.name, it.lastModified(), it.absolutePath))
            }
        } catch (e: Exception) {
        }
        return out
    }

    private fun fold(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace('đ', 'd')

    /**
     * Tìm bản ghi của một cuộc gọi: lưu trong lúc cuộc gọi diễn ra (giờ lưu file nằm trong khoảng gọi)
     * và tên file chứa số điện thoại hoặc tên danh bạ.
     */
    fun find(recs: List<Rec>, rawNumber: String, callStart: Long, durSec: Long, nameOf: () -> String?): Rec? {
        if (durSec <= 0) return null
        val lo = callStart - 30_000L
        val hi = callStart + durSec * 1000L + 300_000L
        val inTime = recs.filter { it.modified in lo..hi }
        if (inTime.isEmpty()) return null
        val tail = Phone.normalize(rawNumber)?.takeLast(9)?.takeIf { it.length >= 6 }
        val name = if (inTime.isNotEmpty()) nameOf()?.let { fold(it).trim() }?.takeIf { it.length >= 2 } else null
        val end = callStart + durSec * 1000L
        return inTime.filter { r ->
            val digits = r.name.filter { it.isDigit() }
            (tail != null && digits.contains(tail)) || (name != null && fold(r.name).contains(name))
        }.minByOrNull { Math.abs(it.modified - end) }
    }
}
