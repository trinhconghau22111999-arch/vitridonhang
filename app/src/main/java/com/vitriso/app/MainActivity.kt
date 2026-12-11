package com.vitriso.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import android.telecom.TelecomManager
import android.os.SystemClock
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.location.LocationManagerCompat
import kotlin.math.max
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.gestures.RotationGestureOverlay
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
    private lateinit var rotationOverlay: RotationGestureOverlay
    private lateinit var etPhone: EditText
    private lateinit var tvInfo: TextView
    private lateinit var rowPlace: LinearLayout
    private lateinit var btnDefault: Button
    private lateinit var btnZoom: Button
    private lateinit var ivPhoto: ImageView
    private lateinit var unsavedPage: LinearLayout
    private lateinit var tvUnsavedNum: TextView
    private var unsavedPhone: String? = null
    private var savePhotoView: ImageView? = null
    private var savePhotoFile: File? = null
    private lateinit var topPanel: View
    private lateinit var bottomPanel: View

    private val io = Executors.newSingleThreadExecutor()
    private val markerPlaces = HashMap<Marker, Place>()

    private var curLoc: Location? = null
    private var selected: Place? = null
    private var centered = false

    // Kết quả chuyến đi (chỉ giữ trong bộ nhớ)
    private var routeOrder: List<Place>? = null
    private var routeLegs: List<Double>? = null
    private var routeLine: List<LL>? = null
    private var routeTotal = 0.0
    private var routeByRoad = false

    // Đường đi tới một địa điểm
    private var dirLine: List<LL>? = null
    private var dirInfo: String? = null

    private val pendingPerm = ArrayList<(Boolean) -> Unit>()

    private val takePhotoLauncher =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            val f = savePhotoFile
            if (ok && f != null && f.exists()) {
                savePhotoView?.let {
                    it.setImageBitmap(loadPhoto(f, 600))
                    it.visibility = View.VISIBLE
                }
            } else {
                f?.delete()
            }
        }

    private var pendingCall: String? = null
    private val callPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            val num = pendingCall
            pendingCall = null
            if (num != null) {
                if (ok) placeCall(num) else dialOtherApp(num)
            }
        }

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
        btnDefault.visibility = if (isDefaultForTel()) View.GONE else View.VISIBLE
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
        rotationOverlay = RotationGestureOverlay(map)
        rotationOverlay.isEnabled = true
        map.overlays.add(rotationOverlay)
        map.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        map.maxZoomLevel = 20.0
        map.controller.setZoom(baseZoom)
        map.controller.setCenter(GeoPoint(10.0452, 105.7469))
        root.addView(
            map,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // Thanh tìm số phía trên
        val top = LinearLayout(this)
        topPanel = top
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
        bottomPanel = bottom
        bottom.orientation = LinearLayout.VERTICAL
        bottom.setBackgroundColor(Color.WHITE)
        bottom.setPadding(dp(10), dp(8), dp(10), dp(6))
        bottom.elevation = dp(8).toFloat()

        ivPhoto = ImageView(this)
        ivPhoto.scaleType = ImageView.ScaleType.CENTER_CROP
        ivPhoto.visibility = View.GONE
        ivPhoto.setOnClickListener { showBigPhoto() }
        val lpPhoto = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(100))
        lpPhoto.bottomMargin = dp(6)
        bottom.addView(ivPhoto, lpPhoto)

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
        rowPlace.addView(btn("Chỉ đường", 1f) { directions() })
        rowPlace.addView(btn("Sửa tên", 1f) { editName() })
        rowPlace.addView(btn("Gọi", 0.7f) { callSelected() })
        bottom.addView(rowPlace)

        btnDefault = btn("Đặt làm app gọi mặc định", 1f) { setAsDefault() }
        btnDefault.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        bottom.addView(btnDefault)

        val rowMain = LinearLayout(this)
        rowMain.orientation = LinearLayout.HORIZONTAL
        rowMain.addView(btn("Tạo chuyến đi", 2f) { computeRoute() })
        rowMain.addView(btn("Tất cả", 1f) { showAll() })
        rowMain.addView(btn("Bàn phím", 1f) { startActivity(Intent(this, DialerActivity::class.java)) })
        bottom.addView(rowMain)

        root.addView(
            bottom,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )

        // Ô hiện độ phóng (vd 2,5x). Bấm vào để nhập hoặc chọn mức phóng cố định.
        btnZoom = Button(this)
        btnZoom.textSize = 18f
        btnZoom.isAllCaps = false
        btnZoom.setPadding(0, 0, 0, 0)
        btnZoom.minWidth = 0
        btnZoom.minHeight = 0
        btnZoom.elevation = dp(6).toFloat()
        btnZoom.setOnClickListener { askZoom() }
        root.addView(
            btnZoom,
            FrameLayout.LayoutParams(dp(76), dp(52), Gravity.TOP or Gravity.END).also {
                it.topMargin = dp(90)
                it.rightMargin = dp(10)
            }
        )
        map.addMapListener(object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean = false
            override fun onZoom(event: ZoomEvent?): Boolean {
                updateZoomLabel()
                return false
            }
        })
        updateZoomLabel()

        // Trang cho số chưa lưu vị trí
        unsavedPage = LinearLayout(this)
        unsavedPage.orientation = LinearLayout.VERTICAL
        unsavedPage.gravity = Gravity.CENTER_HORIZONTAL
        unsavedPage.setBackgroundColor(Color.WHITE)
        unsavedPage.setPadding(dp(24), dp(80), dp(24), dp(24))
        unsavedPage.visibility = View.GONE
        unsavedPage.isClickable = true
        val tvT = TextView(this)
        tvT.text = "Số này chưa lưu vị trí"
        tvT.textSize = 18f
        tvT.setTextColor(Color.GRAY)
        tvT.gravity = Gravity.CENTER
        unsavedPage.addView(tvT)
        tvUnsavedNum = TextView(this)
        tvUnsavedNum.textSize = 34f
        tvUnsavedNum.setTextColor(Color.BLACK)
        tvUnsavedNum.gravity = Gravity.CENTER
        tvUnsavedNum.setPadding(0, dp(12), 0, dp(40))
        unsavedPage.addView(tvUnsavedNum)
        fun bigBtn(label: String, color: Int, onClick: () -> Unit): Button {
            val b = Button(this)
            b.text = label
            b.textSize = 20f
            b.isAllCaps = false
            b.setTextColor(Color.WHITE)
            b.setBackgroundColor(color)
            b.setOnClickListener { onClick() }
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64))
            lp.bottomMargin = dp(14)
            b.layoutParams = lp
            return b
        }
        unsavedPage.addView(bigBtn("Lưu vị trí", Color.parseColor("#1565C0")) {
            val n = unsavedPhone
            hideUnsavedPage()
            if (n != null) startSaveFlow(n)
        })
        unsavedPage.addView(bigBtn("Gọi", Color.parseColor("#2E7D32")) {
            val n = unsavedPhone
            hideUnsavedPage()
            if (n != null) callNumber(n)
        })
        val bClose = Button(this)
        bClose.text = "Đóng"
        bClose.isAllCaps = false
        bClose.setOnClickListener { hideUnsavedPage() }
        unsavedPage.addView(bClose)
        root.addView(
            unsavedPage,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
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
            tv.text = "Đang dò GPS để lấy vị trí chính xác…\nĐứng ngoài trời hoặc gần cửa sổ sẽ chính xác hơn."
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
            session = GpsSession(this, 25000L, 6f, { }, { loc ->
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
            showUnsavedPage(phone)
        }
    }

    private fun showUnsavedPage(phone: String) {
        unsavedPhone = phone
        tvUnsavedNum.text = phone
        unsavedPage.visibility = View.VISIBLE
    }

    private fun hideUnsavedPage() {
        unsavedPage.visibility = View.GONE
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (unsavedPage.visibility == View.VISIBLE) {
            hideUnsavedPage()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun startSaveFlow(phone: String) {
        getPreciseLocation { loc ->
            if (loc == null) {
                toast("Chưa lấy được vị trí. Hãy bật GPS rồi thử lại.")
            } else {
                askNameAndSave(phone, loc)
            }
        }
    }

    // ------------------------------------------------------------------ ảnh

    private fun photoFile(phone: String): File {
        val dir = File(filesDir, "photos")
        dir.mkdirs()
        return File(dir, "$phone.jpg")
    }

    /** Đọc ảnh đã thu nhỏ và xoay đúng chiều. */
    private fun loadPhoto(f: File, maxPx: Int): Bitmap? {
        return try {
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            BitmapFactory.decodeFile(f.path, o)
            var sample = 1
            while (o.outWidth / sample > maxPx * 2 || o.outHeight / sample > maxPx * 2) sample *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = sample
            val bmp = BitmapFactory.decodeFile(f.path, o2) ?: return null
            val rot = when (
                ExifInterface(f.path).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            ) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (rot == 0f) bmp else {
                val m = Matrix()
                m.postRotate(rot)
                Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun updatePlacePhoto(p: Place) {
        val f = p.photo?.let { File(File(filesDir, "photos"), it) }
        if (f != null && f.exists()) {
            val bmp = loadPhoto(f, 500)
            if (bmp != null) {
                ivPhoto.setImageBitmap(bmp)
                ivPhoto.visibility = View.VISIBLE
                return
            }
        }
        ivPhoto.setImageDrawable(null)
        ivPhoto.visibility = View.GONE
    }

    private fun showBigPhoto() {
        val p = selected ?: return
        val f = p.photo?.let { File(File(filesDir, "photos"), it) } ?: return
        val bmp = loadPhoto(f, 1400) ?: return
        val iv = ImageView(this)
        iv.setImageBitmap(bmp)
        iv.adjustViewBounds = true
        AlertDialog.Builder(this)
            .setTitle(p.name)
            .setView(iv)
            .setPositiveButton("Đóng", null)
            .show()
    }

    private fun askNameAndSave(phone: String, loc: Location) {
        val et = EditText(this)
        et.hint = "Tên vị trí (vd: Tiệm tạp hóa Bà Sáu)"
        et.setSingleLine(true)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(et)

        val file = photoFile(phone)
        file.delete()
        savePhotoFile = file
        val iv = ImageView(this)
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.visibility = View.GONE
        savePhotoView = iv
        val bPhoto = Button(this)
        bPhoto.text = "📷 Chụp ảnh"
        bPhoto.isAllCaps = false
        bPhoto.setOnClickListener {
            try {
                val uri = FileProvider.getUriForFile(this, "com.vitriso.app.files", file)
                takePhotoLauncher.launch(uri)
            } catch (e: Exception) {
                toast("Không mở được camera")
            }
        }
        box.addView(bPhoto)
        box.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(180)))

        AlertDialog.Builder(this)
            .setTitle("Lưu vị trí cho $phone")
            .setView(box)
            .setPositiveButton("Lưu") { _, _ ->
                val name = et.text.toString().trim().ifEmpty { phone }
                val photo = if (file.exists()) file.name else null
                val p = Place(phone, name, loc.latitude, loc.longitude, photo)
                if (db.insertPlace(p)) {
                    db.markVisit(phone, today())
                    invalidateRoute()
                    showPlace(p)
                } else {
                    toast("Số này đã được lưu trước đó")
                    db.getPlace(phone)?.let { showPlace(it) }
                }
            }
            .setNegativeButton("Hủy") { _, _ -> file.delete() }
            .show()
    }

    // ------------------------------------------------------------------ hiển thị địa điểm

    private fun fmtDist(m: Double): String =
        if (m < 1000) "${m.toInt()} m" else String.format(Locale.US, "%.1f km", m / 1000.0)

    private fun fmtTime(sec: Double): String {
        val min = (sec / 60).toInt()
        return if (min < 60) "$min phút" else "${min / 60} giờ ${min % 60} phút"
    }

    private fun showPlace(p: Place, zoom: Double = zoomLevelFor(PIN_ZOOM_X)) {
        selected = p
        map.mapOrientation = 0f
        updatePlacePhoto(p)
        dirLine = null
        dirInfo = null
        rowPlace.visibility = View.VISIBLE
        map.controller.setZoom(zoom)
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
                if (pl != null) map.post { showPlace(pl, map.zoomLevelDouble.coerceAtLeast(16.0)) }
                true
            }
        } else {
            m.setOnMarkerClickListener { _, _ -> true }
        }
        map.overlays.add(m)
    }

    private fun refreshMap() {
        map.overlays.clear()
        map.overlays.add(rotationOverlay)
        markerPlaces.clear()

        routeLine?.let { pts ->
            val pl = Polyline()
            pl.setPoints(pts.map { GeoPoint(it.lat, it.lng) })
            pl.outlinePaint.color = red
            pl.outlinePaint.strokeWidth = dp(5).toFloat()
            map.overlays.add(pl)
            map.overlays.add(ArrowLineOverlay(pts.map { GeoPoint(it.lat, it.lng) }, resources.displayMetrics.density))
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
            addMarker(GeoPoint(l.latitude, l.longitude), green, if (routeOrder != null) "0" else "", null)
        }
        map.invalidate()
    }

    // ------------------------------------------------------------------ các nút

    private fun callSelected() {
        val p = selected ?: return
        callNumber(p.phone)
    }

    private fun callNumber(num: String) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            placeCall(num)
        } else {
            pendingCall = num
            callPermLauncher.launch(Manifest.permission.CALL_PHONE)
        }
    }

    /** Gọi thẳng qua hệ thống (không đi vòng lại chính app này dù đã đặt mặc định). */
    @SuppressLint("MissingPermission")
    private fun placeCall(num: String) {
        try {
            startActivity(Intent(Intent.ACTION_CALL, Uri.parse("tel:$num")))
        } catch (e: Exception) {
            dialOtherApp(num)
        }
    }

    /** Mở app gọi khác (loại chính app này ra) để tránh lặp vòng. */
    private fun dialOtherApp(num: String) {
        val dial = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$num"))
        val chooser = Intent.createChooser(dial, "Gọi bằng")
        chooser.putExtra(
            Intent.EXTRA_EXCLUDE_COMPONENTS,
            arrayOf(
                ComponentName(this, "com.vitriso.app.MainActivity"),
                ComponentName(this, "com.vitriso.app.GoiSoAlias"),
                ComponentName(this, "com.vitriso.app.LuuViTriAlias")
            )
        )
        try {
            startActivity(chooser)
        } catch (e: Exception) {
            toast("Không mở được app gọi")
        }
    }

    // ------------------------------------------------------------------ app gọi mặc định

    /** True khi app này đang là app gọi (điện thoại) mặc định của máy. */
    private fun isDefaultForTel(): Boolean {
        return try {
            val tm = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            tm.defaultDialerPackage == packageName
        } catch (e: Exception) {
            false
        }
    }

    private val roleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            btnDefault.visibility = if (isDefaultForTel()) View.GONE else View.VISIBLE
            toast(if (isDefaultForTel()) "Đã đặt làm app gọi mặc định" else "Chưa đặt làm mặc định")
        }

    private val notifLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { requestDialerRole() }

    private fun setAsDefault() {
        AlertDialog.Builder(this)
            .setTitle("Đặt làm app gọi mặc định")
            .setMessage(
                "Vị Trí Số sẽ nhận và hiển thị mọi cuộc gọi đến và đi (nghe, từ chối, kết thúc, " +
                    "tắt tiếng, loa ngoài). Bạn đổi lại app gọi khác bất cứ lúc nào trong " +
                    "Cài đặt > Ứng dụng > Ứng dụng mặc định > Ứng dụng điện thoại."
            )
            .setPositiveButton("Tiếp tục") { _, _ ->
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    requestDialerRole()
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun requestDialerRole() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val rm = getSystemService(Context.ROLE_SERVICE) as RoleManager
                if (!rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
                    toast("Máy này không hỗ trợ đặt app gọi mặc định")
                } else if (rm.isRoleHeld(RoleManager.ROLE_DIALER)) {
                    toast("Đã là app gọi mặc định")
                } else {
                    roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER))
                }
            } else {
                val i = Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER)
                i.putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, packageName)
                roleLauncher.launch(i)
            }
        } catch (e: Exception) {
            toast("Không mở được hộp đặt app mặc định")
        }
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
            refreshMap()
            map.post { fitCurrentAndTarget(loc, p) }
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

    // ------------------------------------------------------------------ tạo chuyến đi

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
                    val all = ArrayList<GeoPoint>()
                    routeLine?.forEach { all.add(GeoPoint(it.lat, it.lng)) }
                    wp.forEach { all.add(GeoPoint(it.lat, it.lng)) }
                    map.post { fitRoute(all) }
                }
            }
        }
    }

    /**
     * Phóng bản đồ vừa đủ để thấy cả tuyến đường trong vùng nhìn thấy
     * (trừ thanh tìm số phía trên và bảng nút phía dưới), chừa lề cho dễ nhìn.
     */
    private fun fitRoute(points: List<GeoPoint>) {
        if (points.size < 2) return
        try {
            map.mapOrientation = 0f
            val w = map.width
            val h = map.height
            val topH = topPanel.height
            val botH = bottomPanel.height
            val pad = dp(28)
            val visH = h - topH - botH - 2 * pad
            val visW = w - 2 * pad
            if (visH < dp(80) || visW < dp(80)) {
                map.zoomToBoundingBox(BoundingBox.fromGeoPoints(points), true, dp(40))
                return
            }
            val box = BoundingBox.fromGeoPoints(points)
            val spanLat = max(box.latNorth - box.latSouth, 1e-6)
            val spanLng = max(box.lonEast - box.lonWest, 1e-6)
            val cosLat = max(Math.cos(Math.toRadians(box.centerLatitude)), 0.2)
            // độ vĩ trên mỗi điểm ảnh, lấy cạnh nào chặt hơn (cao hay rộng)
            val perPx = max(spanLat / visH, spanLng * cosLat / visW)
            val perPxLng = perPx / cosLat
            val north = (box.latNorth + perPx * (topH + pad)).coerceAtMost(85.0)
            val south = (box.latSouth - perPx * (botH + pad)).coerceAtLeast(-85.0)
            val east = box.lonEast + perPxLng * pad
            val west = box.lonWest - perPxLng * pad
            map.zoomToBoundingBox(BoundingBox(north, east, south, west), true, 0)
        } catch (e: Exception) {
            // bỏ qua nếu các điểm trùng nhau
        }
    }

    // ------------------------------------------------------------------ độ phóng (x)

    /** Mức phóng mặc định khi mở một số đã ghim (50x). */
    private val PIN_ZOOM_X = 50.0

    /** 50x = mức zoom 19 (chi tiết nhất của bản đồ); mỗi lần nhân đôi là một mức zoom. */
    private val baseZoom = 19.0 - Math.log(50.0) / Math.log(2.0)

    private fun zoomLevelFor(x: Double): Double = baseZoom + Math.log(x) / Math.log(2.0)

    private fun zoomFactor(): Double = Math.pow(2.0, map.zoomLevelDouble - baseZoom)

    private fun fmtX(x: Double): String {
        val t = if (x >= 10) String.format(Locale.US, "%.0f", x) else String.format(Locale.US, "%.1f", x)
        return t.removeSuffix(".0").replace('.', ',') + "x"
    }

    private fun updateZoomLabel() {
        btnZoom.text = fmtX(zoomFactor())
    }

    private fun setZoomFactor(x: Double) {
        val minX = Math.pow(2.0, 3.0 - baseZoom)
        val maxX = Math.pow(2.0, map.maxZoomLevel - baseZoom)
        val f = x.coerceIn(minX, maxX)
        map.controller.setZoom(baseZoom + Math.log(f) / Math.log(2.0))
        updateZoomLabel()
    }

    private fun askZoom() {
        val et = EditText(this)
        et.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        et.hint = "Nhập độ phóng, ví dụ 2,5"
        et.setSingleLine(true)
        et.setText(fmtX(zoomFactor()).removeSuffix("x"))
        et.selectAll()
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(et)
        val dlg = AlertDialog.Builder(this)
            .setTitle("Độ phóng bản đồ")
            .setView(box)
            .setPositiveButton("Đặt") { _, _ ->
                val v = et.text.toString().trim().replace(',', '.').toDoubleOrNull()
                if (v == null || v <= 0) toast("Nhập một số lớn hơn 0") else setZoomFactor(v)
            }
            .setNegativeButton("Hủy", null)
            .create()
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        for (x in listOf(1.0, 2.0, 5.0, 10.0, 25.0, 50.0)) {
            val b = Button(this)
            b.text = fmtX(x)
            b.textSize = 12f
            b.isAllCaps = false
            b.setPadding(0, 0, 0, 0)
            b.minWidth = 0
            b.setOnClickListener {
                setZoomFactor(x)
                dlg.dismiss()
            }
            row.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        box.addView(row)
        dlg.show()
    }

    /**
     * Xoay bản đồ để vị trí hiện tại nằm ngay phía dưới (Nam), vị trí cần tới nằm phía trên (Bắc),
     * rồi phóng to hết cỡ mà vẫn thấy cả hai điểm trong vùng nhìn thấy (trừ thanh trên và bảng nút dưới).
     */
    private fun fitCurrentAndTarget(cur: Location, p: Place) {
        try {
            val lat1 = Math.toRadians(cur.latitude)
            val lat2 = Math.toRadians(p.lat)
            val dLng = Math.toRadians(p.lng - cur.longitude)
            val d = Geo.haversine(cur.latitude, cur.longitude, p.lat, p.lng)
            if (d < 3.0) {
                map.mapOrientation = 0f
                map.controller.setZoom(map.maxZoomLevel)
                map.controller.setCenter(GeoPoint(p.lat, p.lng))
                return
            }
            // hướng từ vị trí hiện tại tới đích (độ, tính từ Bắc theo chiều kim đồng hồ)
            val y = Math.sin(dLng) * Math.cos(lat2)
            val x = Math.cos(lat1) * Math.sin(lat2) - Math.sin(lat1) * Math.cos(lat2) * Math.cos(dLng)
            val bearing = Math.toDegrees(Math.atan2(y, x))
            // xoay bản đồ để hướng đó trỏ lên trên màn hình
            map.mapOrientation = (-bearing).toFloat()

            val topH = topPanel.height
            val botH = bottomPanel.height
            val pad = dp(48)
            val visH = (map.height - topH - botH - 2 * pad).coerceAtLeast(dp(60))
            val midLat = (cur.latitude + p.lat) / 2
            val cosLat = Math.cos(Math.toRadians(midLat)).coerceAtLeast(0.05)
            val earth = 2 * Math.PI * 6378137.0
            // hai điểm thẳng hàng theo chiều dọc: d mét phải đúng bằng visH điểm ảnh
            val zoom = (Math.log(d * 256.0 / (earth * cosLat * visH)) / Math.log(2.0))
                .coerceIn(3.0, map.maxZoomLevel)
            val res = earth * cosLat / (256.0 * Math.pow(2.0, zoom)) // mét / điểm ảnh

            // đặt tâm bản đồ sao cho trung điểm nằm giữa vùng nhìn thấy
            val shiftPx = (botH - topH) / 2.0
            val away = Math.toRadians(bearing + 180.0) // lùi về phía vị trí hiện tại
            val shiftM = shiftPx * res
            val cLat = midLat + Math.toDegrees(shiftM * Math.cos(away) / 6371000.0)
            val cLng = (cur.longitude + p.lng) / 2 +
                Math.toDegrees(shiftM * Math.sin(away) / (6371000.0 * cosLat))
            map.controller.setZoom(zoom)
            map.controller.setCenter(GeoPoint(cLat, cLng))
        } catch (e: Exception) {
            // bỏ qua
        }
    }
}
