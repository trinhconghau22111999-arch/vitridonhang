package com.vitriso.app

import android.telecom.Call
import android.telecom.InCallService

/** Giữ danh sách cuộc gọi hiện tại để màn hình cuộc gọi đọc và cập nhật. */
object CallHolder {
    val calls = ArrayList<Call>()
    var service: InCallService? = null
    var onChange: (() -> Unit)? = null
    /** Dịch vụ cuộc gọi dùng để cập nhật thanh thông báo cuộc gọi đang diễn ra. */
    var serviceListener: (() -> Unit)? = null

    private val cb = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) = changed()
        override fun onDetailsChanged(call: Call, details: Call.Details) = changed()
    }

    fun add(call: Call) {
        if (!calls.contains(call)) calls.add(call)
        call.registerCallback(cb)
        changed()
    }

    fun remove(call: Call) {
        call.unregisterCallback(cb)
        calls.remove(call)
        changed()
    }

    /** Cuộc gọi đang đổ chuông được ưu tiên, nếu không thì cuộc gọi mới nhất. */
    fun current(): Call? =
        calls.firstOrNull { it.state == Call.STATE_RINGING } ?: calls.lastOrNull()

    /** Cuộc gọi còn sống (chưa kết thúc). */
    fun hasLiveCall(): Boolean = calls.any { it.state != Call.STATE_DISCONNECTED }

    fun changed() {
        // Cuộc gọi đã kết thúc thì bỏ khỏi danh sách ngay, không chờ hệ thống báo gỡ
        calls.removeAll { it.state == Call.STATE_DISCONNECTED }
        onChange?.invoke()
        serviceListener?.invoke()
    }
}
