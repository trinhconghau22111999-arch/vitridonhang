package com.vitriso.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class Place(
    val phone: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val photo: String? = null
) {
    /** Tên các file ảnh của vị trí (nhiều ảnh cách nhau bằng dấu phẩy). */
    val photos: List<String>
        get() = photo?.split(",")?.filter { it.isNotBlank() } ?: emptyList()
}

/**
 * places: lưu vĩnh viễn, mỗi số điện thoại chỉ một dòng.
 * visits: các ngày mà số đó được tra cứu (dùng để đánh dấu theo ngày).
 */
/** Mã vận đơn gắn với một vị trí; ảnh cục hàng (nếu có) lưu trong thư mục photos. */
data class Tracking(val code: String, val photo: String?, val created: Long)

class Db(ctx: Context) : SQLiteOpenHelper(ctx, "vitriso.db", null, 5) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE places(phone TEXT PRIMARY KEY, name TEXT NOT NULL, " +
                "lat REAL NOT NULL, lng REAL NOT NULL, created INTEGER NOT NULL, photo TEXT, " +
                "updated INTEGER NOT NULL DEFAULT 0)"
        )
        db.execSQL(
            "CREATE TABLE visits(phone TEXT NOT NULL, day TEXT NOT NULL, PRIMARY KEY(phone, day))"
        )
        db.execSQL(
            "CREATE TABLE tracking(id INTEGER PRIMARY KEY AUTOINCREMENT, phone TEXT NOT NULL, " +
                "code TEXT NOT NULL, photo TEXT, created INTEGER NOT NULL)"
        )
        db.execSQL("CREATE TABLE delivered(phone TEXT NOT NULL, day TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY(phone, day))")
        db.execSQL("CREATE TABLE place_deleted(phone TEXT PRIMARY KEY, at INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 4) {
            db.execSQL("CREATE TABLE delivered(phone TEXT NOT NULL, day TEXT NOT NULL, at INTEGER NOT NULL, PRIMARY KEY(phone, day))")
        }
        if (oldVersion < 5) {
            // đồng bộ giữa các app: mốc sửa cuối của từng vị trí + ghi nhớ vị trí đã xóa
            db.execSQL("ALTER TABLE places ADD COLUMN updated INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE places SET updated=created")
            db.execSQL("CREATE TABLE IF NOT EXISTS place_deleted(phone TEXT PRIMARY KEY, at INTEGER NOT NULL)")
        }
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE places ADD COLUMN photo TEXT")
        }
        if (oldVersion < 3) {
            db.execSQL(
                "CREATE TABLE tracking(id INTEGER PRIMARY KEY AUTOINCREMENT, phone TEXT NOT NULL, " +
                    "code TEXT NOT NULL, photo TEXT, created INTEGER NOT NULL)"
            )
        }
    }

    @Volatile private var allCache: List<Place>? = null

    private fun readPlaces(sql: String, args: Array<String>): List<Place> {
        val out = ArrayList<Place>()
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                out.add(Place(c.getString(0), c.getString(1), c.getDouble(2), c.getDouble(3), c.getString(4)))
            }
        }
        return out
    }

    fun getPlace(phone: String): Place? =
        readPlaces("SELECT phone,name,lat,lng,photo FROM places WHERE phone=?", arrayOf(phone)).firstOrNull()

    /** Trả về false nếu số đã tồn tại (không ghi đè). */
    fun insertPlace(p: Place): Boolean {
        allCache = null
        val cv = ContentValues()
        cv.put("phone", p.phone)
        cv.put("name", p.name)
        cv.put("lat", p.lat)
        cv.put("lng", p.lng)
        val now = System.currentTimeMillis()
        cv.put("created", now)
        cv.put("updated", now)
        cv.put("photo", p.photo)
        val ok = writableDatabase.insertWithOnConflict("places", null, cv, SQLiteDatabase.CONFLICT_IGNORE) != -1L
        if (ok) writableDatabase.delete("place_deleted", "phone=?", arrayOf(p.phone))
        return ok
    }

    /**
     * Xoá hẳn một vị trí (kèm lần ghé, đã giao, mã vận đơn).
     * Trả về tên các file ảnh đã gắn với số này để bên ngoài xoá file.
     */
    fun deletePlace(phone: String): List<String> {
        val files = deleteRows(phone)
        setTombstone(phone, System.currentTimeMillis())
        return files
    }

    private fun deleteRows(phone: String): List<String> {
        allCache = null
        val files = ArrayList<String>()
        getPlace(phone)?.let { files.addAll(it.photos) }
        readableDatabase.rawQuery(
            "SELECT photo FROM tracking WHERE phone=? AND photo IS NOT NULL", arrayOf(phone)
        ).use { c ->
            while (c.moveToNext()) {
                c.getString(0).split(",").filter { it.isNotBlank() }.forEach { files.add(it) }
            }
        }
        val d = writableDatabase
        d.beginTransaction()
        try {
            d.delete("places", "phone=?", arrayOf(phone))
            d.delete("visits", "phone=?", arrayOf(phone))
            d.delete("delivered", "phone=?", arrayOf(phone))
            d.delete("tracking", "phone=?", arrayOf(phone))
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
        return files
    }

    fun updateName(phone: String, name: String) {
        allCache = null
        val cv = ContentValues()
        cv.put("name", name)
        cv.put("updated", System.currentTimeMillis())
        writableDatabase.update("places", cv, "phone=?", arrayOf(phone))
    }

    fun insertTracking(phone: String, code: String, photo: String?, created: Long) {
        val cv = ContentValues()
        cv.put("phone", phone)
        cv.put("code", code)
        cv.put("photo", photo)
        cv.put("created", created)
        writableDatabase.insert("tracking", null, cv)
    }

    /** Xóa mã vận đơn tạo trước mốc `before` (đầu ngày hôm nay); trả về tên các ảnh cục hàng đi kèm. */
    fun purgeTrackingBefore(before: Long): List<String> {
        val photos = ArrayList<String>()
        val db = writableDatabase
        db.rawQuery(
            "SELECT photo FROM tracking WHERE created<? AND photo IS NOT NULL", arrayOf(before.toString())
        ).use { c -> while (c.moveToNext()) photos.add(c.getString(0)) }
        db.delete("tracking", "created<?", arrayOf(before.toString()))
        return photos
    }

    fun hasTracking(phone: String, code: String): Boolean =
        readableDatabase.rawQuery(
            "SELECT 1 FROM tracking WHERE phone=? AND code=?", arrayOf(phone, code)
        ).use { c -> c.moveToFirst() }

    /** Các số (vị trí) đã gắn mã này, mới gắn gần nhất đứng đầu. */
    fun phonesByCode(code: String): List<String> {
        val out = ArrayList<String>()
        readableDatabase.rawQuery(
            "SELECT phone FROM tracking WHERE code=? ORDER BY id DESC", arrayOf(code)
        ).use { c ->
            while (c.moveToNext()) {
                val p = c.getString(0)
                if (p !in out) out.add(p)
            }
        }
        return out
    }

    fun trackingOf(phone: String): List<Tracking> {
        val out = ArrayList<Tracking>()
        readableDatabase.rawQuery(
            "SELECT code, photo, created FROM tracking WHERE phone=? ORDER BY id", arrayOf(phone)
        ).use { c ->
            while (c.moveToNext()) out.add(Tracking(c.getString(0), c.getString(1), c.getLong(2)))
        }
        return out
    }

    fun setPhoto(phone: String, photo: String?) {
        allCache = null
        val cv = ContentValues()
        cv.put("photo", photo)
        cv.put("updated", System.currentTimeMillis())
        writableDatabase.update("places", cv, "phone=?", arrayOf(phone))
    }

    /** Trả về true nếu hôm nay số này chưa được đánh dấu trước đó. */
    fun markVisit(phone: String, day: String): Boolean {
        val cv = ContentValues()
        cv.put("phone", phone)
        cv.put("day", day)
        return writableDatabase.insertWithOnConflict("visits", null, cv, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    fun unmarkVisit(phone: String, day: String) {
        writableDatabase.delete("visits", "phone=? AND day=?", arrayOf(phone, day))
    }

    fun isMarked(phone: String, day: String): Boolean {
        return readableDatabase.rawQuery(
            "SELECT 1 FROM visits WHERE phone=? AND day=?", arrayOf(phone, day)
        ).use { c -> c.moveToFirst() }
    }

    /** Đã giao trong ngày: vị trí được ẩn khỏi chuyến nhưng vẫn lưu để xem lại / tìm lại. */
    fun markDelivered(phone: String, day: String, at: Long) {
        val cv = ContentValues()
        cv.put("phone", phone)
        cv.put("day", day)
        cv.put("at", at)
        writableDatabase.insertWithOnConflict("delivered", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun unmarkDelivered(phone: String, day: String) {
        writableDatabase.delete("delivered", "phone=? AND day=?", arrayOf(phone, day))
    }

    fun isDelivered(phone: String, day: String): Boolean =
        readableDatabase.rawQuery(
            "SELECT 1 FROM delivered WHERE phone=? AND day=?", arrayOf(phone, day)
        ).use { c -> c.moveToFirst() }

    fun deliveredPlaces(day: String): List<Place> = readPlaces(
        "SELECT p.phone,p.name,p.lat,p.lng,p.photo FROM places p JOIN delivered v ON v.phone=p.phone " +
            "WHERE v.day=? ORDER BY v.at DESC",
        arrayOf(day)
    )

    fun todayPlaces(day: String): List<Place> = readPlaces(
        "SELECT p.phone,p.name,p.lat,p.lng,p.photo FROM places p JOIN visits v ON v.phone=p.phone " +
            "WHERE v.day=? ORDER BY v.rowid",
        arrayOf(day)
    )

    /** Có cache trong bộ nhớ; tự làm mới khi bảng places thay đổi. */
    fun allPlaces(): List<Place> = allCache ?: readPlaces(
        "SELECT phone,name,lat,lng,photo FROM places ORDER BY name COLLATE NOCASE", emptyArray()
    ).also { allCache = it }

    // ------------------------------------------------------------------ đồng bộ

    class SyncPlace(
        val phone: String, val name: String, val lat: Double, val lng: Double,
        val photo: String?, val updated: Long
    )

    fun syncPlaces(): List<SyncPlace> {
        val out = ArrayList<SyncPlace>()
        readableDatabase.rawQuery("SELECT phone,name,lat,lng,photo,updated FROM places", null).use { c ->
            while (c.moveToNext()) {
                out.add(SyncPlace(c.getString(0), c.getString(1), c.getDouble(2), c.getDouble(3), c.getString(4), c.getLong(5)))
            }
        }
        return out
    }

    fun syncTombstones(): Map<String, Long> {
        val out = HashMap<String, Long>()
        readableDatabase.rawQuery("SELECT phone,at FROM place_deleted", null).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = c.getLong(1)
        }
        return out
    }

    /** Dấu hiệu thay đổi dữ liệu vị trí (đổi khi thêm/sửa/xóa) để biết lúc nào cần đồng bộ. */
    fun syncStamp(): String {
        var a = ""
        readableDatabase.rawQuery("SELECT COUNT(*), IFNULL(MAX(updated),0), IFNULL(SUM(updated),0) FROM places", null).use { c ->
            if (c.moveToFirst()) a = "${c.getLong(0)}:${c.getLong(1)}:${c.getLong(2)}"
        }
        readableDatabase.rawQuery("SELECT COUNT(*), IFNULL(MAX(at),0) FROM place_deleted", null).use { c ->
            if (c.moveToFirst()) a += "/${c.getLong(0)}:${c.getLong(1)}"
        }
        return a
    }

    private fun setTombstone(phone: String, at: Long) {
        val cv = ContentValues()
        cv.put("phone", phone)
        cv.put("at", at)
        writableDatabase.insertWithOnConflict("place_deleted", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun scalar(sql: String, phone: String): Long? =
        readableDatabase.rawQuery(sql, arrayOf(phone)).use { c -> if (c.moveToFirst()) c.getLong(0) else null }

    /** Nhận một vị trí từ máy/app khác: chỉ ghi nếu mới hơn bản đang có. Trả true nếu máy có thay đổi. */
    fun applyRemotePlace(p: SyncPlace): Boolean {
        val tomb = scalar("SELECT at FROM place_deleted WHERE phone=?", p.phone)
        if (tomb != null && tomb >= p.updated) return false
        val cur = scalar("SELECT updated FROM places WHERE phone=?", p.phone)
        if (cur != null && cur >= p.updated) return false
        allCache = null
        val cv = ContentValues()
        cv.put("name", p.name)
        cv.put("lat", p.lat)
        cv.put("lng", p.lng)
        cv.put("photo", p.photo)
        cv.put("updated", p.updated)
        if (cur == null) {
            cv.put("phone", p.phone)
            cv.put("created", p.updated)
            writableDatabase.insert("places", null, cv)
        } else {
            writableDatabase.update("places", cv, "phone=?", arrayOf(p.phone))
        }
        if (tomb != null) writableDatabase.delete("place_deleted", "phone=?", arrayOf(p.phone))
        return true
    }

    /** Nhận lệnh xóa từ máy/app khác. Trả null nếu không có gì đổi, hoặc danh sách file ảnh cần xóa. */
    fun applyRemoteDelete(phone: String, at: Long): List<String>? {
        val tomb = scalar("SELECT at FROM place_deleted WHERE phone=?", phone)
        val cur = scalar("SELECT updated FROM places WHERE phone=?", phone)
        if (cur != null && cur >= at) return null
        if (tomb != null && tomb >= at) return null
        val files = if (cur != null) deleteRows(phone) else emptyList()
        setTombstone(phone, at)
        return files
    }
}
