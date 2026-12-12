package com.vitriso.app

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Chia sẻ / nhập dữ liệu: một file .zip chứa data.json (số điện thoại, tên, vị trí, tên ảnh)
 * và thư mục photos/ (các ảnh của từng vị trí).
 */
object DataShare {

    class ImportResult(
        val added: Int,      // vị trí mới thêm vào máy
        val updated: Int,    // vị trí đã có, được bổ sung thêm ảnh
        val unchanged: Int,  // vị trí đã có, không có gì mới
        val photos: Int,     // số ảnh mới chép vào máy
        val skipped: Int     // dòng dữ liệu lỗi, bỏ qua
    )

    private fun isImage(name: String): Boolean {
        val n = name.lowercase(Locale.ROOT)
        return n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp")
    }

    /** Gói toàn bộ vị trí đã lưu + ảnh vào một file zip trong thư mục cache/share. Trả null nếu chưa có gì để chia sẻ. */
    fun export(ctx: Context, db: Db): File? {
        val places = db.allPlaces()
        if (places.isEmpty()) return null
        val dir = File(ctx.cacheDir, "share")
        dir.mkdirs()
        dir.listFiles()?.forEach { it.delete() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val out = File(dir, "vitri_dulieu_$stamp.zip")
        val photosDir = File(ctx.filesDir, "photos")
        val arr = JSONArray()
        val written = HashSet<String>()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(out))).use { zip ->
            for (p in places) {
                val names = JSONArray()
                for (n in p.photos) {
                    val safe = File(n).name
                    val f = File(photosDir, safe)
                    if (!f.isFile) continue
                    if (written.add(safe)) {
                        zip.putNextEntry(ZipEntry("photos/$safe"))
                        f.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                    names.put(safe)
                }
                arr.put(
                    JSONObject()
                        .put("phone", p.phone)
                        .put("name", p.name)
                        .put("lat", p.lat)
                        .put("lng", p.lng)
                        .put("photos", names)
                )
            }
            val root = JSONObject().put("app", "vitriso").put("version", 1).put("places", arr)
            zip.putNextEntry(ZipEntry("data.json"))
            zip.write(root.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return out
    }

    /**
     * Nhập file zip do người khác chia sẻ.
     * Số chưa có trong máy: thêm mới (kèm ảnh). Số đã có: giữ nguyên tên và vị trí của máy này, chỉ bổ sung ảnh còn thiếu.
     */
    fun import(ctx: Context, db: Db, uri: Uri): ImportResult {
        val tmp = File(ctx.cacheDir, "import_tmp")
        tmp.deleteRecursively()
        tmp.mkdirs()
        try {
            var json: String? = null
            val ins = ctx.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("Không mở được file đã chọn")
            ins.use {
                ZipInputStream(BufferedInputStream(it)).use { zip ->
                    var e = zip.nextEntry
                    while (e != null) {
                        if (!e.isDirectory) {
                            val base = File(e.name).name
                            if (e.name == "data.json") {
                                json = zip.readBytes().toString(Charsets.UTF_8)
                            } else if (e.name.startsWith("photos/") && isImage(base)) {
                                File(tmp, base).outputStream().use { o -> zip.copyTo(o) }
                            }
                        }
                        zip.closeEntry()
                        e = zip.nextEntry
                    }
                }
            }
            val text = json ?: throw IllegalArgumentException("File này không phải dữ liệu chia sẻ của app")
            val root = JSONObject(text)
            if (root.optString("app") != "vitriso") {
                throw IllegalArgumentException("File này không phải dữ liệu chia sẻ của app")
            }
            val arr = root.getJSONArray("places")
            val photosDir = File(ctx.filesDir, "photos")
            photosDir.mkdirs()

            var added = 0
            var updated = 0
            var unchanged = 0
            var photoCount = 0
            var skipped = 0
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val phone = o.optString("phone").trim()
                val lat = o.optDouble("lat", Double.NaN)
                val lng = o.optDouble("lng", Double.NaN)
                if (phone.isEmpty() || lat.isNaN() || lng.isNaN()) {
                    skipped++
                    continue
                }
                val name = o.optString("name").ifBlank { phone }

                val names = ArrayList<String>()
                val pa = o.optJSONArray("photos")
                if (pa != null) {
                    for (j in 0 until pa.length()) {
                        val n = File(pa.optString(j)).name
                        val src = File(tmp, n)
                        if (n.isBlank() || !src.isFile) continue
                        var dst = File(photosDir, n)
                        if (dst.exists()) {
                            if (dst.length() == src.length()) { // cùng một ảnh đã có trong máy
                                names.add(n)
                                continue
                            }
                            // trùng tên nhưng khác ảnh: lưu thành tên khác
                            val ext = n.substringAfterLast('.', "jpg")
                            dst = File(photosDir, n.substringBeforeLast('.') + "_n${System.currentTimeMillis()}_$j.$ext")
                        }
                        src.copyTo(dst, overwrite = false)
                        names.add(dst.name)
                        photoCount++
                    }
                }

                val existing = db.getPlace(phone)
                if (existing == null) {
                    db.insertPlace(Place(phone, name, lat, lng, names.joinToString(",").ifEmpty { null }))
                    added++
                } else {
                    val merged = (existing.photos + names).distinct()
                    if (merged.size != existing.photos.size) {
                        db.setPhoto(phone, merged.joinToString(","))
                        updated++
                    } else {
                        unchanged++
                    }
                }
            }
            return ImportResult(added, updated, unchanged, photoCount, skipped)
        } finally {
            tmp.deleteRecursively()
        }
    }
}
