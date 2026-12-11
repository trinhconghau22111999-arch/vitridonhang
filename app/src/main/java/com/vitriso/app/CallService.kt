package com.vitriso.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import androidx.core.app.NotificationCompat

/**
 * Dịch vụ cuộc gọi của hệ thống. Khi app được đặt làm app gọi mặc định,
 * mọi cuộc gọi đến / đi đều đi qua đây và hiện ở màn hình InCallActivity.
 */
class CallService : InCallService() {

    private val ringCb = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            if (state != Call.STATE_RINGING) cancelNotif()
        }
    }

    override fun onCreate() {
        super.onCreate()
        CallHolder.service = this
    }

    override fun onDestroy() {
        CallHolder.service = null
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallHolder.add(call)
        if (call.state == Call.STATE_RINGING) {
            call.registerCallback(ringCb)
            showIncoming(call)
        }
        openUi(false)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        call.unregisterCallback(ringCb)
        CallHolder.remove(call)
        cancelNotif()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        super.onCallAudioStateChanged(audioState)
        CallHolder.changed()
    }

    private fun uiIntent(answer: Boolean): Intent {
        val i = Intent(this, InCallActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (answer) i.putExtra("answer", true)
        return i
    }

    private fun openUi(answer: Boolean) {
        try {
            startActivity(uiIntent(answer))
        } catch (e: Exception) {
            // nền chặn mở màn hình: đã có thông báo toàn màn hình cho cuộc gọi đến
        }
    }

    private fun showIncoming(call: Call) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel("incoming", "Cuộc gọi đến", NotificationManager.IMPORTANCE_HIGH)
            ch.setSound(null, null)
            nm.createNotificationChannel(ch)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 1, uiIntent(false), flags)
        val answer = PendingIntent.getActivity(this, 2, uiIntent(true), flags)
        val num = call.details?.handle?.schemeSpecificPart ?: "Số không rõ"
        val n = NotificationCompat.Builder(this, "incoming")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Cuộc gọi đến")
            .setContentText(num)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .addAction(0, "Trả lời", answer)
            .build()
        try {
            nm.notify(NOTIF_ID, n)
        } catch (e: Exception) {
        }
    }

    private fun cancelNotif() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIF_ID)
    }

    companion object {
        const val NOTIF_ID = 4711
    }
}
