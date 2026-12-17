package com.vitriso.app

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

/**
 * Lấy vị trí chính xác: nghe liên tục GPS (và Google Fused nếu có) trong tối đa [maxMs],
 * bỏ các điểm cũ, chọn điểm có sai số nhỏ nhất rồi lấy trung bình có trọng số các điểm tốt.
 * Dừng sớm khi sai số <= [goodAcc] mét.
 */
class GpsSession(
    private val ctx: Context,
    private val maxMs: Long,
    private val goodAcc: Float,
    private val onProgress: (Location) -> Unit,
    private val onDone: (Location?) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val fixes = ArrayList<Location>()
    private var finished = false
    private var startMs = 0L
    private var fused: FusedLocationProviderClient? = null
    private var fusedCb: LocationCallback? = null
    private var lm: LocationManager? = null
    private var lmListener: LocationListener? = null
    private val timeout = Runnable { finish() }

    @SuppressLint("MissingPermission")
    fun start() {
        startMs = SystemClock.elapsedRealtime()
        handler.postDelayed(timeout, maxMs)
        try {
            if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(ctx) == ConnectionResult.SUCCESS) {
                val c = LocationServices.getFusedLocationProviderClient(ctx)
                val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
                    .setMinUpdateIntervalMillis(500L)
                    .setWaitForAccurateLocation(false)
                    .build()
                val cb = object : LocationCallback() {
                    override fun onLocationResult(r: LocationResult) {
                        for (l in r.locations) add(l)
                    }
                }
                c.requestLocationUpdates(req, cb, Looper.getMainLooper())
                fused = c
                fusedCb = cb
            }
        } catch (e: Exception) {
            // không có Google Play Services: dùng GPS thuần bên dưới
        }
        try {
            val m = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            if (m.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                val l = object : LocationListener {
                    override fun onLocationChanged(loc: Location) {
                        add(loc)
                    }

                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                    override fun onProviderEnabled(provider: String) {}
                    override fun onProviderDisabled(provider: String) {}
                }
                m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, l, Looper.getMainLooper())
                lm = m
                lmListener = l
            }
        } catch (e: Exception) {
            // bỏ qua
        }
    }

    /** Đưa vào một điểm GPS đã có sẵn (còn mới) để khỏi phải chờ từ đầu. */
    fun seed(l: Location) = add(l)

    private fun add(l: Location) {
        if (finished || !l.hasAccuracy()) return
        val ageMs = (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000L
        if (ageMs > 15000L) return
        fixes.add(l)
        val best = fixes.minByOrNull { it.accuracy } ?: return
        onProgress(best)
        if (best.accuracy <= goodAcc && fixes.size >= 3 &&
            SystemClock.elapsedRealtime() - startMs >= 3000L
        ) {
            finish()
        }
    }

    /** Kết thúc ngay và trả về kết quả tốt nhất hiện có (null nếu chưa có điểm nào). */
    fun finish() {
        if (finished) return
        finished = true
        stop()
        var result: Location? = null
        val best = fixes.minByOrNull { it.accuracy }
        if (best != null) {
            val limit = maxOf(best.accuracy * 1.5f, best.accuracy + 3f)
            var sw = 0.0
            var sla = 0.0
            var sln = 0.0
            for (f in fixes) {
                if (f.accuracy <= limit) {
                    val w = 1.0 / (f.accuracy.toDouble() * f.accuracy + 1.0)
                    sw += w
                    sla += w * f.latitude
                    sln += w * f.longitude
                }
            }
            val r = Location(best)
            r.latitude = sla / sw
            r.longitude = sln / sw
            r.accuracy = best.accuracy
            r.time = System.currentTimeMillis()
            r.elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            result = r
        }
        onDone(result)
    }

    fun cancel() {
        if (finished) return
        finished = true
        stop()
    }

    private fun stop() {
        handler.removeCallbacks(timeout)
        try {
            fusedCb?.let { fused?.removeLocationUpdates(it) }
        } catch (e: Exception) {
        }
        try {
            lmListener?.let { lm?.removeUpdates(it) }
        } catch (e: Exception) {
        }
    }
}

/** Theo dõi vị trí liên tục (khi app đang mở) để biết mình đang ở gần điểm nào. */
class LocationWatch(private val ctx: Context, private val onFix: (Location) -> Unit) {
    private val client by lazy { LocationServices.getFusedLocationProviderClient(ctx) }
    private var cb: LocationCallback? = null

    @SuppressLint("MissingPermission")
    fun start() {
        if (cb != null) return
        val c = object : LocationCallback() {
            override fun onLocationResult(r: LocationResult) {
                val loc = r.lastLocation ?: return
                onFix(loc)
            }
        }
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000L)
            .setMinUpdateIntervalMillis(2000L)
            .build()
        try {
            client.requestLocationUpdates(req, c, Looper.getMainLooper())
            cb = c
        } catch (e: Exception) {
            // không có Google Play Services: không theo dõi liên tục
        }
    }

    fun stop() {
        cb?.let { client.removeLocationUpdates(it) }
        cb = null
    }
}
