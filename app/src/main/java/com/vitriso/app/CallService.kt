package com.vitriso.app

import android.app.Service
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.widget.Toast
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

    // Tự bật ghi âm khi cuộc gọi kết nối, tự dừng khi cuộc gọi kết thúc
    private val recCb = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            if (state == Call.STATE_ACTIVE) autoStartRecording()
        }
    }

    // Canh giữ: nếu không còn cuộc gọi nào sống mà thông báo vẫn còn thì gỡ ngay (phòng khi hệ thống không báo kết thúc)
    private val watchdog = Handler(Looper.getMainLooper())
    private var watchCount = 0
    private var noCallTicks = 0
    private val watchTick = object : Runnable {
        override fun run() {
            watchCount++
            // Hệ thống báo không còn cuộc gọi nào mà danh sách của mình vẫn giữ: coi như đã kết thúc
            val sysInCall = try {
                (getSystemService(Context.TELECOM_SERVICE) as TelecomManager).isInCall
            } catch (e: Exception) {
                true
            }
            noCallTicks = if (!sysInCall) noCallTicks + 1 else 0
            if (noCallTicks >= 2 && CallHolder.calls.isNotEmpty()) {
                CallHolder.calls.clear()
                CallHolder.changed()
            }
            if (!CallHolder.hasLiveCall()) {
                cancelOngoing()
                cancelNotif()
            } else if (watchCount % 10 == 0) {
                // Làm mới hạn của thông báo (xem ONGOING_TIMEOUT_MS)
                updateOngoing()
            }
            watchdog.postDelayed(this, 3000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        CallHolder.service = this
        CallHolder.serviceListener = { updateOngoing() }
        watchdog.post(watchTick)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        // Hệ thống ngắt dịch vụ khi không còn cuộc gọi: gỡ sạch thông báo
        CallHolder.calls.clear()
        getSharedPreferences("callui", Context.MODE_PRIVATE).edit().putBoolean("quiet", false).apply()
        cancelOngoing()
        cancelNotif()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        watchdog.removeCallbacks(watchTick)
        stopRecording()
        CallHolder.serviceListener = null
        cancelOngoing()
        cancelNotif()
        CallHolder.service = null
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        CallHolder.add(call)
        call.registerCallback(recCb)
        if (call.state == Call.STATE_ACTIVE) autoStartRecording()
        if (call.state == Call.STATE_RINGING) {
            call.registerCallback(ringCb)
            showIncoming(call)
        }
        // Đã tắt app sau khi bấm gọi: hệ thống bật lại dịch vụ, không mở lại màn hình gọi cho cuộc gọi đi đó
        val quiet = getSharedPreferences("callui", Context.MODE_PRIVATE).getBoolean("quiet", false)
        if (!(quiet && call.state != Call.STATE_RINGING)) openUi(false)
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        call.unregisterCallback(ringCb)
        call.unregisterCallback(recCb)
        CallHolder.remove(call)
        if (CallHolder.calls.isEmpty()) {
            getSharedPreferences("callui", Context.MODE_PRIVATE).edit().putBoolean("quiet", false).apply()
        }
        cancelNotif()
        if (!CallHolder.hasLiveCall()) cancelOngoing()
        if (CallHolder.calls.isEmpty() && isRecording()) {
            val where = stopRecording()
            Toast.makeText(
                this,
                if (where != null) "Đã lưu ghi âm cuộc gọi: $where" else "Bản ghi âm quá ngắn, không lưu",
                Toast.LENGTH_LONG
            ).show()
        }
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
            // Cuộc gọi đến chỉ cần hiện lúc đang đổ chuông: tự gỡ sau 60 giây dù app có bị hệ thống tắt giữa chừng
            .setOngoing(false)
            .setAutoCancel(true)
            .setTimeoutAfter(60_000L)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .addAction(0, "Trả lời", answer)
            .build()
        try {
            nm.notify(NOTIF_ID, n)
        } catch (e: Exception) {
        }
    }

    private val db by lazy { SyncHub.db(applicationContext) }

    private var recorder: CallRecorder? = null
    private var lastRecError = ""

    fun isRecording(): Boolean = recorder?.isRecording == true

    private val prefs by lazy { getSharedPreferences("callrec", Context.MODE_PRIVATE) }

    /** Máy đã thử ghi nhiều lần đều thất bại: coi là không hỗ trợ, ẩn nút ghi âm. */
    fun recordUnsupported(): Boolean {
        if (prefs.getInt("fail", 0) < 2) return false
        // Thử lại sau 12 giờ (vd. vừa cấp quyền, vừa đổi cài đặt máy) thay vì tắt vĩnh viễn
        if (System.currentTimeMillis() - prefs.getLong("failAt", 0L) > 12 * 3600_000L) {
            prefs.edit().putInt("fail", 0).apply()
            return false
        }
        return true
    }

    /** Tự ghi khi cuộc gọi kết nối, nếu máy hỗ trợ và đã có quyền Micro. */
    fun autoStartRecording() {
        if (isRecording() || recordUnsupported()) return
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(this, "Chưa cấp quyền Micro nên chưa ghi âm được cuộc gọi", Toast.LENGTH_LONG).show()
            return
        }
        if (startRecording()) {
            prefs.edit().putInt("fail", 0).apply()
            if (recorder?.bothSides == false) {
                Toast.makeText(
                    this,
                    "Đang ghi âm bằng micro: bật loa ngoài để thu được cả hai bên",
                    Toast.LENGTH_LONG
                ).show()
            }
        } else {
            val n = prefs.getInt("fail", 0) + 1
            prefs.edit().putInt("fail", n).putLong("failAt", System.currentTimeMillis()).apply()
            // Báo lý do 2 lần đầu để biết vì sao; sau đó coi là máy không hỗ trợ và im lặng
            Toast.makeText(
                this,
                "Máy không ghi âm được cuộc gọi (" + (recorder?.lastError ?: lastRecError) + ")",
                Toast.LENGTH_LONG
            ).show()
        }
        CallHolder.changed()
    }

    /** Bắt đầu ghi âm cuộc gọi hiện tại. Trả false nếu máy không ghi được. */
    fun startRecording(): Boolean {
        if (isRecording()) return true
        val num = CallHolder.current()?.details?.handle?.schemeSpecificPart ?: ""
        goForeground()
        val r = CallRecorder(applicationContext)
        if (!r.start(num)) {
            lastRecError = r.lastError
            leaveForeground()
            return false
        }
        recorder = r
        return true
    }

    /** Dừng ghi âm. Trả nơi lưu file hoặc null. */
    fun stopRecording(): String? {
        val r = recorder ?: return null
        recorder = null
        val where = r.stop()
        leaveForeground()
        return where
    }

    // Chạy dịch vụ ở nền trước (kèm thông báo) để hệ thống không chặn micro khi bạn thoát màn hình gọi
    private fun goForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel("recording", "Đang ghi âm cuộc gọi", NotificationManager.IMPORTANCE_LOW)
            ch.setSound(null, null)
            nm.createNotificationChannel(ch)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 1, uiIntent(false), flags)
        val n = NotificationCompat.Builder(this, "recording")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Đang ghi âm cuộc gọi")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(REC_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(REC_ID, n)
            }
        } catch (e: Exception) {
        }
    }

    private fun leaveForeground() {
        try {
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
        } catch (e: Exception) {
        }
    }

    /**
     * Thanh thông báo cuộc gọi đang diễn ra: còn hiện khi bạn thoát khỏi màn hình gọi.
     * Chạm vào để quay lại màn hình gọi; nút "Kết thúc" để tắt cuộc gọi.
     */
    private fun updateOngoing() {
        val c = CallHolder.current()
        // Thông báo "Cuộc gọi đến" chỉ tồn tại khi đang đổ chuông; hết đổ chuông / hết cuộc gọi thì gỡ
        if (c == null || c.state != Call.STATE_RINGING) cancelNotif()
        // Chưa có cuộc gọi, đang đổ chuông (đã có thông báo cuộc gọi đến) hoặc đã kết thúc: không hiện
        if (c == null || c.state == Call.STATE_RINGING ||
            c.state == Call.STATE_DISCONNECTED || c.state == Call.STATE_DISCONNECTING
        ) {
            cancelOngoing()
            return
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel("ongoing", "Cuộc gọi đang diễn ra", NotificationManager.IMPORTANCE_LOW)
            ch.setSound(null, null)
            nm.createNotificationChannel(ch)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(this, 1, uiIntent(false), flags)
        val hang = PendingIntent.getBroadcast(
            this, 3,
            Intent(this, CallActionReceiver::class.java).setAction(CallActionReceiver.ACTION_HANGUP),
            flags
        )
        val num = c.details?.handle?.schemeSpecificPart ?: ""
        val name = CallerName.resolve(applicationContext, db, num) ?: num.ifEmpty { "Số không rõ" }
        val text = when (c.state) {
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "Đang gọi…"
            Call.STATE_HOLDING -> "Đang giữ cuộc gọi"
            else -> "Đang trong cuộc gọi · chạm để quay lại"
        }
        val b = NotificationCompat.Builder(this, "ongoing")
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(name)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            // Tự gỡ nếu app bị hệ thống tắt giữa cuộc gọi (không còn ai làm mới): tối đa 90 giây là biến mất
            .setTimeoutAfter(ONGOING_TIMEOUT_MS)
            .setContentIntent(open)
            .addAction(0, "Kết thúc", hang)
        val t = c.details?.connectTimeMillis ?: 0L
        if (c.state == Call.STATE_ACTIVE && t > 0) {
            b.setUsesChronometer(true).setWhen(t).setShowWhen(true)
        } else {
            b.setShowWhen(false)
        }
        try {
            nm.notify(ONGOING_ID, b.build())
        } catch (e: Exception) {
        }
    }

    private fun cancelOngoing() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(ONGOING_ID)
    }

    private fun cancelNotif() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIF_ID)
    }

    companion object {
        /**
         * Gỡ thông báo cuộc gọi bị kẹt (vd. app bị hệ thống tắt giữa cuộc gọi nên không kịp tự gỡ).
         * Gọi khi mở app: nếu máy không còn trong cuộc gọi nào thì xoá.
         */
        fun clearStaleNotifications(ctx: Context) {
            try {
                if (CallHolder.hasLiveCall()) return
                val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                if (tm.isInCall) return
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.cancel(ONGOING_ID)
                nm.cancel(NOTIF_ID)
            } catch (e: Exception) {
            }
        }

        const val NOTIF_ID = 4711
        const val ONGOING_ID = 4712
        const val REC_ID = 4713
        const val ONGOING_TIMEOUT_MS = 90_000L
    }
}
