package com.vitriso.app

object Phone {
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
