package com.vitriso.app

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.TelecomManager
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

    private val uiHandler = Handler(Looper.getMainLooper())

    /**
     * Sau khi bấm gọi: chờ 2 giây cho màn hình gọi hiện lên rồi tắt app này đi
     * (đóng bàn phím / màn hình chính phía dưới; nếu màn hình gọi là của hệ thống thì tắt hẳn tiến trình app). Màn hình cuộc gọi nằm phía trên nên vẫn giữ,
     * gọi xong thì tự thoát về màn hình chính. Nếu cuộc gọi không được thực hiện thì không tắt.
     */
    fun closeAppSoon(a: Activity) {
        uiHandler.postDelayed({
            if (a.isFinishing || a.isDestroyed) return@postDelayed
            val inCall = hasLiveCall() || try {
                (a.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).isInCall
            } catch (e: Exception) {
                false
            }
            if (!inCall) return@postDelayed
            val isDefault = try {
                (a.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).defaultDialerPackage == a.packageName
            } catch (e: Exception) {
                false
            }
            if (isDefault) {
                // Đang là app gọi mặc định: màn hình gọi cũng là của app này, chỉ đóng các màn hình phía dưới
                a.finishAffinity()
            } else {
                // Màn hình gọi là của hệ thống: tắt hẳn app (dừng dịch vụ nền, xoá khỏi đa nhiệm, kết thúc tiến trình)
                try {
                    a.stopService(android.content.Intent(a, SyncService::class.java))
                } catch (e: Exception) {
                }
                a.finishAndRemoveTask()
                uiHandler.postDelayed({ android.os.Process.killProcess(android.os.Process.myPid()) }, 400L)
            }
        }, 2000L)
    }
}
