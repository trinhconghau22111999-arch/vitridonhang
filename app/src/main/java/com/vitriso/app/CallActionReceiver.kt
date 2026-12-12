package com.vitriso.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.Call

/** Nút "Kết thúc" trên thanh thông báo cuộc gọi. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_HANGUP) return
        val c = CallHolder.current() ?: return
        if (c.state == Call.STATE_RINGING) c.reject(false, null) else c.disconnect()
    }

    companion object {
        const val ACTION_HANGUP = "com.vitriso.app.action.HANGUP"
    }
}
