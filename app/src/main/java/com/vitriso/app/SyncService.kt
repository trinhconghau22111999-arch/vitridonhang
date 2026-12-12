package com.vitriso.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/** Một Db và một Sync dùng chung cho cả app lẫn dịch vụ nền (để bộ nhớ đệm không lệch nhau). */
object SyncHub {
    @Volatile private var dbInst: Db? = null
    @Volatile private var syncInst: Sync? = null

    @Synchronized
    fun db(ctx: Context): Db = dbInst ?: Db(ctx.applicationContext).also { dbInst = it }

    @Synchronized
    fun sync(ctx: Context): Sync = syncInst ?: Sync(ctx.applicationContext, db(ctx)).also { syncInst = it }
}

/**
 * Dịch vụ nền: giữ Sync chạy kể cả khi không mở app, nên thêm vị trí ở app này
 * thì app kia (cùng Mã đồng bộ, cùng Wi-Fi) tự nhận được.
 */
class SyncService : Service() {

    companion object {
        private const val CH = "sync_bg"
        private const val NOTIF_ID = 7301

        /** Bật dịch vụ nền nếu đã nhập Mã đồng bộ (gọi khi mở app, khi mở máy, khi cập nhật app). */
        fun ensure(ctx: Context) {
            val c = ctx.applicationContext
            val s = SyncHub.sync(c)
            if (!s.enabled()) {
                stop(c)
                return
            }
            try {
                val i = Intent(c, SyncService::class.java)
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
            } catch (e: Exception) {
                // Hệ thống không cho khởi động dịch vụ nền lúc này: ít nhất chạy trong tiến trình hiện tại
                s.start()
            }
        }

        fun stop(ctx: Context) {
            val c = ctx.applicationContext
            SyncHub.sync(c).stop()
            try { c.stopService(Intent(c, SyncService::class.java)) } catch (_: Exception) {}
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        val s = SyncHub.sync(this)
        if (!s.enabled()) {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
            stopSelf()
            return START_NOT_STICKY
        }
        s.start()
        return START_STICKY
    }

    private fun goForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CH, "Đồng bộ vị trí chạy nền", NotificationManager.IMPORTANCE_MIN)
            ch.setSound(null, null)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
        val open = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n: Notification = NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Đang đồng bộ vị trí giữa các app")
            .setContentText("Chạy nền, không cần mở app")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIF_ID, n)
            }
        } catch (_: Exception) {
        }
    }
}

/** Mở máy / cập nhật app xong thì tự bật lại đồng bộ nền. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try { SyncService.ensure(context) } catch (_: Exception) {}
    }
}
