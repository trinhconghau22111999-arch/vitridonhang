package com.vitriso.app

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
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

    /** modified: giờ lưu file (≈ lúc kết thúc ghi); durMs: độ dài bản ghi (0 nếu không đọc được). */
    class Rec(val name: String, val modified: Long, val loc: String, val durMs: Long)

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
                    MediaStore.Audio.Media.DATE_MODIFIED,
                    MediaStore.Audio.Media.DURATION
                ),
                sel, args, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    val uri = ContentUris.withAppendedId(base, c.getLong(0)).toString()
                    if (seen.add(name)) out.add(Rec(name, c.getLong(2) * 1000L, uri, c.getLong(3)))
                }
            }
        } catch (e: Exception) {
        }
        // Dự phòng: đọc thẳng thư mục (khi MediaStore chưa kịp quét file)
        try {
            val root = File(Environment.getExternalStorageDirectory(), DIR)
            root.walkTopDown().maxDepth(3).filter { it.isFile }.forEach {
                if (seen.add(it.name)) out.add(Rec(it.name, it.lastModified(), it.absolutePath, fileDuration(it)))
            }
        } catch (e: Exception) {
        }
        return out
    }

    private fun fileDuration(f: File): Long {
        val m = MediaMetadataRetriever()
        return try {
            m.setDataSource(f.absolutePath)
            m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            try { m.release() } catch (_: Exception) {}
        }
    }

    private fun fold(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace('đ', 'd')

    /**
     * Tìm bản ghi của một cuộc gọi, khớp chặt để không nghe nhầm bản khác:
     * - giờ lưu file (lúc ghi xong) phải rơi vào lúc cuộc gọi kết thúc: từ (giờ gọi + thời gian đàm thoại - 5 giây)
     *   đến (giờ gọi + thời gian đàm thoại + 90 giây đổ chuông);
     * - bản ghi không được bắt đầu trước giờ gọi, và độ dài khớp thời gian đàm thoại (lệch tối đa 10 giây,
     *   dài hơn tối đa 90 giây nếu máy ghi cả lúc đổ chuông);
     * - tên file phải chứa số điện thoại hoặc tên lưu trong danh bạ.
     * Nhiều bản cùng khớp thì lấy bản có giờ kết thúc và độ dài sát nhất.
     */
    fun find(recs: List<Rec>, rawNumber: String, callStart: Long, durSec: Long, nameOf: () -> String?): Rec? {
        if (durSec <= 0) return null
        val talk = durSec * 1000L
        val expectedEnd = callStart + talk
        val inTime = recs.filter { r ->
            r.modified in (expectedEnd - 5_000L)..(expectedEnd + 90_000L) &&
                (r.durMs <= 0L || (r.durMs in (talk - 10_000L)..(talk + 90_000L) &&
                    r.modified - r.durMs >= callStart - 5_000L))
        }
        if (inTime.isEmpty()) return null
        val tail = Phone.normalize(rawNumber)?.takeLast(9)?.takeIf { it.length >= 6 }
        val name = nameOf()?.let { fold(it).trim() }?.takeIf { it.length >= 2 }
        return inTime.filter { r ->
            val digits = r.name.filter { it.isDigit() }
            (tail != null && digits.contains(tail)) || (name != null && fold(r.name).contains(name))
        }.minByOrNull { r ->
            Math.abs(r.modified - expectedEnd) + (if (r.durMs > 0L) Math.abs(r.durMs - talk) else 0L)
        }
    }
}
