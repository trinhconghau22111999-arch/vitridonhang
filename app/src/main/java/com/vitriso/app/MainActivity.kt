package com.vitriso.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private val orange = Color.parseColor("#FF9800")
    private val blue = Color.parseColor("#1E88E5")
    private val red = Color.parseColor("#E53935")
    private val green = Color.parseColor("#43A047")
    private val purple = Color.parseColor("#8E24AA")

    private lateinit var db: Db
    private lateinit var map: MapView
    private lateinit var etPhone: EditText
    private lateinit var tvInfo: TextView
    private lateinit var rowPlace: LinearLayout
    private lateinit var btnToggle: Button
    private lateinit var btnA11y: Button

    private val io = Executors.newSingleThreadExecutor()
    private val markerPlaces = HashMap<Marker, Place>()

    private var curLoc: Location? = null
    private var selected: Place? = null
    private var centered = false

    // Kết quả thống kê tuyến đường (chỉ giữ trong bộ nhớ)
    private var routeOrder: List<Place>? = null
    private var routeLegs: List<Double>? = null
    private var routeLine: List<LL>? = null
    private var routeTotal = 0.0
    private var routeByRoad = false

    // Đường đi tới một địa điểm
    private var dirLine: List<LL>? = null
    private var dirInfo: String? = null

    private val pendingPerm = ArrayList<(Boolean) -> Unit>()

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
            val cbs = ArrayList(pendingPerm)
            pendingPerm.clear()
            val fine = res[Manifest.permission.ACCESS_FINE_LOCATION] == true
            val coarse = res[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (!fine && coarse) {
                toast(
                    "Máy chỉ cấp vị trí gần đúng. Vào Cài đặt > Ứng dụng > Vị Trí Số > Quyền > Vị trí, " +
                        "bật \"Dùng vị trí chính xác\"."
                )
            } else if (!fine) {
                toast("Cần cấp quyền vị trí để dùng app")
            }
            cbs.forEach { it(fine || coarse) }
        }

    // ------------------------------------------------------------------ vòng đời

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cfg = Configuration.getInstance()
        cfg.userAgentValue = packageName
        val base = File(cacheDir, "osmdroid")
        cfg.osmdroidBasePath = base
        cfg.osmdroidTileCache = File(base, "tiles")

        db = Db(this)
        buildUi()
        refreshMap()
        handleIntent(intent)

        getLocation { loc ->
            if (loc != null) {
                if (!centered && selected == null) {
                    map.controller.setZoom(15.0)
                    map.controller.setCenter(GeoPoint(loc.latitude, loc.longitude))
                }
                centered = true
                refreshMap()
                updateInfo()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        map.onResume()
        btnA11y.visibility = if (a11yEnabled()) View.GONE else View.VISIBLE
    }

    private fun a11yEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { it.startsWith("$packageName/") }
    }

    override fun onPause() {
        map.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun handleIntent(i: Intent?) {
        if (i == null) return
        if (i.action == Intent.ACTION_PROCESS_TEXT) {
            val t = i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            i.action = null
            if (t != null) handleText(t)
        } else if ((i.action == Intent.ACTION_DIAL || i.action == Intent.ACTION_VIEW) &&
            i.data?.scheme == "tel"
        ) {
            // Người dùng bấm nút gọi / bấm vào số điện thoại rồi chọn app này
            val num = i.data?.schemeSpecificPart
            i.action = null
            if (num != null) handleText(num)
        }
    }

    // ------------------------------------------------------------------ giao diện

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun btn(text: String, weight: Float, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.textSize = 12f
        b.isAllCaps = false
        b.setOnClickListener { onClick() }
        b.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight)
        return b
    }

    private fun buildUi() {
        val root = FrameLayout(this)

        map = MapView(this)
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        map.controller.setZoom(14.0)
        map.controller.setCenter(GeoPoint(10.0452, 105.7469))
        root.addView(
            map,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Thanh tìm số phía trên
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setBackgroundColor(Color.WHITE)
        top.setPadding(dp(10), dp(6), dp(10), dp(6))
        top.elevation = dp(4).toFloat()

        etPhone = EditText(this)
        etPhone.hint = "Nhập số điện thoại để tìm / lưu"
        etPhone.inputType = InputType.TYPE_CLASS_PHONE
        etPhone.setSingleLine(true)
        etPhone.imeOptions = EditorInfo.IME_ACTION_SEARCH
        etPhone.setOnEditorActionListener { _, _, _ ->
            handleText(etPhone.text.toString())
            true
        }
        top.addView(
            etPhone,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val bFind = Button(this)
        bFind.text = "Tìm"
        bFind.setOnClickListener { handleText(etPhone.text.toString()) }
        top.addView(bFind)
        root.addView(
            top,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )

        // Bảng thông tin phía dưới
        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.VERTICAL
        bottom.setBackgroundColor(Color.WHITE)
        bottom.setPadding(dp(10), dp(8), dp(10), dp(6))
        bottom.elevation = dp(8).toFloat()

        tvInfo = TextView(this)
        tvInfo.textSize = 14f
        tvInfo.setTextColor(Color.BLACK)
        val sv = ScrollView(this)
        sv.addView(tvInfo)
        bottom.addView(
            sv,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(120))
        )

        rowPlace = LinearLayout(this)
        rowPlace.orientation = LinearLayout.HORIZONTAL
        rowPlace.visibility = View.GONE
        btnToggle = btn("Thêm hôm nay", 1.2f) { toggleToday() }
        rowPlace.addView(btn("Chỉ đường", 1f) { directions() })
        rowPlace.addView(btn("Sửa tên", 1f) { editName() })
        rowPlace.addView(btn("Gọi", 0.7f) { callSelected() })
        rowPlace.addView(btnToggle)
        bottom.addView(rowPlace)

        btnA11y = btn("Bật biểu tượng nổi khi chọn số điện thoại", 1f) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        btnA11y.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        bottom.addView(btnA11y)

        val rowMain = LinearLayout(this)
        rowMain.orientation = LinearLayout.HORIZONTAL
        rowMain.addView(btn("Thống kê tuyến đường", 2f) { computeRoute() })
        rowMain.addView(btn("Hôm nay", 1f) { showToday() })
        rowMain.addView(btn("Tất cả", 1f) { showAll() })
        bottom.addView(rowMain)

        root.addView(
            bottom,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )

        setContentView(root)
        updateInfo()
    }

    // ------------------------------------------------------------------ vị trí

    private fun hasPerm() = ContextCompat.checkSelfPermission(
        this, Manifest.permission.ACCESS_FINE_LOCATION
    ) == PackageManager.PERMISSION_GRANTED

    private fun withPermission(cb: (Boolean) -> Unit) {
        if (hasPerm()) {
            cb(true)
            return
        }
        val first = pendingPerm.isEmpty()
        pendingPerm.add(cb)
        if (first) {
            permLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(): Location? {
        val lm = getSystemService(LOCATION_SERVICE) as LocationManager
        var best: Location? = null
        for (p in listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )) {
            val l = try {
                lm.getLastKnownLocation(p)
            } catch (e: Exception) {
                null
            }
            if (l != null && (best == null || l.time > best.time)) best = l
        }
        return best
    }

    /** Lấy nhanh vị trí hiện tại (tối đa 8 giây) cho khoảng cách / chỉ đường / tuyến đường. */
    private fun getLocation(cb: (Location?) -> Unit) {
        val c = curLoc
        if (c != null && c.hasAccuracy() && c.accuracy <= 25f &&
            SystemClock.elapsedRealtimeNanos() - c.elapsedRealtimeNanos < 15_000_000_000L
        ) {
            cb(c)
            return
        }
        withPermission { ok ->
            if (!ok) {
                cb(null)
                return@withPermission
            }
            GpsSession(this, 8000L, 15f, { }, { loc ->
                val r = loc ?: lastKnown()
                if (r != null) curLoc = r
                cb(r)
            }).start()
        }
    }

    /** Lấy vị trí CHÍNH XÁC để lưu: dò GPS tới 25 giây, hiện sai số trực tiếp, có thể bấm "Dùng ngay". */
    private fun getPreciseLocation(cb: (Location?) -> Unit) {
        withPermission { ok ->
            if (!ok) {
                cb(null)
                return@withPermission
            }
            val tv = TextView(this)
            tv.text = "Đang dò GPS…\nĐứng ngoài trời hoặc gần cửa sổ sẽ chính xác hơn."
            tv.textSize = 16f
            tv.setPadding(dp(24), dp(16), dp(24), dp(8))
            var session: GpsSession? = null
            val dialog = AlertDialog.Builder(this)
                .setTitle("Đang lấy vị trí chính xác")
                .setView(tv)
                .setCancelable(false)
                .setPositiveButton("Dùng ngay") { _, _ -> session?.finish() }
                .setNegativeButton("Hủy") { _, _ ->
                    session?.cancel()
                    cb(null)
                }
                .create()
            session = GpsSession(this, 25000L, 6f, { best ->
                tv.text = "Sai số hiện tại: ±${best.accuracy.toInt()} m\n" +
                    "Đang cải thiện, tự chốt khi ≤ 6 m hoặc sau tối đa 25 giây."
            }, { loc ->
                if (dialog.isShowing) dialog.dismiss()
                if (loc != null) curLoc = loc
                cb(loc)
            })
            dialog.show()
            session?.start()
        }
    }

    // ------------------------------------------------------------------ xử lý số điện thoại

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun normalize(raw: String): String? = Phone.normalize(raw)

    private fun handleText(raw: String) {
        val phone = normalize(raw)
        if (phone == null) {
            toast("Không tìm thấy số điện thoại hợp lệ")
            return
        }
        etPhone.setText(phone)
        val p = db.getPlace(phone)
        if (p != null) {
            if (db.markVisit(phone, today())) invalidateRoute()
            showPlace(p)
            getLocation { loc ->
                if (loc != null) {
                    updateInfo()
                    refreshMap()
                }
            }
        } else {
            getPreciseLocation { loc ->
                if (loc == null) {
                    toast("Chưa lấy được vị trí. Hãy bật GPS rồi thử lại.")
                } else {
                    askNameAndSave(phone, loc)
                }
            }
        }
    }

    private fun askNameAndSave(phone: String, loc: Location) {
        val et = EditText(this)
        et.hint = "Tên vị trí (vd: Tiệm tạp hóa Bà Sáu)"
        et.setSingleLine(true)
        val box = FrameLayout(this)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(et)
        AlertDialog.Builder(this)
            .setTitle("Lưu vị trí cho $phone (sai số ±${loc.accuracy.toInt()} m)")
            .setView(box)
            .setPositiveButton("Lưu") { _, _ ->
                val name = et.text.toString().trim().ifEmpty { phone }
                val p = Place(phone, name, loc.latitude, loc.longitude)
                if (db.insertPlace(p)) {
                    db.markVisit(phone, today())
                    invalidateRoute()
                    showPlace(p)
                } else {
                    toast("Số này đã được lưu trước đó")
                    db.getPlace(phone)?.let { showPlace(it) }
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    // ------------------------------------------------------------------ hiển thị địa điểm

    private fun fmtDist(m: Double): String =
        if (m < 1000) "${m.toInt()} m" else String.format(Locale.US, "%.1f km", m / 1000.0)

    private fun fmtTime(sec: Double): String {
        val min = (sec / 60).toInt()
        return if (min < 60) "$min phút" else "${min / 60} giờ ${min % 60} phút"
    }

    private fun showPlace(p: Place) {
        selected = p
        dirLine = null
        dirInfo = null
        rowPlace.visibility = View.VISIBLE
        btnToggle.text = if (db.isMarked(p.phone, today())) "Bỏ khỏi hôm nay" else "Thêm hôm nay"
        map.controller.setZoom(16.0)
        map.controller.animateTo(GeoPoint(p.lat, p.lng))
        updateInfo()
        refreshMap()
    }

    private fun updateInfo() {
        val sb = StringBuilder()
        val p = selected
        if (p != null) {
            sb.append("📍 ").append(p.name).append("\n☎ ").append(p.phone).append("\n")
            val l = curLoc
            if (l != null) {
                val d = Geo.haversine(l.latitude, l.longitude, p.lat, p.lng)
                sb.append("Cách bạn ").append(fmtDist(d)).append(" (đường chim bay)\n")
                if (l.hasAccuracy()) {
                    sb.append("Vị trí của bạn: sai số ±").append(l.accuracy.toInt()).append(" m\n")
                }
            } else {
                sb.append("Chưa có vị trí hiện tại của bạn\n")
            }
            dirInfo?.let { sb.append(it).append("\n") }
        } else {
            sb.append(
                "Bôi chọn một số điện thoại ở bất kỳ app nào rồi chọn \"Lưu vị trí\", " +
                    "hoặc nhập số ở ô phía trên.\n"
            )
        }
        val order = routeOrder
        val legs = routeLegs
        if (order != null && legs != null) {
            sb.append("\n🔴 Tuyến ngắn nhất hôm nay: ").append(fmtDist(routeTotal))
                .append(if (routeByRoad) " (theo đường)" else " (chim bay)").append("\n")
            order.forEachIndexed { i, pl ->
                sb.append("${i + 1}. ${pl.name} (${pl.phone}) +${fmtDist(legs[i])}\n")
            }
        }
        tvInfo.text = sb.toString()
    }

    private fun invalidateRoute() {
        routeOrder = null
        routeLegs = null
        routeLine = null
    }

    private fun dot(color: Int, label: String): Bitmap {
        val s = dp(34)
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE
        c.drawCircle(s / 2f, s / 2f, s / 2f, p)
        p.color = color
        c.drawCircle(s / 2f, s / 2f, s / 2f - dp(3), p)
        if (label.isNotEmpty()) {
            p.color = Color.WHITE
            p.textSize = dp(15).toFloat()
            p.textAlign = Paint.Align.CENTER
            p.isFakeBoldText = true
            val y = s / 2f - (p.descent() + p.ascent()) / 2f
            c.drawText(label, s / 2f, y, p)
        }
        return bmp
    }

    private fun addMarker(pos: GeoPoint, color: Int, label: String, place: Place?) {
        val m = Marker(map)
        m.position = pos
        m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        m.icon = BitmapDrawable(resources, dot(color, label))
        if (place != null) {
            markerPlaces[m] = place
            m.setOnMarkerClickListener { mk, _ ->
                val pl = markerPlaces[mk]
                if (pl != null) map.post { showPlace(pl) }
                true
            }
        } else {
            m.setOnMarkerClickListener { _, _ -> true }
        }
        map.overlays.add(m)
    }

    private fun refreshMap() {
        map.overlays.clear()
        markerPlaces.clear()

        routeLine?.let { pts ->
            val pl = Polyline()
            pl.setPoints(pts.map { GeoPoint(it.lat, it.lng) })
            pl.outlinePaint.color = red
            pl.outlinePaint.strokeWidth = dp(4).toFloat()
            map.overlays.add(pl)
        }
        dirLine?.let { pts ->
            val pl = Polyline()
            pl.setPoints(pts.map { GeoPoint(it.lat, it.lng) })
            pl.outlinePaint.color = purple
            pl.outlinePaint.strokeWidth = dp(4).toFloat()
            map.overlays.add(pl)
        }

        val order = routeOrder
        val todayList = db.todayPlaces(today())
        for (p in todayList) {
            val idx = order?.indexOfFirst { it.phone == p.phone } ?: -1
            if (idx >= 0) {
                addMarker(GeoPoint(p.lat, p.lng), blue, (idx + 1).toString(), p)
            } else {
                addMarker(GeoPoint(p.lat, p.lng), orange, "", p)
            }
        }
        selected?.let { s ->
            if (todayList.none { it.phone == s.phone }) {
                addMarker(GeoPoint(s.lat, s.lng), Color.GRAY, "", s)
            }
        }
        curLoc?.let { l ->
            addMarker(GeoPoint(l.latitude, l.longitude), green, "", null)
        }
        map.invalidate()
    }

    // ------------------------------------------------------------------ các nút

    private fun toggleToday() {
        val p = selected ?: return
        if (db.isMarked(p.phone, today())) {
            db.unmarkVisit(p.phone, today())
        } else {
            db.markVisit(p.phone, today())
        }
        invalidateRoute()
        showPlace(p)
    }

    private fun callSelected() {
        val p = selected ?: return
        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + p.phone)))
    }

    private fun editName() {
        val p = selected ?: return
        val et = EditText(this)
        et.setText(p.name)
        et.setSelection(et.text.length)
        et.setSingleLine(true)
        val box = FrameLayout(this)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(et)
        AlertDialog.Builder(this)
            .setTitle("Sửa tên vị trí")
            .setView(box)
            .setPositiveButton("Lưu") { _, _ ->
                val name = et.text.toString().trim().ifEmpty { p.phone }
                db.updateName(p.phone, name)
                val np = p.copy(name = name)
                selected = np
                routeOrder = routeOrder?.map { if (it.phone == p.phone) np else it }
                updateInfo()
                refreshMap()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showToday() {
        val l = db.todayPlaces(today())
        if (l.isEmpty()) {
            toast("Hôm nay chưa đánh dấu vị trí nào")
            return
        }
        pickPlace("Đã đánh dấu hôm nay (${l.size})", l)
    }

    private fun showAll() {
        val l = db.allPlaces()
        if (l.isEmpty()) {
            toast("Chưa lưu vị trí nào")
            return
        }
        pickPlace("Tất cả vị trí đã lưu (${l.size})", l)
    }

    private fun pickPlace(title: String, list: List<Place>) {
        val names = list.map { "${it.name} – ${it.phone}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(names) { _, which -> showPlace(list[which]) }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun directions() {
        val p = selected ?: return
        getLocation { loc ->
            if (loc == null) {
                toast("Không lấy được vị trí hiện tại")
                return@getLocation
            }
            dirInfo = "Đang tìm đường…"
            updateInfo()
            io.execute {
                val rr = Osrm.route(listOf(LL(loc.latitude, loc.longitude), LL(p.lat, p.lng)))
                runOnUiThread {
                    if (rr == null) {
                        dirLine = null
                        dirInfo = "Không tìm được đường (cần có mạng)."
                    } else {
                        dirLine = rr.points
                        dirInfo = "🧭 Đường đi: ${fmtDist(rr.meters)}, khoảng ${fmtTime(rr.seconds)}"
                    }
                    updateInfo()
                    refreshMap()
                }
            }
        }
    }

    // ------------------------------------------------------------------ thống kê tuyến đường

    private fun computeRoute() {
        val pts = db.todayPlaces(today())
        if (pts.isEmpty()) {
            toast("Hôm nay chưa đánh dấu vị trí nào")
            return
        }
        tvInfo.text = "Đang lấy vị trí hiện tại…"
        getLocation { loc ->
            if (loc == null) {
                toast("Không lấy được vị trí hiện tại")
                updateInfo()
                return@getLocation
            }
            tvInfo.text = "Đang tính tuyến ngắn nhất qua ${pts.size} điểm…"
            io.execute {
                val nodes = ArrayList<LL>()
                nodes.add(LL(loc.latitude, loc.longitude))
                pts.forEach { nodes.add(LL(it.lat, it.lng)) }

                val road = Osrm.table(nodes)
                val d: Array<DoubleArray> = road ?: Array(nodes.size) { i ->
                    DoubleArray(nodes.size) { j -> Geo.haversine(nodes[i], nodes[j]) }
                }

                val idx = Tsp.solve(d)
                val ordered = idx.map { pts[it] }
                val legs = ArrayList<Double>()
                var prev = 0
                var total = 0.0
                for (k in idx) {
                    legs.add(d[prev][k + 1])
                    total += d[prev][k + 1]
                    prev = k + 1
                }

                val wp = ArrayList<LL>()
                wp.add(nodes[0])
                ordered.forEach { wp.add(LL(it.lat, it.lng)) }
                val rr = Osrm.route(wp)

                runOnUiThread {
                    routeOrder = ordered
                    routeLegs = legs
                    routeLine = rr?.points ?: wp
                    routeTotal = rr?.meters ?: total
                    routeByRoad = (road != null && rr != null)
                    dirLine = null
                    dirInfo = null
                    updateInfo()
                    refreshMap()
                    try {
                        val gp = wp.map { GeoPoint(it.lat, it.lng) }
                        if (gp.size > 1) {
                            map.zoomToBoundingBox(BoundingBox.fromGeoPoints(gp), true, dp(70))
                        }
                    } catch (e: Exception) {
                        // bỏ qua nếu các điểm trùng nhau
                    }
                }
            }
        }
    }
}
