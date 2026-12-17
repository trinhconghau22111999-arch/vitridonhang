package com.vitriso.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract

/**
 * Tên hiện trên màn hình cuộc gọi: ưu tiên danh bạ máy, không có thì lấy tên đã lưu trong danh bạ app.
 * Kết quả được nhớ theo số để màn hình gọi (làm mới mỗi giây) không phải truy vấn danh bạ liên tục.
 */
object CallerName {
    private class Entry(val name: String?, val at: Long)

    private val cache = HashMap<String, Entry>()
    private const val TTL = 15_000L

    /** Tên trong danh bạ máy (null nếu không có hoặc chưa cấp quyền đọc danh bạ). */
    fun deviceName(ctx: Context, rawNumber: String): String? {
        if (rawNumber.isEmpty()) return null
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val now = System.currentTimeMillis()
        synchronized(cache) {
            val e = cache[rawNumber]
            if (e != null && now - e.at < TTL) return e.name
        }
        var found: String? = null
        try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(rawNumber))
            ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) found = c.getString(0)?.trim()?.takeIf { it.isNotEmpty() }
            }
            // Số lưu dạng 0xxx nhưng cuộc gọi tới dạng +84xxx (hoặc ngược lại): thử thêm dạng đã chuẩn hóa
            if (found == null) {
                val n = Phone.normalize(rawNumber)
                if (n != null && n != rawNumber) {
                    val uri2 = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n))
                    ctx.contentResolver.query(uri2, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) found = c.getString(0)?.trim()?.takeIf { it.isNotEmpty() }
                    }
                }
            }
        } catch (_: Exception) {
        }
        synchronized(cache) { cache[rawNumber] = Entry(found, now) }
        return found
    }

    /** Tên cần hiện, hoặc null nếu cả hai danh bạ đều chưa có tên cho số này. */
    fun resolve(ctx: Context, db: Db, rawNumber: String): String? {
        deviceName(ctx, rawNumber)?.let { return it }
        val key = Phone.normalize(rawNumber) ?: return null
        val n = db.getPlace(key)?.name?.trim()
        // Tên app mà chỉ là chính số (người dùng không nhập tên) thì coi như chưa có tên
        return if (n.isNullOrEmpty() || n.filter { it.isDigit() } == key) null else n
    }
}
