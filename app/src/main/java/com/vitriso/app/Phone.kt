package com.vitriso.app

object Phone {
    /**
     * Vị trí lưu KHÔNG có số điện thoại (gõ # rồi bấm Tìm): dùng một mã riêng làm khoá thay cho số.
     * Số thật chỉ gồm chữ số nên mã bắt đầu bằng chữ "np" không bao giờ trùng với số nào.
     */
    private const val NO_PHONE_PREFIX = "np"

    fun isNoPhone(key: String): Boolean = key.startsWith(NO_PHONE_PREFIX)

    /** Mã mới cho một vị trí không số (mỗi lần lưu một mã khác nhau, lưu được vô số lần). */
    fun newNoPhoneKey(exists: (String) -> Boolean): String {
        var k = NO_PHONE_PREFIX + System.currentTimeMillis()
        var n = 0
        while (exists(k)) k = NO_PHONE_PREFIX + System.currentTimeMillis() + "_" + (++n)
        return k
    }

    /** Tên mặc định khi người dùng không nhập tên: chính số, hoặc "Vị trí giờ:phút ngày/tháng" nếu không có số. */
    fun defaultName(key: String): String =
        if (isNoPhone(key)) "Vị trí " + java.text.SimpleDateFormat("HH:mm dd/MM", java.util.Locale.US).format(java.util.Date())
        else key

    /** Tách và chuẩn hóa số điện thoại: bỏ khoảng trắng/dấu, +84 -> 0. */
    fun normalize(raw: String): String? {
        val m = Regex("\\+?\\d[\\d\\s.\\-()]{4,}\\d").find(raw) ?: return null
        var s = m.value.filter { it.isDigit() || it == '+' }
        if (s.startsWith("+84")) {
            s = "0" + s.substring(3)
        } else if (s.startsWith("84") && s.length >= 11) {
            s = "0" + s.substring(2)
        }
        s = s.filter { it.isDigit() }
        return if (s.length in 6..15) s else null
    }

    /** Chặt hơn normalize(): chỉ nhận chuỗi chọn trông đúng là số điện thoại (tránh nhầm ngày tháng...). */
    fun looksLikePhone(sel: String): String? {
        val t = sel.trim()
        if (t.length > 25) return null
        if (!(t.startsWith("0") || t.startsWith("+") || t.startsWith("84"))) return null
        if (!t.all { it.isDigit() || it in "+ .-()" }) return null
        val n = normalize(t) ?: return null
        return if (n.length in 9..12) n else null
    }
}
