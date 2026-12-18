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
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.graphics.Matrix
import android.media.ExifInterface
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.provider.Settings
import android.os.Build
import android.os.Bundle
import android.telecom.PhoneAccountHandle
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
import android.widget.HorizontalScrollView
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import androidx.core.content.FileProvider
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.location.LocationManagerCompat
import kotlin.math.max
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex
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

/** ScrollView cao vừa nội dung, tối đa maxH; nội dung dài hơn thì vuốt để xem. */
class MaxHeightScrollView(ctx: android.content.Context, private val maxH: Int) : ScrollView(ctx) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST))
    }
}

class MainActivity : AppCompatActivity() {

    private val orange = Color.parseColor("#FF9800")
    private val blue = Color.parseColor("#1E88E5")
    private val red = Color.parseColor("#E53935")
    private val green = Color.parseColor("#43A047")
    private val yellow = Color.parseColor("#FDD835")
    private val purple = Color.parseColor("#8E24AA")

    private lateinit var db: Db
    private lateinit var map: MapView
    private lateinit var rotationOverlay: RotationGestureOverlay
    private lateinit var btnDefault: Button
    private lateinit var btnSaveMap: Button
    private val uiHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val dlTicker = object : Runnable {
        override fun run() {
            updateSaveMapButton()
            if (TileDownloader.running) uiHandler.postDelayed(this, 1000)
        }
    }
    private lateinit var btnDeliverNext: Button
    private lateinit var btnCall: Button
    private var callDefaultBg: android.graphics.drawable.Drawable? = null
    private var callDefaultColor: android.content.res.ColorStateList? = null
    private lateinit var tvTitle: TextView
    private lateinit var nameRowView: LinearLayout
    private lateinit var btnEdit: Button
    private lateinit var btnDelPlace: Button
    private lateinit var phoneRow: LinearLayout
    private lateinit var tvPhone: TextView
    private lateinit var btnDirections: Button
    private lateinit var btnUpdate: Button
    private lateinit var btnTrackScan: Button
    private lateinit var btnTrackList: Button
    // Trạng thái một lượt quét mã: lần 1 -> chụp ảnh cục hàng -> lần 2 để xác nhận
    private var trackPhone: String? = null
    private var trackCode: String? = null
    private var trackPhoto: File? = null
    private var trackName: String? = null
    private lateinit var etPhone: EditText
    private lateinit var tvInfo: TextView
    private lateinit var rowPlace: LinearLayout
    private lateinit var rowOrder: LinearLayout
    private lateinit var infoRow: LinearLayout
    private lateinit var btnZoom: Button
    private lateinit var btnFullMap: Button
    /** Bản đồ đang full màn hình (ẩn thanh tìm số và bảng thông tin). */
    private var fullMap = false
    private lateinit var topPanel: View
    private lateinit var ivPhoto: ImageView
    private lateinit var tvNoPhoto: TextView
    private lateinit var photoBox: FrameLayout
    private lateinit var photoPage: LinearLayout
    private lateinit var tvPhotoTitle: TextView
    private lateinit var ivCapture: ImageView
    private lateinit var btnSavePhoto: Button
    private lateinit var photoViewer: FrameLayout
    private lateinit var ivFull: ImageView
    private lateinit var tvPhotoCount: TextView
    private lateinit var tvViewCount: TextView
    private lateinit var btnPrevPhoto: Button
    private lateinit var btnNextPhoto: Button
    private lateinit var btnAddPhoto: Button
    private var viewerFiles: List<File> = emptyList()
    private var viewerIndex = 0
    /** Số của vị trí đang xem ảnh (để xoá đúng ảnh của vị trí đó). */
    private var viewerPhone: String? = null
    private val MAX_PHOTOS = 3

    // (Đã bỏ tính năng tự mở vị trí đã lưu khi đứng gần nó)
    private var lastDrawn: Location? = null
    /** Điểm GPS mới nhất từ bộ theo dõi (kể cả điểm sai số lớn) để dự phòng khi lưu vị trí. */
    private var rawFix: Location? = null
    private var preciseCancelled = false
    private val watch by lazy { LocationWatch(this) { loc -> onWatchFix(loc) } }
    private var captureFor: String? = null
    private var captureFile: File? = null
    private lateinit var previewView: PreviewView
    private lateinit var btnShutter: Button
    private var imageCap: ImageCapture? = null
    private var camProvider: ProcessCameraProvider? = null
    private var photoTaken = false
    private var shooting = false
    private lateinit var unsavedPage: LinearLayout
    private lateinit var tvUnsavedNum: TextView
    private lateinit var tvUnsavedName: TextView
    private lateinit var unsavedTitle: TextView
    private lateinit var btnUnsavedSms: Button
    private lateinit var btnUnsavedHistory: Button
    private lateinit var btnUnsavedClose: Button
    /** Trang "chỉ có nút Lưu vị trí" mở bằng cách gõ # rồi bấm Tìm (vị trí không có số). */
    private var noPhoneMode = false
    private var unsavedPhone: String? = null
    /** Hàng nút Gọi của trang "Số này chưa lưu vị trí": một nút, hoặc Gọi SIM 1 / SIM 2 nếu máy hai SIM. */
    private lateinit var callRow: LinearLayout
    private var askedPhoneState = false
    private var savePhotoView: ImageView? = null
    private var savePhotoFile: File? = null
    // Hộp "Lưu vị trí" đang mở (để dựng lại nếu Android đóng app lúc đang chụp ảnh)
    private var saveDlgPhone: String? = null
    private var saveDlgLat = 0.0
    private var saveDlgLng = 0.0
    private var saveDlgName = ""
    private lateinit var bottomPanel: View
    private lateinit var mapParams: FrameLayout.LayoutParams

    /** Bản đồ full màn hình: ẩn thanh tìm số và bảng thông tin; bấm lần nữa để trở lại như cũ. */
    private fun toggleFullMap() {
        fullMap = !fullMap
        val vis = if (fullMap) View.GONE else View.VISIBLE
        topPanel.visibility = vis
        bottomPanel.visibility = vis
        btnFullMap.text = if (fullMap) "Thu nhỏ" else "⛶ Toàn màn hình"
        fitMapAbovePanel()
        placeFullMapButton()
    }

    /** Đặt nút Toàn màn hình sát góc phải dưới của phần bản đồ nhìn thấy. */
    private fun placeFullMapButton() {
        if (!::btnFullMap.isInitialized || !::bottomPanel.isInitialized) return
        val lp = btnFullMap.layoutParams as? FrameLayout.LayoutParams ?: return
        val bottom = if (fullMap || bottomPanel.visibility != View.VISIBLE) 0 else bottomPanel.height
        if (lp.bottomMargin != bottom || lp.rightMargin != 0 || lp.leftMargin != 0 || lp.topMargin != 0) {
            lp.bottomMargin = bottom
            lp.rightMargin = 0
            lp.leftMargin = 0
            lp.topMargin = 0
            lp.gravity = Gravity.BOTTOM or Gravity.END
            btnFullMap.layoutParams = lp
        }
    }

    /** Bản đồ chiếm phần trên, dừng đúng ở mép trên bảng thông tin. */
    private fun fitMapAbovePanel() {
        if (!::mapParams.isInitialized || !::bottomPanel.isInitialized) return
        val h = if (fullMap || bottomPanel.visibility == View.GONE) 0 else bottomPanel.height
        if (mapParams.bottomMargin != h) {
            mapParams.bottomMargin = h
            map.layoutParams = mapParams
        }
    }

    private val io = Executors.newSingleThreadExecutor()
    private lateinit var sync: Sync
    private val markerPlaces = HashMap<Marker, Place>()

    // Nhiều vị trí cùng một chỗ gộp thành một cụm; bấm cụm thì tỏa ra thành vòng tròn nối dây về điểm giữa
    private class Mk(val p: Place, val color: Int, val label: String)
    private val CLUSTER_METERS = 12.0

    /**
     * Hai điểm cách nhau trong vòng này mà đường nối giữa chúng là MỘT ĐƯỜNG THẲNG dọc theo đường (đường xe máy giữa
     * hai điểm gần bằng đường thẳng) thì đi bộ nối thẳng, được đi ngược chiều. Phải rẽ vào hẻm, hay hai bên đường
     * (đi theo đường dài hơn hẳn hoặc không tiến dọc theo đường) thì vẫn phải chạy xe.
     */
    private val WALK_METERS = 15.0

    /** Các cặp điểm (khoá "a>b") của chuyến hiện tại được phép đi bộ nối thẳng; dùng lại khi vẽ đường. */
    private val walkPairs: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Các cặp điểm mà lối tắt kiểu xe đạp (hẻm nhỏ) ngắn hơn hẳn đường xe máy; dùng lại khi vẽ đường. */
    private val bikeShort: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val bikeLegCache = java.util.concurrent.ConcurrentHashMap<String, RouteResult>()

    /**
     * Bản đồ đôi khi chặn xe máy ở hẻm nhỏ mà thực tế vẫn chạy được, nên đường xe máy vòng rất xa.
     * Cặp điểm nào đường kiểu xe đạp ngắn hơn hẳn (< 60% và tiết kiệm >= 150 m) thì lấy đường tắt đó.
     */
    private fun shortcutMatrix(nodes: List<LL>, motor: Array<DoubleArray>): Array<DoubleArray> {
        bikeShort.clear()
        val bike = Roads.table(nodes, "bicycle") ?: return motor
        val out = Array(nodes.size) { motor[it].clone() }
        for (i in nodes.indices) for (j in nodes.indices) {
            if (i == j) continue
            val m = motor[i][j]
            val b = bike[i][j]
            if (b < 0.6 * m && m - b >= 150.0) {
                out[i][j] = b
                bikeShort.add(legKey(nodes[i], nodes[j]))
            }
        }
        return out
    }
    /** Trên bản đồ có nhóm điểm chụm không (để vẽ lại khi đổi mức phóng). */
    private var hasClusters = false

    private var curLoc: Location? = null
    private var selected: Place? = null

    /** Lớp phủ "Đang tạo chuyến đi…" (vòng xoay) và cờ đang tạo chuyến. */
    private lateinit var tripOverlay: FrameLayout
    private lateinit var tripLabel: TextView
    private var searching = false
    private var tripBuilding = false
    private var centered = false

    // Đường đi đang vẽ trên bản đồ (thứ tự các điểm được lưu riêng, xem savedPhones)
    private var routeLine: List<LL>? = null
    // Bảng khoảng cách của chuyến hiện tại: giao một điểm thì tính lại ngay từ bảng này, không chờ GPS/mạng
    private var lastTable: Array<DoubleArray>? = null
    private var lastStops: List<Place> = emptyList()
    private var lastStart: LL? = null
    private var lastRoadFlag = false
    private var routeSeq = 0
    // Đường thật của từng chặng giữa hai điểm (theo toạ độ): giao một điểm thì các chặng còn lại dùng lại, không tải lại
    private val legCache = java.util.concurrent.ConcurrentHashMap<String, RouteResult>()
    private var routeOrder: List<Place>? = null
    private var routeLegs: List<Double>? = null
    private var routeTotal = 0.0
    private var routeByRoad = false
    /** Một phần chặng theo đường thật, một phần chim bay (chặng lỗi). */
    private var routePartial = false
    private var dirLine: List<LL>? = null
    private var dirInfo: String? = null

    // Quyền camera cho camera nhúng trong trang chụp ảnh
    private val pageCamPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) bindPageCamera() else {
            toast("Cần quyền camera để chụp ảnh")
            closeCapturePage(keepPhoto = false)
        }
    }

    // Lưu số + tên vào danh bạ máy sau khi lưu/sửa tên vị trí (cần quyền danh bạ)
    private var pendingContact: Pair<String, String>? = null
    private val contactsPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
            val pc = pendingContact
            pendingContact = null
            if (pc != null && res.values.all { it }) saveToContacts(pc.first, pc.second)
        }

    private fun saveToContacts(name: String, phone: String) {
        val need = arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS)
        if (need.any { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }) {
            pendingContact = name to phone
            contactsPermLauncher.launch(need)
            return
        }
        if (ContactSaver.saveIfMissing(this, name, phone)) toast("Đã lưu $name vào danh bạ")
    }

    private val scanLauncher = registerForActivityResult(ScanContract()) { result ->
        val code = result.contents
        if (code != null) onScanned(code) else {
            // Thoát giữa chừng: bỏ ảnh đã chụp dở
            trackPhoto?.delete()
            trackPhoto = null
        }
    }

    // Quét mã để tìm vị trí giao: mã đã gắn vào vị trí nào thì mở vị trí đó
    private val findScanLauncher = registerForActivityResult(ScanContract()) { result ->
        val code = result.contents?.trim()
        if (!code.isNullOrEmpty()) onFindScanned(code)
    }

    private val findPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) findScanLauncher.launch(findScanOptions()) else toast("Cần quyền camera để quét mã")
    }

    private val cameraPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) scanLauncher.launch(scanOptions()) else toast("Cần quyền camera để quét mã")
    }

    private val packPhotoLauncher =
        registerForActivityResult(InAppCamera()) { ok -> onPackPhoto(ok) }

    private val pendingPerm = ArrayList<(Boolean) -> Unit>()

    private val takePhotoLauncher =
        registerForActivityResult(InAppCamera()) { ok ->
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
    private var pendingCallHandle: PhoneAccountHandle? = null
    private val callPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            val num = pendingCall
            val h = pendingCallHandle
            pendingCall = null
            pendingCallHandle = null
            if (num != null) {
                if (ok) placeCall(num, h) else dialOtherApp(num)
            }
        }

    /** Xin quyền đọc trạng thái điện thoại để biết máy có hai SIM hay không. */
    private val phoneStatePermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refreshCallButtons() }

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
            val cbs = ArrayList(pendingPerm)
            pendingPerm.clear()
            val fine = res[Manifest.permission.ACCESS_FINE_LOCATION] == true
            val coarse = res[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (!fine && coarse) {
                toast(
                    "Máy chỉ cấp vị trí gần đúng. Vào Cài đặt > Ứng dụng > Trợ lý GHN > Quyền > Vị trí, " +
                        "bật \"Dùng vị trí chính xác\"."
                )
            } else if (!fine) {
                toast("Cần cấp quyền vị trí để dùng app")
            }
            cbs.forEach { it(fine || coarse) }
        }

    // ------------------------------------------------------------------ vòng đời

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("trackPhone", trackPhone)
        outState.putString("trackCode", trackCode)
        outState.putString("trackName", trackName)
        outState.putString("trackPhoto", trackPhoto?.path)
        outState.putString("savePhotoFile", savePhotoFile?.path)
        outState.putString("unsavedPhone", unsavedPhone)
        outState.putString("saveDlgPhone", saveDlgPhone)
        outState.putDouble("saveDlgLat", saveDlgLat)
        outState.putDouble("saveDlgLng", saveDlgLng)
        outState.putString("saveDlgName", saveDlgName)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            trackPhone = savedInstanceState.getString("trackPhone")
            trackCode = savedInstanceState.getString("trackCode")
            trackName = savedInstanceState.getString("trackName")
            trackPhoto = savedInstanceState.getString("trackPhoto")?.let { File(it) }
            savePhotoFile = savedInstanceState.getString("savePhotoFile")?.let { File(it) }
            unsavedPhone = savedInstanceState.getString("unsavedPhone")
            saveDlgPhone = savedInstanceState.getString("saveDlgPhone")
            saveDlgLat = savedInstanceState.getDouble("saveDlgLat")
            saveDlgLng = savedInstanceState.getDouble("saveDlgLng")
            saveDlgName = savedInstanceState.getString("saveDlgName") ?: ""
        }
        val cfg = Configuration.getInstance()
        cfg.userAgentValue = packageName // giống bản #42 (chạy bản đồ bình thường)
        // Bản đồ offline lưu ở filesDir (không bị Android tự dọn khi đầy bộ nhớ / không mất khi "Xóa bộ nhớ đệm")
        val base = File(filesDir, "osmdroid")
        migrateOfflineMapCache(File(cacheDir, "osmdroid"), base)
        cfg.osmdroidBasePath = base
        cfg.osmdroidTileCache = File(base, "tiles")
        // Cache ảnh bản đồ lớn; máy chủ OSM chỉ cho tối đa 2 kết nối tải ô song song,
        // vượt quá sẽ bị chặn (HTTP 429/403) -> bản đồ chỉ còn nền lưới xám
        cfg.tileFileSystemCacheMaxBytes = 3000L * 1024 * 1024
        cfg.tileFileSystemCacheTrimBytes = 2700L * 1024 * 1024
        cfg.expirationOverrideDuration = OFFLINE_TILE_TTL_MS // ô ảnh đã lưu dùng ~10 năm (gần như vĩnh viễn)
        cfg.tileDownloadThreads = 2
        cfg.tileFileSystemThreads = 8

        db = SyncHub.db(applicationContext)
        sync = SyncHub.sync(applicationContext)
        sync.onChanged = {
            refreshMap()
            updateInfo()
        }
        pruneOldRoutePrefs()
        buildUi()
        // Dựng lại hộp "Lưu vị trí" nếu app bị đóng khi đang chụp ảnh
        saveDlgPhone?.let { ph ->
            val l = Location("restore")
            l.latitude = saveDlgLat
            l.longitude = saveDlgLng
            askNameAndSave(ph, l, saveDlgName, keepFile = true)
        }
        // Đang dở trang "số chưa lưu" thì mở lại
        if (saveDlgPhone == null) unsavedPhone?.let { if (trackPhone == null) showUnsavedPage(it) }
        diagnoseOsm()
        updateSaveMapButton()
        resumeOfflineJob()
        refreshMap()
        // Mở lại app (vd. sau khi bấm gọi app tự tắt): điền lại số vừa tìm trong ngày vào ô số ở trên cùng.
        // Nếu có số từ app khác chuyển sang thì handleIntent bên dưới sẽ thay bằng số đó.
        try {
            val ls = getSharedPreferences("last_search", MODE_PRIVATE)
            val lp = ls.getString("phone", null)
            if (lp != null && ls.getString("day", "") == today() && etPhone.text.isNullOrEmpty()) {
                etPhone.setText(lp)
            }
        } catch (e: Exception) {
        }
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
                // Lần đầu mở app: hỏi tải sẵn bản đồ quanh vị trí hiện tại
                val sp = getSharedPreferences("offline_map", MODE_PRIVATE)
                if (!sp.getBoolean("asked", false)) {
                    sp.edit().putBoolean("asked", true).apply()
                    saveMapOffline(GeoPoint(loc.latitude, loc.longitude), firstRun = true)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** Mã vận đơn và ảnh cục hàng chỉ giữ trong ngày; sang ngày mới thì xóa. Vị trí (số điện thoại) giữ mãi. */
    private fun purgeOldTracking() {
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        val dir = File(filesDir, "photos")
        try {
            for (name in db.purgeTrackingBefore(cal.timeInMillis)) File(dir, name).delete()
        } catch (e: Exception) {
        }
    }

    override fun onResume() {
        super.onResume()
        CallService.clearStaleNotifications(applicationContext)
        purgeOldTracking()
        clearStaleCallNotifications()
        SyncService.ensure(applicationContext)
        map.onResume()
        if (hasPerm()) watch.start()
        btnDefault.visibility = if (isDefaultForTel()) View.GONE else View.VISIBLE
    }

    /** Dọn thông báo cuộc gọi bị kẹt: cuộc gọi đã kết thúc mà thông báo "Cuộc gọi đến" / "Đang gọi" còn treo. */
    private fun clearStaleCallNotifications() {
        if (CallHolder.calls.isNotEmpty()) return
        try {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            nm.cancel(CallService.NOTIF_ID)
            nm.cancel(CallService.ONGOING_ID)
        } catch (_: Exception) {
        }
    }

    override fun onPause() {
        watch.stop()
        map.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        uiHandler.removeCallbacks(dlTicker)
        sync.onChanged = null
        io.shutdown()
        super.onDestroy()
    }

    private fun handleIntent(i: Intent?) {
        if (i == null) return
        var text: String? = null
        if (i.action == Intent.ACTION_PROCESS_TEXT) {
            text = i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            i.action = null
        } else if ((i.action == Intent.ACTION_DIAL || i.action == Intent.ACTION_VIEW) &&
            i.data?.scheme == "tel"
        ) {
            // Người dùng bấm nút gọi / bấm vào số điện thoại rồi chọn app này
            text = i.data?.schemeSpecificPart
                ?: i.dataString?.removePrefix("tel:")?.let { android.net.Uri.decode(it) }
            i.action = null
        }
        if (text != null) {
            setSearching(true)
            // Phòng khi bản đồ không dựng xong: không để lớp che kẹt mãi
            uiHandler.postDelayed({ setSearching(false) }, 6000)
            searchWhenReady(text)
        }
    }

    /**
     * Số từ app khác chuyển sang: TỰ TÌM ngay (như bấm Tìm), không chỉ dán số vào ô.
     * Mở nguội thì bản đồ chưa dựng xong (rộng/cao = 0) nên phải chờ dựng xong mới tìm,
     * nếu không vị trí không được căn giữa/hiện ra và người dùng phải bấm Tìm lại.
     */
    private fun searchWhenReady(text: String) {
        // Đang mở trang khác (vị trí cũ, số chưa lưu, ảnh, hộp thoại...) thì đóng hết để kết quả mới hiện lên trên cùng
        dismissOverlays()
        (Phone.normalize(text) ?: text.trim()).let { etPhone.setText(it) }
        if (map.width > 0 && map.height > 0) {
            handleTextFromApp(text)
            return
        }
        map.viewTreeObserver.addOnGlobalLayoutListener(object : android.view.ViewTreeObserver.OnGlobalLayoutListener {
            override fun onGlobalLayout() {
                if (map.width == 0 || map.height == 0) return
                map.viewTreeObserver.removeOnGlobalLayoutListener(this)
                map.post { handleTextFromApp(text) }
            }
        })
    }

    /** Các hộp thoại đang mở (để đóng khi có số mới từ app khác chuyển sang). */
    private val openDialogs = mutableListOf<AlertDialog>()

    private inner class TrackedBuilder(ctx: Context) : AlertDialog.Builder(ctx) {
        override fun create(): AlertDialog {
            val d = super.create()
            openDialogs.removeAll { !it.isShowing }
            openDialogs.add(d)
            return d
        }
    }

    private fun dismissOverlays() {
        for (d in openDialogs.toList()) {
            try { if (d.isShowing) d.dismiss() } catch (_: Exception) {}
        }
        openDialogs.clear()
        if (photoViewer.visibility == View.VISIBLE) hidePhotoViewer()
        if (photoPage.visibility == View.VISIBLE) closeCapturePage(keepPhoto = false)
        if (unsavedPage.visibility == View.VISIBLE) hideUnsavedPage()
        unsavedPhone = null
        noPhoneMode = false
    }

    // ------------------------------------------------------------------ giao diện

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    /** Nguồn ảnh bản đồ theo mẫu URL {z}/{x}/{y}. */
    private class TplSource(name: String, max: Int, private val tpl: Array<String>) :
        OnlineTileSourceBase(name, 0, max, 256, ".png", tpl) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            return tpl[(x + y) % tpl.size]
                .replace("{z}", z.toString()).replace("{x}", x.toString()).replace("{y}", y.toString())
        }
    }

    /** Chỉ dùng 1 nguồn: bản đồ OSM chuẩn. */
    private val osmSource: OnlineTileSourceBase = TileSourceFactory.MAPNIK as OnlineTileSourceBase

    private val OFFLINE_TILE_TTL_MS = 3650L * 24 * 3600 * 1000

    /** Chuyển cache bản đồ cũ (cacheDir) sang filesDir một lần, rồi gia hạn mọi ô đã lưu ~10 năm. */
    private fun migrateOfflineMapCache(old: File, new: File) {
        try {
            if (old.exists() && !new.exists()) {
                new.parentFile?.mkdirs()
                if (!old.renameTo(new)) old.copyRecursively(new, overwrite = false).also { old.deleteRecursively() }
            }
            val sp = getSharedPreferences("offline_map", MODE_PRIVATE)
            val db = File(new, "cache.db")
            if (!sp.getBoolean("ttl10y", false) && db.exists()) {
                val d = android.database.sqlite.SQLiteDatabase.openDatabase(
                    db.path, null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE)
                try {
                    d.execSQL("UPDATE tiles SET expires = ?", arrayOf<Any>(System.currentTimeMillis() + OFFLINE_TILE_TTL_MS))
                } finally { d.close() }
                sp.edit().putBoolean("ttl10y", true).apply()
            }
        } catch (_: Exception) {
        }
    }

    private val zMinOff = 12
    private val zMaxOff = 16

    private fun updateSaveMapButton() {
        if (!::btnSaveMap.isInitialized) return
        btnSaveMap.text = if (TileDownloader.running) {
            val t = TileDownloader.total.coerceAtLeast(1)
            "💾 Đang tải bản đồ ${TileDownloader.done * 100 / t}% (${TileDownloader.done}/${TileDownloader.total})"
        } else "💾 Lưu bản đồ khu vực này vào máy"
        // Đã tải xong rồi thì ẩn nút; muốn tải thêm khu vực khác thì vào Cài đặt
        val doneOnce = getSharedPreferences("offline_map", MODE_PRIVATE).getBoolean("done", false)
        btnSaveMap.visibility = if (TileDownloader.running || !doneOnce) View.VISIBLE else View.GONE
    }

    private fun startOfflineJob(lat: Double, lon: Double, rKm: Int, zMax: Int = zMaxOff) {
        val sp = getSharedPreferences("offline_map", MODE_PRIVATE)
        sp.edit().putString("job", "$lat,$lon,$rKm,$zMax").apply()
        val ua = Configuration.getInstance().userAgentValue
        TileDownloader.start(lat, lon, rKm, zMinOff, zMax, osmSource, ua) { completed ->
            // xong thì xóa việc dở; người dùng dừng cũng xóa; app bị tắt giữa chừng thì còn lại để tải tiếp
            if (completed || !TileDownloader.running) sp.edit().remove("job").apply()
            runOnUiThread {
                if (completed) sp.edit().putBoolean("done", true).apply()
                updateSaveMapButton()
                if (completed) toast("Đã tải xong bản đồ khu vực")
            }
        }
        uiHandler.removeCallbacks(dlTicker)
        uiHandler.post(dlTicker)
    }

    /** Mở app lại mà lần tải trước chưa xong thì tự tải tiếp (ô đã có sẽ được bỏ qua). */
    private fun resumeOfflineJob() {
        if (TileDownloader.running) { uiHandler.post(dlTicker); return }
        val job = getSharedPreferences("offline_map", MODE_PRIVATE).getString("job", null) ?: return
        val p = job.split(",")
        if (p.size !in 3..4) return
        val lat = p[0].toDoubleOrNull() ?: return
        val lon = p[1].toDoubleOrNull() ?: return
        val r = p[2].toIntOrNull() ?: return
        val zMax = p.getOrNull(3)?.toIntOrNull() ?: zMaxOff
        toast("Tiếp tục tải bản đồ đang dở")
        startOfflineJob(lat, lon, r, zMax)
    }

    /** Tải sẵn ô bản đồ quanh tâm màn hình vào máy để dùng khi mạng yếu / không có mạng. */
    private fun saveMapOffline(at: GeoPoint? = null, firstRun: Boolean = false) {
        if (TileDownloader.running) {
            val t = TileDownloader.total.coerceAtLeast(1)
            TrackedBuilder(this)
                .setTitle("Đang tải bản đồ ${TileDownloader.done * 100 / t}%")
                .setMessage("${TileDownloader.done}/${TileDownloader.total} ô. ${TileDownloader.status}\n" +
                    "App tải chậm, đúng giới hạn của OSM, tự chờ khi bị giới hạn và tải tiếp cho tới khi xong.")
                .setPositiveButton("Đóng", null)
                .setNegativeButton("Dừng tải") { _, _ -> TileDownloader.stop() }
                .show()
            return
        }
        val c = map.mapCenter
        val center = at ?: GeoPoint(c.latitude, c.longitude)
        // (bán kính km, zoom tối đa): 4 mức thường (nét tới ~6x) + 2 mức "chi tiết cao" zoom 18 (nét tới 25x)
        val opts = listOf(3 to zMaxOff, 5 to zMaxOff, 10 to zMaxOff, 20 to zMaxOff, 3 to 18, 5 to 18, 10 to 18, 20 to 18)
        val labels = opts.map { (r, zm) ->
            val n = TileDownloader.count(center.latitude, center.longitude, r, zMinOff, zm)
            val mins = n * 0.3 / 60
            val head = if (zm > zMaxOff) "Chi tiết cao (nét tới 25x): $r km" else "Bán kính $r km"
            "$head  (~$n ô ảnh, khoảng ${n * 15 / 1024 + 1} MB, ~${mins.toInt() + 1} phút)"
        }.toTypedArray()
        TrackedBuilder(this)
            .setTitle(if (firstRun) "Tải bản đồ quanh vị trí của bạn về máy?" else "Lưu bản đồ quanh giữa màn hình")
            .setItems(labels) { _, i ->
                toast("Đang tải chậm theo giới hạn OSM, cứ để app chạy, tắt app thì lần sau mở sẽ tự tải tiếp")
                startOfflineJob(center.latitude, center.longitude, opts[i].first, opts[i].second)
            }
            .setNegativeButton(if (firstRun) "Để sau" else "Hủy", null)
            .show()
    }

    /** Chẩn đoán: thử tải 1 ô OSM và báo mã lỗi nếu không được (chỉ hiện khi lỗi). */
    private fun diagnoseOsm() {
        val ua = Configuration.getInstance().userAgentValue
        Thread {
            val msg = try {
                val c = java.net.URL("https://tile.openstreetmap.org/6/51/31.png")
                    .openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 10000
                c.readTimeout = 10000
                c.setRequestProperty("User-Agent", ua)
                try {
                    val code = c.responseCode
                    if (code == 200) null else "OSM trả về HTTP $code"
                } finally {
                    c.disconnect()
                }
            } catch (e: Exception) {
                "Không kết nối được OSM: ${e.javaClass.simpleName} ${e.message ?: ""}"
            }
            if (msg != null) runOnUiThread { toast(msg) }
        }.start()
    }

    private fun topBtnLp() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)).apply {
            marginStart = dp(2)
            marginEnd = dp(2)
        }

    /** Thu hẹp chiều cao nút (bỏ chiều cao tối thiểu 48dp và đệm trên/dưới của nút mặc định). */
    private fun compact(b: Button) {
        b.minHeight = 0
        b.minimumHeight = 0
        b.setPadding(b.paddingLeft, 0, b.paddingRight, 0)
    }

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
        map.setTileSource(osmSource)
        map.setMultiTouchControls(true)
        rotationOverlay = RotationGestureOverlay(map)
        rotationOverlay.isEnabled = true
        map.overlays.add(rotationOverlay)
        map.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        map.maxZoomLevel = 19.999999 // 100x: ảnh OSM chỉ có đến mức 19 (50x), từ 50x đến 100x phóng to ảnh mức 19; dưới 20.0 nên không xin ảnh mức 20 (không có, sẽ trống)
        map.controller.setZoom(baseZoom)
        map.controller.setCenter(GeoPoint(10.0452, 105.7469))
        mapParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        )
        root.addView(map, mapParams)

        // Thanh tìm số phía trên
        val top = LinearLayout(this)
        topPanel = top
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setBackgroundColor(Color.WHITE)
        top.setPadding(dp(10), dp(6), dp(10), dp(6))
        top.elevation = dp(4).toFloat()

        // Nút cập nhật góc trái phía trên
        btnUpdate = Button(this)
        btnUpdate.text = "⚙"
        btnUpdate.textSize = 12f
        btnUpdate.isAllCaps = false
        btnUpdate.setOnClickListener { showSettings() }
        top.addView(btnUpdate, topBtnLp())

        etPhone = EditText(this)
        etPhone.hint = "Nhập số điện thoại"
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
        top.addView(bFind, topBtnLp())
        for (x in listOf(btnUpdate, bFind)) {
            x.textSize = 11f
            x.minWidth = 0
            x.minimumWidth = 0
            x.minHeight = 0
            x.minimumHeight = 0
            x.setPadding(dp(6), 0, dp(6), 0)
        }
        btnUpdate.textSize = 20f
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

        // Ô ảnh ở góc phải bảng dưới: có ảnh thì hiện ảnh, chưa có thì hiện biểu tượng máy ảnh
        photoBox = FrameLayout(this)
        photoBox.setBackgroundColor(Color.parseColor("#EEEEEE"))
        photoBox.visibility = View.GONE
        photoBox.setOnClickListener { onPhotoBoxClick() }
        ivPhoto = ImageView(this)
        ivPhoto.scaleType = ImageView.ScaleType.CENTER_CROP
        ivPhoto.visibility = View.GONE
        photoBox.addView(
            ivPhoto,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        tvNoPhoto = TextView(this)
        tvNoPhoto.text = "📷"
        tvNoPhoto.textSize = 24f
        tvNoPhoto.gravity = Gravity.CENTER
        photoBox.addView(
            tvNoPhoto,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        tvPhotoCount = TextView(this)
        tvPhotoCount.textSize = 12f
        tvPhotoCount.setTextColor(Color.WHITE)
        tvPhotoCount.setBackgroundColor(Color.parseColor("#88000000"))
        tvPhotoCount.setPadding(dp(6), dp(2), dp(6), dp(2))
        tvPhotoCount.visibility = View.GONE
        photoBox.addView(
            tvPhotoCount,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END)
        )
        // Tên địa điểm với nút Sửa tên bên phải; bên dưới là thông tin; ô ảnh bên phải
        val leftCol = LinearLayout(this)
        leftCol.orientation = LinearLayout.VERTICAL
        val nameRow = LinearLayout(this)
        nameRowView = nameRow
        nameRow.orientation = LinearLayout.HORIZONTAL
        nameRow.gravity = Gravity.CENTER_VERTICAL
        tvTitle = TextView(this)
        tvTitle.textSize = 26f
        tvTitle.setTypeface(null, android.graphics.Typeface.BOLD)
        tvTitle.maxLines = 1
        tvTitle.setHorizontallyScrolling(true)
        tvTitle.setTextColor(Color.parseColor("#2E7D32"))
        // Tên dài: kéo tay qua lại (trái/phải) để xem hết tên
        val titleScroll = HorizontalScrollView(this)
        titleScroll.isHorizontalScrollBarEnabled = false
        titleScroll.overScrollMode = View.OVER_SCROLL_NEVER
        titleScroll.addView(tvTitle, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        nameRow.addView(titleScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        btnEdit = btn("Sửa tên", 1f) { editName() }
        btnEdit.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34))
        compact(btnEdit)
        btnEdit.visibility = View.GONE
        nameRow.addView(btnEdit)
        leftCol.addView(nameRow)
        // Dòng số điện thoại với nút Xoá vị trí bên phải
        phoneRow = LinearLayout(this)
        phoneRow.orientation = LinearLayout.HORIZONTAL
        phoneRow.gravity = Gravity.CENTER_VERTICAL
        tvPhone = TextView(this)
        tvPhone.textSize = 14f
        tvPhone.setTextColor(Color.parseColor("#D32F2F"))
        phoneRow.addView(tvPhone, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        btnDelPlace = btn("🗑 Xoá vị trí", 0f) {
            selected?.let { p -> confirmDeletePlace(p) {} }
        }
        btnDelPlace.setTextColor(Color.parseColor("#C62828"))
        btnDelPlace.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34))
        compact(btnDelPlace)
        phoneRow.addView(btnDelPlace)
        phoneRow.visibility = View.GONE
        leftCol.addView(phoneRow)
        tvInfo = TextView(this)
        tvInfo.textSize = 14f
        tvInfo.setTextColor(Color.BLACK)
        val infoH = (resources.displayMetrics.heightPixels * 0.3f).toInt()
        val sv = MaxHeightScrollView(this, infoH)
        sv.addView(tvInfo)
        // Khung danh sách chuyến đi: thấy sẵn vài dòng, vuốt lên xuống để xem hết
        leftCol.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        infoRow = LinearLayout(this)
        infoRow.orientation = LinearLayout.HORIZONTAL
        infoRow.gravity = Gravity.TOP
        infoRow.addView(leftCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        infoRow.addView(photoBox, LinearLayout.LayoutParams(dp(84), dp(63)))
        bottom.addView(infoRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Hàng trên: Gọi | Mã
        rowPlace = LinearLayout(this)
        rowPlace.orientation = LinearLayout.HORIZONTAL
        rowPlace.visibility = View.GONE
        btnCall = btn("Gọi", 1f) { callSelected() }
        callDefaultBg = btnCall.background
        callDefaultColor = btnCall.textColors
        rowPlace.addView(btnCall)
        bottom.addView(rowPlace)

        // Hàng mã đơn (hiện/ẩn bằng thanh gạt trong Cài đặt): Quét mã | Mã (n) | Tìm bằng mã
        rowOrder = LinearLayout(this)
        rowOrder.orientation = LinearLayout.HORIZONTAL
        btnTrackScan = btn("📦 Quét mã đơn", 1f) {
            if (selected == null) toast(needPlaceMsg) else startTracking()
        }
        btnTrackList = btn("📋 Mã (0)", 1f) {
            if (selected == null) toast(needPlaceMsg) else showTrackingList()
        }
        rowOrder.addView(btnTrackScan)
        rowOrder.addView(btnTrackList)
        rowOrder.addView(btn("▦ Tìm bằng mã", 1f) { launchFindScan() })
        bottom.addView(rowOrder)
        applyOrderFeatures()

        // Hàng hai: Quét mã | Đã giao

        // Nút Đã giao nằm ngoài: hiện mỗi khi đã tạo xong chuyến đi (giao điểm đang chọn, không thì điểm kế tiếp)
        btnDeliverNext = btn("✔ Đã giao", 1f) { deliverNext() }
        btnDeliverNext.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        btnDeliverNext.isAllCaps = false
        btnDeliverNext.maxLines = 1
        btnDeliverNext.ellipsize = android.text.TextUtils.TruncateAt.END
        btnDeliverNext.visibility = View.GONE
        bottom.addView(btnDeliverNext)

        // Hàng cuối: Chỉ đường | Tạo chuyến đi | Tất cả | Bàn phím
        val rowMain = LinearLayout(this)
        rowMain.orientation = LinearLayout.HORIZONTAL
        btnDirections = btn("Chỉ đường", 1f) { directions() }
        rowMain.addView(btnDirections)
        rowMain.addView(btn("Tạo chuyến đi", 2f) { computeRoute() })
        rowMain.addView(btn("Tất cả", 1f) { showAll() })
        rowMain.addView(btn("Bàn phím", 1f) { startActivity(Intent(this, DialerActivity::class.java)) })
        bottom.addView(rowMain)

        btnSaveMap = btn("💾 Lưu bản đồ khu vực này vào máy", 1f) { saveMapOffline() }
        btnSaveMap.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        bottom.addView(btnSaveMap)

        btnDefault = btn("Đặt làm app gọi mặc định", 1f) { setAsDefault() }
        btnDefault.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        bottom.addView(btnDefault)

        root.addView(
            bottom,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            )
        )
        bottom.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fitMapAbovePanel() }

        // Nút phóng bản đồ full màn hình (góc phải dưới); bấm lần nữa để trở lại
        btnFullMap = Button(this)
        btnFullMap.text = "⛶ Toàn màn hình"
        btnFullMap.textSize = 13f
        btnFullMap.isAllCaps = false
        btnFullMap.setOnClickListener { toggleFullMap() }
        root.addView(
            btnFullMap,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END
            ).also {
                it.bottomMargin = 0
                it.rightMargin = 0
            }
        )
        // Nút nằm sát góc phải dưới của bản đồ (ngay trên bảng thông tin; khi ẩn bảng thì sát mép dưới)
        bottom.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placeFullMapButton() }
        btnFullMap.post { placeFullMapButton() }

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
                if (hasClusters) refreshMap() // vòng tròn giữ cùng cỡ trên màn hình khi đổi mức phóng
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
        unsavedPage.elevation = dp(20).toFloat()
        val tvT = TextView(this)
        tvT.text = "Số này chưa lưu vị trí"
        tvT.textSize = 18f
        tvT.setTextColor(Color.GRAY)
        tvT.gravity = Gravity.CENTER
        unsavedTitle = tvT
        unsavedPage.addView(tvT)
        // Tên trong danh bạ máy của số này (khi chưa lưu vị trí trong app)
        tvUnsavedName = TextView(this)
        tvUnsavedName.textSize = 28f
        tvUnsavedName.setTextColor(Color.parseColor("#1565C0"))
        tvUnsavedName.setTypeface(null, android.graphics.Typeface.BOLD)
        tvUnsavedName.gravity = Gravity.CENTER
        tvUnsavedName.setPadding(0, dp(16), 0, 0)
        tvUnsavedName.visibility = View.GONE
        unsavedPage.addView(tvUnsavedName)
        tvUnsavedNum = TextView(this)
        tvUnsavedNum.textSize = 34f
        tvUnsavedNum.setTextColor(Color.BLACK)
        tvUnsavedNum.gravity = Gravity.CENTER
        tvUnsavedNum.setPadding(0, dp(12), 0, dp(40))
        // Chạm 2 lần vào dãy số để sao chép
        val copyNumDetector = android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: android.view.MotionEvent): Boolean = true
            override fun onDoubleTap(e: android.view.MotionEvent): Boolean {
                val num = unsavedPhone ?: tvUnsavedNum.text.toString()
                if (num.isEmpty()) return true
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("so dien thoai", num))
                toast("Đã sao chép số $num")
                return true
            }
        })
        tvUnsavedNum.setOnTouchListener { _, ev -> copyNumDetector.onTouchEvent(ev) }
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
            // Chế độ không số: mỗi lần bấm là một vị trí mới với mã riêng
            val n = if (noPhoneMode) Phone.newNoPhoneKey { db.getPlace(it) != null } else unsavedPhone
            hideUnsavedPage()
            if (n != null) startSaveFlow(n)
        })
        callRow = LinearLayout(this)
        callRow.orientation = LinearLayout.HORIZONTAL
        val lpCallRow = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        lpCallRow.bottomMargin = dp(14)
        callRow.layoutParams = lpCallRow
        unsavedPage.addView(callRow)
        refreshCallButtons()
        // Lịch sử cuộc gọi của đúng số đang xem (nằm giữa nút Gọi và nút Nhắn tin)
        btnUnsavedHistory = bigBtn("🕘 Lịch sử cuộc gọi", Color.parseColor("#6A1B9A")) {
            val n = unsavedPhone?.let { Phone.normalize(it) ?: it }
            val i = Intent(this, CallHistoryActivity::class.java)
            if (n != null) i.putExtra(CallHistoryActivity.EXTRA_NUMBER, n)
            startActivity(i)
        }
        unsavedPage.addView(btnUnsavedHistory)
        btnUnsavedSms = bigBtn("💬 Nhắn tin", Color.parseColor("#00838F")) {
            unsavedPhone?.let { sendSmsTo(it) }
        }
        unsavedPage.addView(btnUnsavedSms)
        val bClose = Button(this)
        btnUnsavedClose = bClose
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

        // Trang chụp ảnh cho vị trí chưa có ảnh
        photoPage = LinearLayout(this)
        photoPage.orientation = LinearLayout.VERTICAL
        photoPage.gravity = Gravity.CENTER_HORIZONTAL
        photoPage.setBackgroundColor(Color.WHITE)
        photoPage.setPadding(dp(12), dp(56), dp(12), dp(8))
        photoPage.visibility = View.GONE
        photoPage.isClickable = true
        photoPage.elevation = dp(20).toFloat()
        tvPhotoTitle = TextView(this)
        tvPhotoTitle.textSize = 16f
        tvPhotoTitle.setTextColor(Color.GRAY)
        tvPhotoTitle.gravity = Gravity.CENTER
        photoPage.addView(tvPhotoTitle)
        // Camera trực tiếp ngay trong trang; chụp xong thì ảnh vừa chụp phủ lên chỗ xem trước
        val camFrame = FrameLayout(this)
        camFrame.setBackgroundColor(Color.BLACK)
        previewView = PreviewView(this)
        previewView.scaleType = PreviewView.ScaleType.FIT_CENTER
        camFrame.addView(
            previewView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        ivCapture = ImageView(this)
        ivCapture.scaleType = ImageView.ScaleType.FIT_CENTER
        ivCapture.setBackgroundColor(Color.BLACK)
        ivCapture.visibility = View.GONE
        camFrame.addView(
            ivCapture,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        photoPage.addView(
            camFrame,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).also {
                it.topMargin = dp(8)
                it.bottomMargin = dp(8)
            }
        )
        val camRow = LinearLayout(this)
        camRow.orientation = LinearLayout.HORIZONTAL
        btnShutter = btn("📷 Chụp", 1f) { onShutter() }
        btnShutter.textSize = 16f
        btnSavePhoto = btn("Lưu ảnh", 1f) { saveCapturedPhoto() }
        btnSavePhoto.textSize = 16f
        btnSavePhoto.isEnabled = false
        val bCancelPhoto = btn("Hủy", 1f) { closeCapturePage(keepPhoto = false) }
        bCancelPhoto.textSize = 16f
        camRow.addView(btnShutter)
        camRow.addView(btnSavePhoto)
        camRow.addView(bCancelPhoto)
        photoPage.addView(camRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        root.addView(
            photoPage,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        // Xem ảnh toàn màn hình: bấm vào ảnh hoặc nút Back để thoát
        photoViewer = FrameLayout(this)
        photoViewer.setBackgroundColor(Color.BLACK)
        photoViewer.visibility = View.GONE
        photoViewer.isClickable = true
        photoViewer.elevation = dp(20).toFloat()
        ivFull = ImageView(this)
        ivFull.scaleType = ImageView.ScaleType.FIT_CENTER
        photoViewer.addView(
            ivFull,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        tvViewCount = TextView(this)
        tvViewCount.textSize = 16f
        tvViewCount.setTextColor(Color.WHITE)
        tvViewCount.gravity = Gravity.CENTER
        tvViewCount.setPadding(dp(16), dp(16), dp(16), dp(16))
        photoViewer.addView(
            tvViewCount,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        )
        val bClosePhoto = Button(this)
        bClosePhoto.text = "✕"
        bClosePhoto.isAllCaps = false
        bClosePhoto.setOnClickListener { hidePhotoViewer() }
        photoViewer.addView(
            bClosePhoto,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END)
        )
        // Xoá ảnh đang xem (góc trên bên trái)
        val bDelPhoto = Button(this)
        bDelPhoto.text = "🗑 Xoá ảnh"
        bDelPhoto.isAllCaps = false
        bDelPhoto.setOnClickListener { confirmDeleteViewerPhoto() }
        photoViewer.addView(
            bDelPhoto,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START)
        )
        btnPrevPhoto = Button(this)
        btnPrevPhoto.text = "‹"
        btnPrevPhoto.textSize = 28f
        btnPrevPhoto.isAllCaps = false
        btnPrevPhoto.setOnClickListener { showViewerAt(viewerIndex - 1) }
        photoViewer.addView(
            btnPrevPhoto,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.START)
        )
        btnNextPhoto = Button(this)
        btnNextPhoto.text = "›"
        btnNextPhoto.textSize = 28f
        btnNextPhoto.isAllCaps = false
        btnNextPhoto.setOnClickListener { showViewerAt(viewerIndex + 1) }
        photoViewer.addView(
            btnNextPhoto,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL or Gravity.END)
        )
        btnAddPhoto = Button(this)
        btnAddPhoto.text = "+"
        btnAddPhoto.textSize = 32f
        btnAddPhoto.isAllCaps = false
        btnAddPhoto.setPadding(0, 0, 0, 0)
        btnAddPhoto.minWidth = 0
        btnAddPhoto.minHeight = 0
        btnAddPhoto.contentDescription = "Chụp thêm ảnh"
        btnAddPhoto.setOnClickListener {
            val p = selected
            hidePhotoViewer()
            if (p != null) openCapturePage(p)
        }
        val lpAdd = FrameLayout.LayoutParams(dp(64), dp(64), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        lpAdd.bottomMargin = dp(24)
        photoViewer.addView(btnAddPhoto, lpAdd)
        root.addView(
            photoViewer,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        // Lớp phủ khi đang tạo chuyến đi: vòng xoay + dòng chữ, chặn thao tác trên bản đồ
        tripOverlay = FrameLayout(this)
        tripOverlay.setBackgroundColor(Color.parseColor("#B3FFFFFF"))
        tripOverlay.isClickable = true
        tripOverlay.visibility = View.GONE
        val tripBox = LinearLayout(this)
        tripBox.orientation = LinearLayout.VERTICAL
        tripBox.gravity = Gravity.CENTER_HORIZONTAL
        tripBox.addView(android.widget.ProgressBar(this), LinearLayout.LayoutParams(dp(64), dp(64)))
        val tripText = TextView(this)
        tripLabel = tripText
        tripText.text = "Đang tạo chuyến đi…"
        tripText.textSize = 18f
        tripText.setTextColor(Color.parseColor("#37474F"))
        tripText.setTypeface(tripText.typeface, android.graphics.Typeface.BOLD)
        tripText.gravity = Gravity.CENTER
        tripBox.addView(tripText, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).also { it.topMargin = dp(12) })
        tripOverlay.addView(
            tripBox,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER
            )
        )
        root.addView(
            tripOverlay,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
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

    /** Điểm vị trí mới nhất còn trong [maxAgeMs] (từ bộ theo dõi hoặc hệ thống), hoặc null. */
    private fun recentFix(maxAgeMs: Long): Location? {
        val now = SystemClock.elapsedRealtimeNanos()
        val cands = listOfNotNull(rawFix, curLoc, if (hasPerm()) lastKnown() else null)
        return cands
            .filter { (now - it.elapsedRealtimeNanos) / 1_000_000L <= maxAgeMs }
            .minByOrNull { if (it.hasAccuracy()) it.accuracy else 9999f }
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
        preciseCancelled = false
        withPermission { ok ->
            if (!ok) {
                cb(null)
                return@withPermission
            }
            // Bấm Lưu là lưu ngay: dùng điểm GPS thật vừa nhận (trong 15 giây, chọn điểm sai số nhỏ nhất),
            // bộ theo dõi GPS luôn chạy nên gần như lúc nào cũng có sẵn, không phải chờ dò
            val now = recentFix(15_000L)
            if (now != null) {
                curLoc = now
                cb(now)
                return@withPermission
            }
            // Hiếm: chưa có điểm GPS nào vừa nhận (vừa bật GPS) thì mới phải đợi điểm đầu tiên, tối đa 8 giây
            toast("Đang lấy vị trí…")
            GpsSession(this, 8000L, 30f, { }, { loc ->
                if (loc != null) curLoc = loc
                cb(loc)
            }).start()
        }
    }

    // ------------------------------------------------------------------ xử lý số điện thoại

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun normalize(raw: String): String? = Phone.normalize(raw)

    /** Tìm số từ app khác: xong thì gỡ lớp che. Vị trí đã lưu: chờ bản đồ căn giữa xong mới hiện. */
    private fun handleTextFromApp(raw: String) {
        try {
            handleText(raw)
        } finally {
            val saved = selected != null && unsavedPage.visibility != View.VISIBLE
            if (saved) map.postDelayed({ setSearching(false) }, 700) else setSearching(false)
        }
    }

    private fun handleText(raw: String) {
        if (raw.trim() == "#") {
            showNoPhonePage()
            return
        }
        val phone = normalize(raw)
        if (phone == null) {
            toast("Không tìm thấy số điện thoại hợp lệ")
            return
        }
        etPhone.setText(phone)
        // Nhớ số vừa tìm (dù đã lưu vị trí hay chưa) để mở lại app trong ngày thì điền lại; tìm số khác thì thay bằng số đó
        try {
            getSharedPreferences("last_search", MODE_PRIVATE).edit()
                .putString("phone", phone).putString("day", today()).apply()
        } catch (e: Exception) {
        }
        val p = db.getPlace(phone)
        if (p != null) {
            // Đã giao hôm nay thì chỉ hiện lại vị trí, không đưa trở lại chuyến đi
            if (!db.isDelivered(phone, today()) && db.markVisit(phone, today())) invalidateRoute()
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

    /** Gõ # rồi bấm Tìm: trang trắng chỉ có nút Lưu vị trí và nút Đóng (không số điện thoại, có thể kèm ảnh). */
    private fun showNoPhonePage() {
        noPhoneMode = true
        unsavedPhone = null
        unsavedTitle.visibility = View.GONE
        tvUnsavedNum.visibility = View.GONE
        tvUnsavedName.visibility = View.GONE
        callRow.visibility = View.GONE
        btnUnsavedHistory.visibility = View.GONE
        btnUnsavedSms.visibility = View.GONE
        btnUnsavedClose.visibility = View.VISIBLE
        topPanel.visibility = View.GONE
        btnZoom.visibility = View.GONE
        infoRow.visibility = View.GONE
        unsavedPage.visibility = View.VISIBLE
    }

    private fun showUnsavedPage(phone: String) {
        noPhoneMode = false
        unsavedTitle.visibility = View.VISIBLE
        tvUnsavedNum.visibility = View.VISIBLE
        callRow.visibility = View.VISIBLE
        btnUnsavedHistory.visibility = View.VISIBLE
        btnUnsavedSms.visibility = View.VISIBLE
        btnUnsavedClose.visibility = View.VISIBLE
        unsavedPhone = phone
        tvUnsavedNum.text = phone
        val savedName = CallerName.deviceName(this, phone)
        tvUnsavedName.text = savedName ?: ""
        tvUnsavedName.visibility = if (savedName != null) View.VISIBLE else View.GONE
        topPanel.visibility = View.GONE
        btnZoom.visibility = View.GONE
        infoRow.visibility = View.GONE
        unsavedPage.visibility = View.VISIBLE
        refreshCallButtons()
        // Làm nóng GPS ngay để lúc bấm Lưu vị trí đã có sẵn điểm
        if (hasPerm()) { watch.start(); getLocation { } }
        if (!Sims.hasPermission(this) && !askedPhoneState) {
            askedPhoneState = true
            phoneStatePermLauncher.launch(Manifest.permission.READ_PHONE_STATE)
        }
    }

    /** Máy hai SIM: hai nút Gọi SIM 1 / Gọi SIM 2 cạnh nhau; máy một SIM: một nút Gọi. */
    private fun refreshCallButtons() {
        if (!::callRow.isInitialized) return
        callRow.removeAllViews()
        val sims = Sims.accounts(this)
        if (sims.size >= 2) {
            sims.take(2).forEachIndexed { i, h ->
                val lp = LinearLayout.LayoutParams(0, dp(64), 1f)
                if (i == 0) lp.rightMargin = dp(7) else lp.leftMargin = dp(7)
                callRow.addView(callButton("Gọi SIM ${i + 1}", h), lp)
            }
        } else {
            callRow.addView(
                callButton("Gọi", null),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64))
            )
        }
    }

    private fun callButton(label: String, h: PhoneAccountHandle?): Button {
        val b = Button(this)
        b.text = label
        b.textSize = 18f
        b.isAllCaps = false
        b.setTextColor(Color.WHITE)
        b.setBackgroundColor(Color.parseColor("#2E7D32"))
        b.setOnClickListener {
            val n = unsavedPhone
            hideUnsavedPage()
            if (n != null) callNumber(n, h)
        }
        return b
    }

    private fun hideUnsavedPage() {
        unsavedPage.visibility = View.GONE
        topPanel.visibility = View.VISIBLE
        btnZoom.visibility = View.VISIBLE
        infoRow.visibility = View.VISIBLE
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (photoViewer.visibility == View.VISIBLE) {
            hidePhotoViewer()
        } else if (photoPage.visibility == View.VISIBLE) {
            closeCapturePage(keepPhoto = false)
        } else if (unsavedPage.visibility == View.VISIBLE) {
            hideUnsavedPage()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun startSaveFlow(phone: String, retry: Boolean = true) {
        getPreciseLocation { loc ->
            if (loc == null) {
                if (preciseCancelled) return@getPreciseLocation
                // Lần đầu GPS chưa kịp bắt: tự dò lại một lần nữa thay vì bắt bấm lưu lại
                if (retry) startSaveFlow(phone, false)
                else toast("Chưa lấy được vị trí. Hãy bật GPS rồi thử lại.")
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

    private fun photoFiles(p: Place): List<File> {
        val dir = File(filesDir, "photos")
        return p.photos.map { File(dir, it) }.filter { it.exists() }
    }

    /** File ảnh mới cho một lần chụp thêm (tên luôn khác nhau). */
    private fun newPhotoFile(phone: String): File {
        val dir = File(filesDir, "photos")
        dir.mkdirs()
        return File(dir, "${phone}_${System.currentTimeMillis()}.jpg")
    }

    /** Ô ảnh hiện ảnh đầu tiên, góc dưới ghi số ảnh đã có. */
    private fun updatePlacePhoto(p: Place) {
        photoBox.visibility = View.VISIBLE
        val files = photoFiles(p)
        val bmp = files.firstOrNull()?.let { loadPhoto(it, 500) }
        if (bmp != null) {
            ivPhoto.setImageBitmap(bmp)
            ivPhoto.visibility = View.VISIBLE
            tvNoPhoto.visibility = View.GONE
            tvPhotoCount.text = "${files.size}/$MAX_PHOTOS"
            tvPhotoCount.visibility = View.VISIBLE
        } else {
            ivPhoto.setImageDrawable(null)
            ivPhoto.visibility = View.GONE
            tvNoPhoto.visibility = View.VISIBLE
            tvPhotoCount.visibility = View.GONE
        }
    }

    /** Bấm vào ô ảnh: có ảnh thì xem, chưa có thì mở trang chụp. */
    private fun onPhotoBoxClick() {
        if (photoPage.visibility == View.VISIBLE) {
            closeCapturePage(keepPhoto = false)
            return
        }
        val p = selected ?: return
        if (photoFiles(p).isEmpty()) openCapturePage(p) else openViewer(p)
    }

    // ---- xem ảnh toàn màn hình

    private fun openViewer(p: Place) {
        viewerPhone = p.phone
        viewerFiles = photoFiles(p)
        if (viewerFiles.isEmpty()) return
        photoViewer.visibility = View.VISIBLE
        showViewerAt(0)
    }

    private fun showViewerAt(i: Int) {
        if (viewerFiles.isEmpty()) return
        viewerIndex = i.coerceIn(0, viewerFiles.size - 1)
        ivFull.setImageBitmap(loadPhoto(viewerFiles[viewerIndex], 1400))
        tvViewCount.text = "${viewerIndex + 1}/${viewerFiles.size}"
        btnPrevPhoto.visibility = if (viewerIndex > 0) View.VISIBLE else View.GONE
        btnNextPhoto.visibility = if (viewerIndex < viewerFiles.size - 1) View.VISIBLE else View.GONE
        btnAddPhoto.visibility = if (viewerFiles.size < MAX_PHOTOS) View.VISIBLE else View.GONE
    }

    private fun confirmDeleteViewerPhoto() {
        if (viewerFiles.getOrNull(viewerIndex) == null) return
        TrackedBuilder(this)
            .setTitle("Xoá ảnh này?")
            .setMessage("Ảnh sẽ bị xoá khỏi máy. Không khôi phục được.")
            .setPositiveButton("Xoá") { _, _ -> deleteViewerPhoto() }
            .setNegativeButton("Hủy", null)
            .show()
    }

    /** Xoá ảnh đang xem của vị trí; còn ảnh thì xem ảnh kế, hết ảnh thì đóng màn hình xem. */
    private fun deleteViewerPhoto() {
        val phone = viewerPhone ?: return
        val file = viewerFiles.getOrNull(viewerIndex) ?: return
        val p = db.getPlace(phone)
        if (p != null) {
            val remaining = p.photos.filter { it != file.name }
            db.setPhoto(phone, remaining.joinToString(",").ifEmpty { null })
        }
        thumbCache.remove(file.path)
        file.delete()
        val updated = db.getPlace(phone)
        if (updated != null && selected?.phone == phone) {
            selected = updated
            updatePlacePhoto(updated)
        }
        viewerFiles = updated?.let { photoFiles(it) } ?: emptyList()
        if (viewerFiles.isEmpty()) {
            hidePhotoViewer()
            toast("Đã xoá ảnh")
        } else {
            showViewerAt(viewerIndex)
            toast("Đã xoá ảnh")
        }
    }

    private fun hidePhotoViewer() {
        photoViewer.visibility = View.GONE
        ivFull.setImageDrawable(null)
        viewerFiles = emptyList()
    }

    // ---- trang chụp ảnh (thêm ảnh cho vị trí đã lưu, tối đa MAX_PHOTOS)

    private fun openCapturePage(p: Place) {
        val count = photoFiles(p).size
        if (count >= MAX_PHOTOS) {
            toast("Mỗi vị trí chỉ lưu tối đa $MAX_PHOTOS ảnh")
            return
        }
        captureFor = p.phone
        captureFile = newPhotoFile(p.phone)
        photoTaken = false
        shooting = false
        ivCapture.setImageDrawable(null)
        ivCapture.visibility = View.GONE
        btnSavePhoto.isEnabled = false
        btnShutter.isEnabled = true
        btnShutter.text = "📷 Chụp"
        tvPhotoTitle.text = "Chụp ảnh cho ${p.name} ($count/$MAX_PHOTOS) · bấm lại ô 📷 để hủy"
        // Chừa thanh dưới (ô 📷, Chỉ đường...) để vẫn bấm được trong lúc chụp
        (photoPage.layoutParams as FrameLayout.LayoutParams).bottomMargin = bottomPanel.height
        photoPage.requestLayout()
        photoPage.visibility = View.VISIBLE
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            bindPageCamera()
        } else {
            pageCamPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun bindPageCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                if (photoPage.visibility != View.VISIBLE) return@addListener
                val provider = future.get()
                camProvider = provider
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(previewView.surfaceProvider)
                val cap = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setTargetRotation(previewView.display?.rotation ?: android.view.Surface.ROTATION_0)
                    .build()
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, cap)
                imageCap = cap
            } catch (e: Exception) {
                toast("Không mở được camera: ${e.message}")
                closeCapturePage(keepPhoto = false)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    /** Nút chụp: lần 1 chụp, lần 2 (Chụp lại) quay về xem trước. */
    private fun onShutter() {
        val f = captureFile ?: return
        if (shooting) return
        if (photoTaken) {
            f.delete()
            photoTaken = false
            ivCapture.setImageDrawable(null)
            ivCapture.visibility = View.GONE
            btnSavePhoto.isEnabled = false
            btnShutter.text = "📷 Chụp"
            return
        }
        val cap = imageCap
        if (cap == null) {
            toast("Camera chưa sẵn sàng")
            return
        }
        shooting = true
        btnShutter.isEnabled = false
        f.parentFile?.mkdirs()
        cap.takePicture(
            ImageCapture.OutputFileOptions.Builder(f).build(),
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                    shooting = false
                    btnShutter.isEnabled = true
                    // Trang đã bị hủy trong lúc đang chụp thì bỏ ảnh này
                    if (captureFile != f || photoPage.visibility != View.VISIBLE) {
                        f.delete()
                        return
                    }
                    val bmp = loadPhoto(f, 1200)
                    if (bmp == null) {
                        toast("Không đọc được ảnh vừa chụp, hãy chụp lại")
                        return
                    }
                    ivCapture.setImageBitmap(bmp)
                    ivCapture.visibility = View.VISIBLE
                    photoTaken = true
                    btnSavePhoto.isEnabled = true
                    btnShutter.text = "🔄 Chụp lại"
                }

                override fun onError(e: ImageCaptureException) {
                    shooting = false
                    btnShutter.isEnabled = true
                    toast("Chụp lỗi: ${e.message}")
                }
            }
        )
    }

    /** Đang mở trang chụp thì hủy chụp (bấm lại ô 📷, bấm Chỉ đường...). */
    private fun cancelCaptureIfOpen() {
        if (photoPage.visibility == View.VISIBLE) closeCapturePage(keepPhoto = false)
    }

    private fun closeCapturePage(keepPhoto: Boolean) {
        if (!keepPhoto) captureFile?.delete()
        captureFile = null
        captureFor = null
        photoTaken = false
        imageCap = null
        try { camProvider?.unbindAll() } catch (e: Exception) {}
        ivCapture.setImageDrawable(null)
        ivCapture.visibility = View.GONE
        photoPage.visibility = View.GONE
    }

    private fun saveCapturedPhoto() {
        val phone = captureFor ?: return
        val f = captureFile ?: return
        if (!photoTaken || !f.exists()) {
            toast("Chưa có ảnh, hãy chụp trước")
            return
        }
        val names = db.getPlace(phone)?.photos ?: emptyList()
        if (names.size >= MAX_PHOTOS) {
            toast("Mỗi vị trí chỉ lưu tối đa $MAX_PHOTOS ảnh")
            closeCapturePage(keepPhoto = false)
            return
        }
        val all = names + f.name
        val joined = all.joinToString(",")
        db.setPhoto(phone, joined)
        val cur = selected
        if (cur != null && cur.phone == phone) {
            val np = cur.copy(photo = joined)
            selected = np
            updatePlacePhoto(np)
        }
        closeCapturePage(keepPhoto = true)
        toast("Đã lưu ảnh (${all.size}/$MAX_PHOTOS)")
    }

    // ------------------------------------------------------------------ quét mã vận đơn

    private fun scanOptions(): ScanOptions {
        // Ảnh cục hàng được chụp tự động ngay sau lần quét 1, lưu vào file này
        trackPhoto?.delete()
        val dir = File(filesDir, "photos")
        dir.mkdirs()
        val f = File(dir, "pack_${trackPhone ?: "x"}_${System.currentTimeMillis()}.jpg")
        trackPhoto = f
        return ScanOptions()
            .setPrompt(trackName ?: "")
            .setBeepEnabled(false)
            .setOrientationLocked(true)
            .setCaptureActivity(ContinuousScanActivity::class.java)
            .addExtra(ContinuousScanActivity.EXTRA_PHOTO_PATH, f.absolutePath)
    }

    private fun launchScan() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            scanLauncher.launch(scanOptions())
        } else {
            cameraPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun findScanOptions(): ScanOptions = ScanOptions()
        .setPrompt("Quét mã để tìm vị trí giao")
        .setBeepEnabled(false)
        .setOrientationLocked(true)
        .setCaptureActivity(ContinuousScanActivity::class.java)
        .addExtra(ContinuousScanActivity.EXTRA_SINGLE, true)

    private fun launchFindScan() {
        cancelCaptureIfOpen()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            findScanLauncher.launch(findScanOptions())
        } else {
            findPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun onFindScanned(code: String) {
        val phones = db.phonesByCode(code)
        if (phones.isEmpty()) {
            toast("Mã $code chưa gắn vào vị trí nào")
            return
        }
        if (phones.size > 1) {
            val places = phones.mapNotNull { db.getPlace(it) }
            if (places.size > 1) {
                pickPlace("Mã $code gắn với ${places.size} vị trí", places)
                return
            }
        }
        handleText(phones[0])
    }

    /** Nút Đã giao đi theo thanh gạt "Chức năng mã đơn" trong Cài đặt. */
    private fun deliverFeaturesOn(): Boolean = orderFeaturesOn()


    private fun orderFeaturesOn(): Boolean =
        getSharedPreferences("settings", MODE_PRIVATE).getBoolean("order_features", false)

    // ---- chia sẻ / nhập dữ liệu (vị trí + số điện thoại + hình ảnh)

    private val contactsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) {
            val phone = r.data?.getStringExtra(ContactsActivity.EXTRA_PHONE) ?: return@registerForActivityResult
            val p = db.getPlace(phone) ?: return@registerForActivityResult
            cancelCaptureIfOpen()
            showPlace(p)
        }
    }

    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importData(uri)
    }

    /** Gói tất cả vị trí + số điện thoại + ảnh thành một file rồi mở bảng chia sẻ (Zalo, Messenger, Drive...). */
    private fun shareData() {
        if (db.allPlaces().isEmpty()) {
            toast("Chưa có vị trí nào để chia sẻ")
            return
        }
        toast("Đang đóng gói dữ liệu…")
        io.execute {
            try {
                val f = DataShare.export(this, db)
                runOnUiThread {
                    if (f == null) {
                        toast("Chưa có vị trí nào để chia sẻ")
                        return@runOnUiThread
                    }
                    val uri = FileProvider.getUriForFile(this, "com.vitriso.app.files", f)
                    val send = Intent(Intent.ACTION_SEND)
                    send.type = "application/zip"
                    send.putExtra(Intent.EXTRA_STREAM, uri)
                    send.putExtra(Intent.EXTRA_SUBJECT, "Dữ liệu vị trí")
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    startActivity(Intent.createChooser(send, "Chia sẻ dữ liệu"))
                }
            } catch (e: Exception) {
                runOnUiThread { toast("Không đóng gói được dữ liệu: ${e.message}") }
            }
        }
    }

    /** Chọn file dữ liệu do người khác chia sẻ để nhập vào máy. */
    private fun pickImportFile() {
        try {
            importLauncher.launch(arrayOf("*/*"))
        } catch (e: Exception) {
            toast("Không mở được bộ chọn file")
        }
    }

    private fun importData(uri: Uri) {
        toast("Đang nhập dữ liệu…")
        io.execute {
            try {
                val r = DataShare.import(this, db, uri)
                runOnUiThread {
                    refreshMap()
                    updateInfo()
                    val sb = StringBuilder()
                    sb.append("• Vị trí mới thêm: ${r.added}\n")
                    sb.append("• Vị trí đã có, bổ sung ảnh: ${r.updated}\n")
                    sb.append("• Vị trí đã có, không có gì mới: ${r.unchanged}\n")
                    sb.append("• Ảnh mới chép vào máy: ${r.photos}")
                    if (r.skipped > 0) sb.append("\n• Dòng lỗi bỏ qua: ${r.skipped}")
                    TrackedBuilder(this)
                        .setTitle("Đã nhập dữ liệu")
                        .setMessage(sb.toString())
                        .setPositiveButton("Đóng", null)
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    TrackedBuilder(this)
                        .setTitle("Không nhập được")
                        .setMessage(e.message ?: "File không hợp lệ")
                        .setPositiveButton("Đóng", null)
                        .show()
                }
            }
        }
    }

    /** Xin hệ thống đừng tạm dừng app khi tắt màn hình, để đồng bộ nền chạy ổn định (chỉ hỏi một lần). */
    private fun askIgnoreBatteryOptimizations() {
        try {
            if (Build.VERSION.SDK_INT < 23) return
            val pm = getSystemService(POWER_SERVICE) as android.os.PowerManager
            if (pm.isIgnoringBatteryOptimizations(packageName)) return
            val sp = getSharedPreferences("settings", MODE_PRIVATE)
            if (sp.getBoolean("asked_battery", false)) return
            sp.edit().putBoolean("asked_battery", true).apply()
            startActivity(
                Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(android.net.Uri.parse("package:$packageName"))
            )
        } catch (_: Exception) {
        }
    }

    /** Đồng bộ vị trí đã lưu (số, tên, tọa độ, ảnh) giữa các app dùng chung một mã. */
    private fun showSyncDialog() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), dp(8))
        val hint = TextView(this)
        hint.text = if (sync.isMain) "Máy chính: Mã đồng bộ cố định, các máy phụ (vitridonhang2, cùng Wi-Fi) tự gửi vị trí sang đây, chạy nền; xóa ở máy nào chỉ xóa ở máy đó." else "Máy phụ: Mã đồng bộ cố định, vị trí lưu ở đây tự gửi sang máy chính (cùng Wi-Fi), chạy nền, không cần mở app."
        hint.textSize = 12f
        hint.setTextColor(Color.GRAY)
        box.addView(hint)
        val et = android.widget.EditText(this)
        et.hint = "Mã đồng bộ (tối thiểu 4 ký tự)"
        et.setSingleLine()
        et.setText(sync.code)
        et.isEnabled = false // mã cố định, không cho đổi
        box.addView(et)
        val st = TextView(this)
        st.textSize = 13f
        st.setPadding(0, dp(10), 0, 0)
        st.text = if (sync.enabled()) sync.statusText() else "Chưa bật đồng bộ"
        box.addView(st)
        val upd = object : Runnable {
            override fun run() {
                st.text = if (sync.enabled()) sync.statusText() else "Chưa bật đồng bộ"
                st.postDelayed(this, 1500)
            }
        }
        st.postDelayed(upd, 1500)
        val d = TrackedBuilder(this)
            .setTitle("Đồng bộ")
            .setView(box)
            .setPositiveButton("Đồng bộ ngay", null)
            .setNegativeButton("Đóng", null)
            .create()
        d.setOnDismissListener { st.removeCallbacks(upd) }
        d.show()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            sync.restart()
            sync.syncNow()
            SyncService.ensure(applicationContext)
            askIgnoreBatteryOptimizations()
            st.text = "Đang đồng bộ…"
        }
    }

    /** Cài đặt (bánh răng): cập nhật app + thanh gạt hiện/ẩn các nút mã đơn ở trang chính. */
    private fun showSettings() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), dp(8))
        var dlg: AlertDialog? = null
        val upd = TextView(this)
        upd.text = "⬆ Cập nhật ứng dụng"
        upd.textSize = 16f
        upd.setTextColor(Color.RED)
        upd.setPadding(0, dp(12), 0, dp(12))
        upd.setOnClickListener { dlg?.dismiss(); checkUpdate() }
        box.addView(upd)
        val sw = android.widget.Switch(this)
        sw.text = "Chức năng mã đơn"
        sw.textSize = 16f
        sw.isChecked = orderFeaturesOn()
        sw.setPadding(0, dp(8), 0, 0)
        sw.setOnCheckedChangeListener { _, checked ->
            getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("order_features", checked).apply()
            applyOrderFeatures()
        }
        box.addView(sw)
        val cap = TextView(this)
        cap.text = "Liên kết mã đơn và hình ảnh đơn hàng vào địa điểm (trong ngày): bật để hiện các nút Quét mã, Danh sách mã, Tìm bằng mã ở trang chính; tắt để ẩn."
        cap.textSize = 11f
        cap.setTextColor(Color.GRAY)
        cap.setPadding(0, 0, 0, dp(2))
        box.addView(cap)

        val share = TextView(this)
        share.text = "📤 Chia sẻ dữ liệu (vị trí + số điện thoại + hình ảnh)"
        share.textSize = 16f
        share.setPadding(0, dp(14), 0, dp(6))
        share.setOnClickListener { dlg?.dismiss(); shareData() }
        box.addView(share)

        val imp = TextView(this)
        imp.text = "📥 Nhập dữ liệu từ file được chia sẻ"
        imp.textSize = 16f
        imp.setPadding(0, dp(8), 0, dp(6))
        imp.setOnClickListener { dlg?.dismiss(); pickImportFile() }
        box.addView(imp)

        val syncRow = TextView(this)
        syncRow.text = "🔄 Đồng bộ giữa các app (Wi-Fi + internet)"
        syncRow.textSize = 16f
        syncRow.setPadding(0, dp(8), 0, dp(6))
        syncRow.setOnClickListener { dlg?.dismiss(); showSyncDialog() }
        // Ẩn mục Đồng bộ khỏi Cài đặt (đồng bộ nền vẫn tự chạy); muốn hiện lại thì đổi GONE thành VISIBLE
        syncRow.visibility = View.GONE
        box.addView(syncRow)

        // Nút tải bản đồ đã ẩn sau khi tải xong: muốn tải thêm khu vực khác thì bấm ở đây
        if (btnSaveMap.visibility != View.VISIBLE) {
            val dl = TextView(this)
            dl.text = "💾 Tải thêm bản đồ khu vực quanh giữa màn hình"
            dl.textSize = 16f
            dl.setPadding(0, dp(14), 0, dp(6))
            dl.setOnClickListener { dlg?.dismiss(); saveMapOffline() }
            box.addView(dl)
        }


        // Chỉ hiện khi hôm nay đang có chuyến đi
        if (db.todayPlaces(today()).isNotEmpty()) {
            val del = Button(this)
            del.text = "Xoá chuyến đi"
            del.isAllCaps = false
            del.setOnClickListener { dlg?.dismiss(); deleteTrip() }
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(12)
            box.addView(del, lp)
        }
        // Dưới cùng: mở trang Danh bạ (các số + địa điểm đã lưu)
        val contacts = Button(this)
        contacts.text = "📒 Danh bạ"
        contacts.isAllCaps = false
        contacts.setOnClickListener {
            dlg?.dismiss()
            contactsLauncher.launch(Intent(this, ContactsActivity::class.java))
        }
        val clp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        clp.topMargin = dp(12)
        box.addView(contacts, clp)
        // Dưới cùng nữa: Danh bạ cũ (sao lưu / chép lại danh bạ máy)
        val oldContacts = Button(this)
        oldContacts.text = "📓 Danh bạ cũ"
        oldContacts.isAllCaps = false
        oldContacts.setOnClickListener {
            dlg?.dismiss()
            startActivity(Intent(this, OldContactsActivity::class.java))
        }
        val olp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        olp.topMargin = dp(8)
        box.addView(oldContacts, olp)
        dlg = TrackedBuilder(this)
            .setTitle("Cài đặt")
            .setView(box)
            .setNegativeButton("Đóng", null)
            .show()
    }

    private val needPlaceMsg = "Hãy chọn một địa điểm trước (nhập số hoặc bấm trên bản đồ)"

    /** Hiện/ẩn hàng nút mã đơn ở trang chính theo thanh gạt trong Cài đặt. */
    private fun applyOrderFeatures() {
        rowOrder.visibility = if (orderFeaturesOn()) View.VISIBLE else View.GONE
    }

    private fun startTracking() {
        cancelCaptureIfOpen()
        val p = selected ?: return
        // Đang dở lượt quét của đúng vị trí này thì quét tiếp lần 2
        if (trackPhone == p.phone && trackCode != null) {
            launchScan()
            return
        }
        resetTrack(keepPhoto = false)
        trackPhone = p.phone
        trackName = p.name
        launchScan()
    }

    /** Màn quét đã tự quét đủ 2 lần cùng một mã (ảnh cục hàng chụp lúc quét lần 1): lưu luôn. */
    private fun onScanned(code: String) {
        val phone = trackPhone ?: return
        if (db.hasTracking(phone, code)) {
            toast("Mã $code đã lưu cho vị trí này")
            resetTrack(keepPhoto = false)
            return
        }
        saveTracking(phone, code)
    }

    /** Sau khi xác nhận đúng mã (quét đủ 2 lần) thì chụp ảnh cục hàng, rồi lưu mã. */
    private fun takePackPhoto(phone: String) {
        val dir = File(filesDir, "photos")
        dir.mkdirs()
        val f = File(dir, "pack_${phone}_${System.currentTimeMillis()}.jpg")
        trackPhoto = f
        try {
            packPhotoLauncher.launch(f)
        } catch (e: Exception) {
            onPackPhoto(false)
        }
    }

    private fun onPackPhoto(ok: Boolean) {
        val f = trackPhoto
        if (!ok || f == null || !f.exists()) {
            f?.delete()
            trackPhoto = null
            toast("Chưa có ảnh cục hàng")
        }
        val phone = trackPhone
        val code = trackCode
        if (phone != null && code != null) saveTracking(phone, code)
    }

    private fun saveTracking(phone: String, code: String) {
        if (db.hasTracking(phone, code)) {
            toast("Mã này đã lưu cho vị trí này")
            resetTrack(keepPhoto = false)
            return
        }
        val photo = trackPhoto?.takeIf { it.exists() }?.name
        db.insertTracking(phone, code, photo, System.currentTimeMillis())
        resetTrack(keepPhoto = true)
        toast("Đã lưu mã $code")
        updateTrackButton()
    }

    private fun resetTrack(keepPhoto: Boolean) {
        if (!keepPhoto) trackPhoto?.delete()
        trackPhone = null
        trackCode = null
        trackPhoto = null
        trackName = null
    }

    private fun updateTrackButton() {
        val p = selected ?: return
        btnTrackList.text = "📋 Mã (${db.trackingOf(p.phone).size})"
    }

    private fun showTrackingList() {
        val p = selected ?: return
        val items = db.trackingOf(p.phone)
        if (items.isEmpty()) {
            toast("Chưa có mã nào cho vị trí này")
            return
        }
        val fmt = SimpleDateFormat("dd/MM HH:mm", Locale.US)
        val labels = items.map { "${it.code}  ·  ${fmt.format(Date(it.created))}" }.toTypedArray()
        TrackedBuilder(this)
            .setTitle("Mã vận đơn (${items.size})")
            .setItems(labels) { _, which -> showTrackingDetail(items[which]) }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun showTrackingDetail(t: Tracking) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val tv = TextView(this)
        tv.text = t.code
        tv.textSize = 18f
        tv.setTextColor(Color.BLACK)
        tv.setTextIsSelectable(true)
        box.addView(tv)
        val bmp = t.photo?.let { File(File(filesDir, "photos"), it) }?.takeIf { it.exists() }
            ?.let { loadPhoto(it, 900) }
        if (bmp != null) {
            val iv = ImageView(this)
            iv.scaleType = ImageView.ScaleType.FIT_CENTER
            iv.setImageBitmap(bmp)
            box.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260)))
        }
        TrackedBuilder(this)
            .setView(box)
            .setPositiveButton("Đóng", null)
            .show()
    }

    // ------------------------------------------------------------------ cập nhật ứng dụng

    private fun installedVersion(): Int {
        val name = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) {
            null
        }
        return name?.let { Updater.parseVersion(it) } ?: 0
    }

    private fun checkUpdate() {
        toast("Đang kiểm tra bản mới...")
        io.execute {
            val latest = Updater.fetchLatest()
            runOnUiThread {
                if (latest == null) {
                    TrackedBuilder(this)
                        .setTitle("Cập nhật")
                        .setMessage("Không kiểm tra được bản mới. Kiểm tra mạng rồi thử lại.")
                        .setPositiveButton("Đóng", null)
                        .show()
                    return@runOnUiThread
                }
                val cur = installedVersion()
                if (latest.version > cur) {
                    showUpdateAvailable(latest.version, cur)
                } else {
                    TrackedBuilder(this)
                        .setTitle("Cập nhật")
                        .setMessage("Bạn đang dùng bản mới nhất (1.0.$cur).")
                        .setPositiveButton("Đóng", null)
                        .show()
                }
            }
        }
    }

    private fun showUpdateAvailable(newVersion: Int, curVersion: Int) {
        TrackedBuilder(this)
            .setTitle("Có bản mới 1.0.$newVersion")
            .setMessage("Bạn đang dùng 1.0.$curVersion. Cập nhật ngay? Dữ liệu vị trí và ảnh sẽ được giữ nguyên.")
            .setPositiveButton("Cập nhật") { _, _ -> startUpdate() }
            .setNegativeButton("Để sau", null)
            .show()
    }

    private fun startUpdate() {
        val msg = TextView(this)
        msg.text = "Đang tải bản mới..."
        msg.textSize = 16f
        msg.setPadding(dp(24), dp(16), dp(24), dp(16))
        val dlg = TrackedBuilder(this)
            .setTitle("Cập nhật")
            .setView(msg)
            .setCancelable(false)
            .show()
        io.execute {
            val dir = File(cacheDir, "update")
            dir.mkdirs()
            val file = File(dir, "ViTriSo.apk")
            val ok = Updater.download(file) { pct ->
                runOnUiThread { msg.text = "Đang tải bản mới... $pct%" }
            }
            runOnUiThread {
                dlg.dismiss()
                if (ok) installApk(file) else toast("Tải thất bại. Kiểm tra mạng rồi thử lại.")
            }
        }
    }

    /** Mở trình cài đặt của hệ thống để cài đè lên bản đang dùng. */
    private fun installApk(file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            toast("Hãy cho phép Trợ lý GHN cài ứng dụng, rồi bấm Cập nhật lại")
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, "com.vitriso.app.files", file)
            val i = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(i)
        } catch (e: Exception) {
            toast("Không mở được trình cài đặt: ${e.message}")
        }
    }

    private fun askNameAndSave(phone: String, loc: Location, prefillName: String = "", keepFile: Boolean = false) {
        saveDlgPhone = phone
        saveDlgLat = loc.latitude
        saveDlgLng = loc.longitude
        saveDlgName = prefillName
        val et = EditText(this)
        et.setText(prefillName)
        et.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { saveDlgName = s?.toString() ?: "" }
        })
        et.hint = "Tên vị trí (vd: Tiệm tạp hóa Bà Sáu)"
        et.setSingleLine(true)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(et)

        val file = photoFile(phone)
        if (!keepFile) file.delete()
        savePhotoFile = file
        val iv = ImageView(this)
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        iv.visibility = View.GONE
        savePhotoView = iv
        if (keepFile && file.exists()) {
            iv.setImageBitmap(loadPhoto(file, 600))
            iv.visibility = View.VISIBLE
        }
        val bPhoto = Button(this)
        bPhoto.text = "📷 Chụp ảnh"
        bPhoto.isAllCaps = false
        bPhoto.setOnClickListener {
            try {
                takePhotoLauncher.launch(file)
            } catch (e: Exception) {
                toast("Không mở được camera")
            }
        }
        box.addView(bPhoto)
        box.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(180)))

        TrackedBuilder(this)
            .setTitle(if (Phone.isNoPhone(phone)) "Lưu vị trí (không có số)" else "Lưu vị trí cho $phone")
            .setView(box)
            .setPositiveButton("Lưu") { _, _ ->
                saveDlgPhone = null
                val name = et.text.toString().trim().ifEmpty { Phone.defaultName(phone) }
                val photo = if (file.exists()) file.name else null
                val p = Place(phone, name, loc.latitude, loc.longitude, photo)
                if (db.insertPlace(p)) {
                    if (!Phone.isNoPhone(phone)) saveToContacts(name, phone)
                    db.markVisit(phone, today())
                    invalidateRoute()
                    showPlace(p)
                } else {
                    toast("Số này đã được lưu trước đó")
                    db.getPlace(phone)?.let { showPlace(it) }
                }
            }
            .setNegativeButton("Hủy") { _, _ -> saveDlgPhone = null; file.delete() }
            .setOnCancelListener { saveDlgPhone = null; file.delete() }
            .show()
    }

    // ------------------------------------------------------------------ hiển thị địa điểm

    private fun fmtDist(m: Double): String =
        if (m < 1000) "${m.toInt()} m" else String.format(Locale.US, "%.1f km", m / 1000.0)

    private fun showPlace(p: Place, zoom: Double = zoomLevelFor(PIN_ZOOM_X), moveMap: Boolean = true) {
        selected = p
        if (moveMap) map.mapOrientation = 0f
        updatePlacePhoto(p)
        dirLine = null
        dirInfo = null
        rowPlace.visibility = View.VISIBLE
        btnEdit.visibility = View.VISIBLE
        btnDirections.visibility = View.VISIBLE
        updateTrackButton()
        if (moveMap) zoomToPlace(p)
        updateInfo()
        refreshMap()
    }

    /** Chọn một vị trí: phóng to hết cỡ (100x) và đặt vị trí ở chính giữa vùng nhìn bản đồ (giữa thanh trên và bảng dưới). */
    private fun zoomToPlace(p: Place) {
        map.controller.setZoom(map.maxZoomLevel)
        fun center() {
            val w = map.width
            val h = map.height
            if (w == 0 || h == 0) return
            val visTop = topPanel.height
            val visBottom = if (bottomPanel.height > 0 && bottomPanel.top > visTop) bottomPanel.top else h
            val cy = (visTop + visBottom) / 2
            val proj = map.projection
            val pt = proj.toPixels(GeoPoint(p.lat, p.lng), null)
            val c = proj.fromPixels(pt.x, pt.y + (h / 2 - cy))
            map.controller.setCenter(c)
        }
        center()
        // Bảng dưới đổi chiều cao sau khi cập nhật thông tin: căn lại lần nữa
        map.postDelayed({ if (selected?.phone == p.phone) center() }, 200)
        map.postDelayed({ if (selected?.phone == p.phone) center() }, 600)
    }

    /** Mỗi lần có vị trí mới: cập nhật khoảng cách và tự chọn điểm đã lưu nếu vừa vào vùng gần nó. */
    private fun onWatchFix(loc: Location) {
        rawFix = loc
        if (loc.hasAccuracy() && loc.accuracy > 40f) return
        curLoc = loc
        updateInfo()
        val last = lastDrawn
        if (last == null || last.distanceTo(loc) > 15f) {
            lastDrawn = loc
            refreshMap()
        }
        maybeRerouteFromHere()
    }

    /** Đã đi xa điểm xuất phát của chuyến (từ 30 m): tính lại chuyến từ vị trí mới để điểm 0 và số kế tiếp đúng. */
    private fun maybeRerouteFromHere() {
        if (routeOrder == null) return
        val s0 = lastStart ?: return
        val cur = curLoc ?: return
        if (Geo.haversine(s0.lat, s0.lng, cur.latitude, cur.longitude) >= 30.0) {
            fastRecompute("")
        }
    }

    private fun legKey(a: LL, b: LL) = "${a.lat},${a.lng}>${b.lat},${b.lng}"

    /**
     * Đường thật cho cả chuyến, tính theo từng chặng. Chặng giữa hai điểm đã có thì dùng lại,
     * chỉ tải chặng mới. Gọi ở luồng nền. pts[0] = điểm xuất phát, tiếp theo là các điểm giao,
     * điểm cuối (nếu có) là điểm kết thúc cố định. Có pts.size - 1 chặng; chặng 0 (từ vị trí đứng) không lưu tạm.
     */
    private fun fetchLegs(pts: List<LL>): List<RouteResult?> {
        val n = pts.size - 1
        val legs = arrayOfNulls<RouteResult>(maxOf(n, 0))
        for (i in 1 until n) legs[i] = legCache[legKey(pts[i], pts[i + 1])]
        // Chặng ngắn (trong 15 m) đã xác định là đi thẳng dọc đường: đi bộ nối thẳng (được đi ngược chiều)
        for (i in 0 until n) {
            val h = Geo.haversine(pts[i], pts[i + 1])
            if (h <= WALK_METERS && walkPairs.contains(legKey(pts[i], pts[i + 1]))) {
                legs[i] = RouteResult(listOf(pts[i], pts[i + 1]), h, h / 1.3)
            }
        }
        var i = 0
        while (i < n) {
            if (legs[i] != null) { i++; continue }
            var j = i
            while (j + 1 < n && legs[j + 1] == null) j++
            val got = Roads.legs(pts.subList(i, j + 2))
            for (k in got.indices) {
                legs[i + k] = got[k]
                val r = got[k]
                if (i + k >= 1 && r != null) {
                    if (legCache.size > 3000) legCache.clear()
                    legCache[legKey(pts[i + k], pts[i + k + 1])] = r
                }
            }
            i = j + 1
        }
        // Lối tắt qua hẻm nhỏ (kiểu xe đạp) cho những chặng mà đường xe máy vòng quá xa
        for (i in 0 until n) {
            val key = legKey(pts[i], pts[i + 1])
            if (!bikeShort.contains(key) || walkPairs.contains(key)) continue
            val r = bikeLegCache[key] ?: Roads.routeBike(pts[i], pts[i + 1])?.also { bikeLegCache[key] = it }
            val cur = legs[i]
            if (r != null && (cur == null || r.meters < cur.meters)) legs[i] = r
        }
        return legs.toList()
    }

    /** Ghép các chặng thành một đường; chặng không có đường thật thì nối thẳng riêng chặng đó. */
    private fun assemble(pts: List<LL>, legs: List<RouteResult?>): MultiRoute {
        val out = ArrayList<LL>()
        var meters = 0.0
        var ok = 0
        for (i in legs.indices) {
            val r = legs[i]
            if (r != null && r.points.isNotEmpty()) {
                out.addAll(r.points)
                meters += r.meters
                ok++
            } else {
                if (out.isEmpty()) out.add(pts[i])
                out.add(pts[i + 1])
                meters += Geo.haversine(pts[i], pts[i + 1])
            }
        }
        return MultiRoute(out, meters, ok, legs.size)
    }

    private fun legMeters(pts: List<LL>, legs: List<RouteResult?>): List<Double> =
        legs.indices.map { i -> legs[i]?.meters ?: (Geo.haversine(pts[i], pts[i + 1]) * 1.3) }

    /**
     * Giao một điểm (hoặc đi xa điểm xuất phát): GIỮ NGUYÊN thứ tự các điểm còn lại, chỉ bỏ điểm đã giao
     * và đánh số lại 1, 2, 3... theo đúng thứ tự cũ (a b c d, giao a thì còn b c d = 1 2 3).
     * Không tính lại thứ tự ngắn nhất. Tuyến là VÒNG: đi qua các điểm còn lại rồi về điểm kết thúc cố định.
     * Đường nối theo đường thật; chặng cũ dùng lại ngay, chỉ tải chặng từ vị trí hiện tại tới điểm kế tiếp.
     */
    private fun fastRecompute(removedPhone: String) {
        val todayList = db.todayPlaces(today())
        val ordered = savedRoute(todayList).filter { it.phone != removedPhone }
        val end = savedEnd()
        val cur = curLoc
        val start: LL? = if (cur != null) LL(cur.latitude, cur.longitude) else lastStart
        if (ordered.isEmpty() && todayList.isEmpty()) {
            // Đã giao hết: nếu còn điểm kết thúc thì chỉ đường về đó; tới nơi (trong 30 m) thì kết thúc chuyến
            if (end != null && start != null && Geo.haversine(start, end) >= 30.0) {
                setNumbers(emptyList())
                saveOrder(emptyList())
                val pts = listOf(start, end)
                lastStart = start
                routeOrder = emptyList()
                routeLegs = legMeters(pts, listOf(null))
                routeLine = listOf(start, end)
                routeTotal = routeLegs!![0]
                routeByRoad = false
                routePartial = false
                dirLine = null
                dirInfo = null
                val mySeq = ++routeSeq
                updateInfo()
                refreshMap()
                io.execute {
                    val res = fetchLegs(pts)
                    val mr = assemble(pts, res)
                    val lm = legMeters(pts, res)
                    runOnUiThread {
                        if (mySeq != routeSeq) return@runOnUiThread
                        routeLegs = lm
                        routeLine = mr.points
                        routeTotal = mr.meters
                        routeByRoad = mr.legs > 0 && mr.roadLegs == mr.legs
                        routePartial = mr.roadLegs in 1 until mr.legs
                        updateInfo()
                        refreshMap()
                    }
                }
                return
            }
            routeSeq++
            routeLine = null
            routeOrder = null
            routeLegs = null
            saveOrder(emptyList())
            routePrefs().edit().remove("num_" + today()).remove("end_" + today()).apply()
            refreshMap()
            updateInfo()
            return
        }
        val hasNewStop = todayList.any { t -> ordered.none { it.phone == t.phone } }
        if (hasNewStop || start == null) {
            computeRoute()
            return
        }
        // Số thứ tự gán một lần lúc tạo chuyến đi: giao xong điểm nào thì chỉ số của điểm đó biến mất, các số khác giữ nguyên
        if (removedPhone.isNotEmpty()) saveNumbers(savedNumbers().filterKeys { it != removedPhone })
        saveOrder(ordered.map { it.phone })

        val pts = ArrayList<LL>()
        pts.add(start)
        ordered.forEach { pts.add(LL(it.lat, it.lng)) }
        if (end != null) pts.add(end)
        // Hiện ngay: chặng nào đã có đường thật thì dùng lại, chặng chưa có (từ vị trí hiện tại) tạm nối thẳng
        val cached: List<RouteResult?> = (0 until pts.size - 1).map { i ->
            if (i >= 1) legCache[legKey(pts[i], pts[i + 1])] else null
        }
        val quick = assemble(pts, cached)
        val legs = legMeters(pts, cached)
        lastStart = start
        routeOrder = ordered
        routeLegs = legs
        routeLine = quick.points
        routeTotal = quick.meters
        routeByRoad = quick.legs > 0 && quick.roadLegs == quick.legs
        routePartial = quick.roadLegs in 1 until quick.legs
        dirLine = null
        dirInfo = null
        val mySeq = ++routeSeq
        updateInfo()
        refreshMap()
        io.execute {
            val res = fetchLegs(pts)
            val mr = assemble(pts, res)
            val lm = legMeters(pts, res)
            runOnUiThread {
                if (mySeq != routeSeq) return@runOnUiThread
                routeLegs = lm
                routeLine = mr.points
                routeTotal = mr.meters
                routeByRoad = mr.legs > 0 && mr.roadLegs == mr.legs
                routePartial = mr.roadLegs in 1 until mr.legs
                updateInfo()
                refreshMap()
            }
        }
    }

    private fun invalidateRoute() {
        routeOrder = null
        routeLegs = null
        routeLine = null
        updateDeliverNext()
    }

    // Chấm đánh số được vẽ một lần rồi dùng lại, không vẽ lại mỗi lần làm mới bản đồ
    private val dotCache = HashMap<String, Bitmap>()

    private fun dot(color: Int, label: String): Bitmap =
        dotCache.getOrPut("$color|$label") { dotBuild(color, label) }

    private fun dotBuild(color: Int, label: String): Bitmap {
        val s = dp(34)
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.WHITE
        c.drawCircle(s / 2f, s / 2f, s / 2f, p)
        p.color = color
        c.drawCircle(s / 2f, s / 2f, s / 2f - dp(3), p)
        if (label.isNotEmpty()) {
            p.color = if (color == yellow) Color.parseColor("#212121") else Color.WHITE
            p.textSize = dp(15).toFloat()
            p.textAlign = Paint.Align.CENTER
            p.isFakeBoldText = true
            val y = s / 2f - (p.descent() + p.ascent()) / 2f
            c.drawText(label, s / 2f, y, p)
        }
        return bmp
    }

    private fun updateInfo() {
        val ssb = SpannableStringBuilder()
        fun add(text: String, color: Int? = null) {
            val start = ssb.length
            ssb.append(text)
            if (color != null) {
                ssb.setSpan(ForegroundColorSpan(color), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        val p = selected
        val newTitle = if (p != null) "📍 ${p.name}" else ""
        if (tvTitle.text.toString() != newTitle) (tvTitle.parent as? View)?.scrollTo(0, 0)
        tvTitle.text = newTitle
        tvPhone.text = if (p != null) (if (Phone.isNoPhone(p.phone)) "Không có số điện thoại" else "☎ ${p.phone}") else ""
        phoneRow.visibility = if (p != null) View.VISIBLE else View.GONE
        nameRowView.visibility = if (p != null) View.VISIBLE else View.GONE
        if (p != null) {
            val l = curLoc
            if (l != null) {
                val d = Geo.haversine(l.latitude, l.longitude, p.lat, p.lng)
                add("Cách bạn ${fmtDist(d)} (đường chim bay)\n", Color.parseColor("#F9A825"))
            } else {
                add("Chưa có vị trí hiện tại của bạn\n")
            }
            dirInfo?.let { add("$it\n") }
        }
        val order = routeOrder
        val legs = routeLegs
        if (order != null && legs != null) {
            val loop = savedEnd() != null
            add((if (p != null) "\n" else "") + "🔴 " + (if (loop) "Tuyến vòng ngắn nhất hôm nay: " else "Tuyến ngắn nhất hôm nay: ") + fmtDist(routeTotal) +
                (when {
                    routeByRoad -> " (theo đường)"
                    routePartial -> " (một phần chim bay)"
                    else -> " (chim bay)"
                }) + "\n")
            val numsInfo = savedNumbers()
            order.forEachIndexed { i, pl ->
                add("${numsInfo[pl.phone] ?: (i + 1)}. ${pl.name}${if (Phone.isNoPhone(pl.phone)) "" else " (${pl.phone})"} +${fmtDist(legs[i])}\n")
            }
            // Chặng cuối của tuyến vòng: về điểm kết thúc cố định
            if (loop && legs.size > order.size) add("🏁 Về điểm kết thúc +${fmtDist(legs[order.size])}\n")
        }
        tvInfo.text = ssb
        updateDeliverNext()
    }

    /** Điểm sẽ được giao khi bấm nút Đã giao ngoài: điểm đang chọn nếu nằm trong chuyến, không thì điểm kế tiếp. */
    private fun deliverTarget(): Place? {
        val order = routeOrder
        if (order.isNullOrEmpty()) return null
        val sel = selected
        return order.firstOrNull { it.phone == sel?.phone } ?: order.first()
    }

    /** Nút Gọi ở trang bản đồ: nền xanh lá khi đã tạo chuyến đi và đang chọn một địa điểm. */
    private fun updateCallButton() {
        if (!::btnCall.isInitialized) return
        if (routeOrder != null && selected != null) {
            btnCall.setBackgroundColor(green)
            btnCall.setTextColor(Color.WHITE)
        } else {
            callDefaultBg?.constantState?.newDrawable()?.let { btnCall.background = it }
            callDefaultColor?.let { btnCall.setTextColor(it) }
        }
    }

    /** Hiện nút Đã giao ngoài khi đã có chuyến đi; ẩn khi chưa tạo hoặc đã giao hết. */
    private fun updateDeliverNext() {
        updateCallButton()
        if (!::btnDeliverNext.isInitialized) return
        val t = deliverTarget()
        if (t == null) {
            btnDeliverNext.visibility = View.GONE
        } else {
            btnDeliverNext.text = "✔ Đã giao: ${t.name}"
            btnDeliverNext.visibility = View.VISIBLE
        }
    }

    private fun deliverNext() {
        val t = deliverTarget() ?: return
        deliverPlace(t)
    }

    /** Bấm Gọi: mở trang bàn phím đã nhập sẵn số; muốn gọi phải bấm phím gọi trong trang đó. */
    private fun callSelected() {
        val p = selected ?: return
        if (Phone.isNoPhone(p.phone)) {
            toast("Vị trí này không có số điện thoại")
            return
        }
        val i = Intent(this, DialerActivity::class.java)
        i.data = Uri.fromParts("tel", p.phone, null)
        startActivity(i)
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
        TrackedBuilder(this)
            .setTitle("Sửa tên vị trí")
            .setView(box)
            .setPositiveButton("Lưu") { _, _ ->
                val name = et.text.toString().trim().ifEmpty { if (Phone.isNoPhone(p.phone)) p.name else p.phone }
                db.updateName(p.phone, name)
                if (!Phone.isNoPhone(p.phone)) saveToContacts(name, p.phone)
                val np = p.copy(name = name)
                selected = np
                routeOrder = routeOrder?.map { if (it.phone == p.phone) np else it }
                updateInfo()
                refreshMap()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun directions() {
        cancelCaptureIfOpen()
        // Chưa chọn điểm nào thì chỉ đường tới điểm kế tiếp của chuyến (số 1)
        val p = selected ?: routeOrder?.firstOrNull()?.also { showPlace(it, moveMap = false) }
        if (p == null) {
            toast("Chọn một vị trí, hoặc tạo chuyến đi trước")
            return
        }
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
                val rr = Roads.route(listOf(LL(loc.latitude, loc.longitude), LL(p.lat, p.lng)))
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

    private fun fmtTime(sec: Double): String {
        val min = (sec / 60).toInt()
        return if (min < 60) "$min phút" else "${min / 60} giờ ${min % 60} phút"
    }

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
        // Đổi độ phóng nhưng giữ nguyên vùng bản đồ đang xem, không nhảy về vị trí khác
        val c = map.mapCenter
        val center = GeoPoint(c.latitude, c.longitude)
        map.controller.setZoom(baseZoom + Math.log(f) / Math.log(2.0))
        map.controller.setCenter(center)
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
        val dlg = TrackedBuilder(this)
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
        for (x in listOf(1.0, 5.0, 10.0, 25.0, 50.0, 100.0)) {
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

    /** Vẽ một cụm: thu gọn thì là một chấm có số lượng; mở ra thì các vị trí xếp vòng tròn, nối dây về điểm giữa. */
    /** Các điểm chụm cùng một chỗ luôn tách ra thành vòng quanh một số tím ở giữa (không cần bấm). */
    private fun drawCluster(g: List<Mk>) {
        val cLat = g.map { it.p.lat }.average()
        val cLng = g.map { it.p.lng }.average()
        val center = GeoPoint(cLat, cLng)
        val sorted = g.sortedWith(compareBy({ it.label.toIntOrNull() ?: Int.MAX_VALUE }, { it.p.name }))
        val n = sorted.size
        val rPx = Math.max(dp(52).toDouble(), dp(40) * n / (2 * Math.PI))
        val metersPerPx = 40075016.686 * Math.cos(Math.toRadians(cLat)) / (256.0 * Math.pow(2.0, map.zoomLevelDouble))
        val rM = rPx * metersPerPx
        val dLat = rM / 111320.0
        val dLng = rM / (111320.0 * Math.cos(Math.toRadians(cLat)))
        val spots = sorted.mapIndexed { i, mk ->
            val a = -Math.PI / 2 + 2 * Math.PI * i / n
            mk to GeoPoint(cLat + dLat * Math.sin(a), cLng + dLng * Math.cos(a))
        }
        for ((_, pos) in spots) {
            val pl = Polyline()
            pl.setPoints(listOf(center, pos))
            pl.outlinePaint.color = purple
            pl.outlinePaint.strokeWidth = dp(2).toFloat()
            map.overlays.add(pl)
        }
        addClusterMarker(center)
        for ((mk, pos) in spots) addMarker(pos, mk.color, mk.label, mk.p)
    }

    private val triangleCache = HashMap<Int, Bitmap>()

    /** Tam giác đều nhỏ (có viền trắng) đánh dấu chỗ các điểm chụm nhau; không có số để khỏi nhầm với số thứ tự. */
    private fun triangleIcon(color: Int): Bitmap = triangleCache.getOrPut(color) {
        val s = dp(18)
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val side = s * 0.8f
        val h = side * 0.866f
        val top = (s - h) / 2f
        val bottom = top + h
        val path = android.graphics.Path()
        path.moveTo(s / 2f, top)
        path.lineTo(s / 2f - side / 2f, bottom)
        path.lineTo(s / 2f + side / 2f, bottom)
        path.close()
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = color
        }
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.color = Color.WHITE
            strokeWidth = dp(2).toFloat()
            strokeJoin = Paint.Join.ROUND
        }
        c.drawPath(path, fill)
        c.drawPath(path, edge)
        bmp
    }

    private fun addClusterMarker(pos: GeoPoint) {
        val m = Marker(map)
        m.position = pos
        m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        m.icon = BitmapDrawable(resources, triangleIcon(purple))
        m.setOnMarkerClickListener { _, _ ->
            // Bấm số tím: phóng tới 100x vào đúng chỗ để thấy rõ từng điểm
            map.controller.setZoom(map.maxZoomLevel)
            map.controller.setCenter(pos)
            true
        }
        map.overlays.add(m)
    }

    /** Điểm gần nhất trên đường [line] so với [p] và khoảng cách tới đó (mét). Tính phẳng cho nhanh. */
    private fun nearestOnLine(line: List<LL>, p: LL): Pair<LL, Double>? {
        if (line.size < 2) return null
        val my = 111320.0
        val mx = my * Math.cos(Math.toRadians(p.lat))
        var bestT = 0.0
        var bestI = -1
        var bd2 = Double.MAX_VALUE
        for (i in 0 until line.size - 1) {
            val a = line[i]
            val b = line[i + 1]
            val ax = (a.lng - p.lng) * mx
            val ay = (a.lat - p.lat) * my
            val dx = (b.lng - a.lng) * mx
            val dy = (b.lat - a.lat) * my
            val len2 = dx * dx + dy * dy
            val t = (if (len2 > 0.0) -(ax * dx + ay * dy) / len2 else 0.0).coerceIn(0.0, 1.0)
            val ex = ax + dx * t
            val ey = ay + dy * t
            val dd = ex * ex + ey * ey
            if (dd < bd2) {
                bd2 = dd
                bestI = i
                bestT = t
            }
        }
        if (bestI < 0) return null
        val a = line[bestI]
        val b = line[bestI + 1]
        return LL(a.lat + (b.lat - a.lat) * bestT, a.lng + (b.lng - a.lng) * bestT) to Math.sqrt(bd2)
    }

    // Đường nối nét đứt từ điểm lệch tới tuyến: chỉ tính lại khi tuyến/thứ tự đổi, không tính mỗi lần vẽ bản đồ
    private var spurSrcLine: List<LL>? = null
    private var spurSrcOrder: List<Place>? = null
    private var spurSegs: List<Pair<GeoPoint, GeoPoint>> = emptyList()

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
        // Điểm nằm lệch khỏi đường: nối nét đứt từ điểm tới chỗ gần nhất trên tuyến để thấy rõ xe rẽ vào đó
        routeLine?.let { line ->
            val order = routeOrder
            if (line !== spurSrcLine || order !== spurSrcOrder) {
                spurSrcLine = line
                spurSrcOrder = order
                val segs = ArrayList<Pair<GeoPoint, GeoPoint>>()
                order?.forEach { stop ->
                    val near = nearestOnLine(line, LL(stop.lat, stop.lng))
                    if (near != null && near.second > 8.0) {
                        segs.add(GeoPoint(stop.lat, stop.lng) to GeoPoint(near.first.lat, near.first.lng))
                    }
                }
                spurSegs = segs
            }
            for (sg in spurSegs) {
                val spur = Polyline()
                spur.setPoints(listOf(sg.first, sg.second))
                spur.outlinePaint.color = red
                spur.outlinePaint.strokeWidth = dp(3).toFloat()
                spur.outlinePaint.pathEffect = DashPathEffect(floatArrayOf(dp(6).toFloat(), dp(5).toFloat()), 0f)
                map.overlays.add(spur)
            }
        }
        dirLine?.let { pts ->
            val pl = Polyline()
            pl.setPoints(pts.map { GeoPoint(it.lat, it.lng) })
            pl.outlinePaint.color = purple
            pl.outlinePaint.strokeWidth = dp(4).toFloat()
            map.overlays.add(pl)
        }
        val todayList = db.todayPlaces(today())
        val nums = savedNumbers()
        val route = todayList.filter { nums.containsKey(it.phone) }
        val hasTrip = routeOrder != null
        val nextPhone = routeOrder?.firstOrNull()?.phone
        val items = ArrayList<Mk>()
        for (p in todayList) {
            val num = nums[p.phone]
            // Có chuyến đi: điểm kế tiếp (số 1) xanh lá, các điểm còn lại vàng. Chưa có chuyến: giữ màu cũ.
            items.add(
                if (num != null) Mk(p, if (hasTrip) (if (p.phone == nextPhone) green else yellow) else blue, num.toString())
                else Mk(p, orange, "")
            )
        }
        selected?.let { s ->
            if (todayList.none { it.phone == s.phone }) items.add(Mk(s, Color.GRAY, ""))
        }
        // Gom các vị trí nằm sát nhau (cùng một chỗ)
        val groups = ArrayList<MutableList<Mk>>()
        for (it in items) {
            val g = groups.firstOrNull { grp ->
                Geo.haversine(it.p.lat, it.p.lng, grp[0].p.lat, grp[0].p.lng) <= CLUSTER_METERS
            }
            if (g != null) g.add(it) else groups.add(mutableListOf(it))
        }
        hasClusters = groups.any { it.size > 1 }
        for (g in groups) {
            if (g.size == 1) {
                addMarker(GeoPoint(g[0].p.lat, g[0].p.lng), g[0].color, g[0].label, g[0].p)
            } else {
                drawCluster(g)
            }
        }
        // Điểm kết thúc cố định của tuyến vòng (nơi tạo chuyến): màu vàng, không đổi theo vị trí đứng
        if (hasTrip) {
            savedEnd()?.let { e -> addMarker(GeoPoint(e.lat, e.lng), yellow, "🏁", null) }
        }
        // Vị trí hiện tại (số 0): đỏ khi có chuyến đi
        curLoc?.let { l ->
            addMarker(GeoPoint(l.latitude, l.longitude), if (hasTrip) red else green, if (route.isNotEmpty()) "0" else "", null)
        }
        map.invalidate()
    }

    // ------------------------------------------------------------------ các nút

    /** Mở app tin nhắn: số đã điền sẵn, nội dung soạn sẵn (nút Nội dung ở bàn phím) được dán vào ô soạn. */
    private fun sendSmsTo(num: String) {
        val body = getSharedPreferences(NoteActivity.PREFS, MODE_PRIVATE).getString(NoteActivity.KEY, "") ?: ""
        try {
            val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(num)))
            i.putExtra("sms_body", body)
            startActivity(i)
        } catch (e: Exception) {
            toast("Không mở được app tin nhắn")
        }
    }

    private fun callNumber(num: String, h: PhoneAccountHandle? = null) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            placeCall(num, h)
        } else {
            pendingCall = num
            pendingCallHandle = h
            callPermLauncher.launch(Manifest.permission.CALL_PHONE)
        }
    }

    /** Gọi thẳng qua hệ thống (không đi vòng lại chính app này dù đã đặt mặc định). */
    @SuppressLint("MissingPermission")
    private fun placeCall(num: String, h: PhoneAccountHandle? = null) {
        try {
            val i = Intent(Intent.ACTION_CALL, Uri.parse("tel:$num"))
            if (h != null) i.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, h)
            startActivity(i)
            CallHolder.closeAppSoon(this)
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
            if (isDefaultForTel()) {
                toast("Đã đặt làm app gọi mặc định")
            } else {
                askOpenDefaultAppsSettings()
            }
        }

    /** Hộp đặt mặc định không đặt được (bị hủy, hoặc máy không hiện hộp): mời mở cài đặt để chọn tay. */
    private fun askOpenDefaultAppsSettings() {
        TrackedBuilder(this)
            .setTitle("Chưa đặt được")
            .setMessage(
                "Máy chưa đặt Trợ lý GHN làm app gọi mặc định. Bạn có thể đặt bằng tay: " +
                    "mở Ứng dụng mặc định > Ứng dụng điện thoại, rồi chọn Trợ lý GHN."
            )
            .setPositiveButton("Mở cài đặt") { _, _ -> openDefaultAppsSettings() }
            .setNegativeButton("Để sau", null)
            .show()
    }

    private fun openDefaultAppsSettings() {
        for (i in listOf(
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )) {
            try {
                startActivity(i)
                return
            } catch (e: Exception) {
            }
        }
        toast("Không mở được cài đặt")
    }

    private val notifLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { requestPhonePermsThenRole() }

    private val phonePermsLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { requestDialerRole() }

    /** Xin đủ quyền điện thoại trước khi mở hộp đặt mặc định: thiếu quyền thì máy có thể không coi app là app gọi. */
    private fun requestPhonePermsThenRole() {
        val need = listOf(
            Manifest.permission.CALL_PHONE,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_CALL_LOG
        ).filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (need.isEmpty()) requestDialerRole() else phonePermsLauncher.launch(need.toTypedArray())
    }

    private fun setAsDefault() {
        TrackedBuilder(this)
            .setTitle("Đặt làm app gọi mặc định")
            .setMessage(
                "Trợ lý GHN sẽ nhận và hiển thị mọi cuộc gọi đến và đi (nghe, từ chối, kết thúc, " +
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
                    requestPhonePermsThenRole()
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
            askOpenDefaultAppsSettings()
        }
    }

    private fun showAll() {
        cancelCaptureIfOpen()
        // Chỉ các vị trí đã check trong ngày hôm nay: còn trong chuyến + đã giao (✔)
        val day = today()
        val inTrip = db.todayPlaces(day)
        val done = db.deliveredPlaces(day).filter { d -> inTrip.none { it.phone == d.phone } }
        val l = inTrip + done
        if (l.isEmpty()) {
            toast("Hôm nay chưa check vị trí nào")
            return
        }
        pickPlace(
            "Tất cả (${inTrip.size}/${l.size})", l, savedNumbers(),
            done.map { it.phone }.toSet()
        ) { showAll() }
    }

    private class RowHolder(val tv: TextView, val box: FrameLayout, val iv: ImageView, val cam: TextView) {
        var place: Place? = null
        var wantPath: String? = null
    }


    private val thumbCache = android.util.LruCache<String, Bitmap>(80)
    private val thumbExec = Executors.newSingleThreadExecutor()

    /**
     * Danh sách vị trí: mỗi dòng có ô ảnh bên phải (ảnh đầu tiên, hoặc 📷 nếu chưa có ảnh).
     * [nums]: số thứ tự trong chuyến đi hôm nay (theo số điện thoại), hiện đầu dòng nếu có.
     */
    private fun pickPlace(
        title: String,
        unsorted: List<Place>,
        nums: Map<String, Int> = emptyMap(),
        doneSet: Set<String> = emptySet(),
        onDeleted: (() -> Unit)? = null
    ) {
        // Luôn xếp đúng số thứ tự 1, 2, 3...; điểm chưa có số nằm cuối, giữ thứ tự cũ
        val list = unsorted.sortedBy { nums[it.phone] ?: Int.MAX_VALUE }
        lateinit var dlg: AlertDialog
        val adapter = object : BaseAdapter() {
            override fun getCount(): Int = list.size
            override fun getItem(position: Int): Any = list[position]
            override fun getItemId(position: Int): Long = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val p = list[position]
                val h: RowHolder
                val row: View
                if (convertView == null) {
                    val r = LinearLayout(this@MainActivity)
                    r.orientation = LinearLayout.HORIZONTAL
                    r.gravity = Gravity.CENTER_VERTICAL
                    r.setPadding(dp(16), dp(8), dp(12), dp(8))
                    val tv = TextView(this@MainActivity)
                    tv.textSize = 16f
                    tv.setTextColor(Color.BLACK)
                    r.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    val box = FrameLayout(this@MainActivity)
                    box.setBackgroundColor(Color.parseColor("#EEEEEE"))
                    val iv = ImageView(this@MainActivity)
                    iv.scaleType = ImageView.ScaleType.CENTER_CROP
                    box.addView(iv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    val cam = TextView(this@MainActivity)
                    cam.text = "📷"
                    cam.textSize = 22f
                    cam.gravity = Gravity.CENTER
                    box.addView(cam, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                    r.addView(box, LinearLayout.LayoutParams(dp(56), dp(56)))
                    h = RowHolder(tv, box, iv, cam)
                    box.setOnClickListener {
                        val pl = h.place ?: return@setOnClickListener
                        dlg.dismiss()
                        showPlace(pl)
                        if (photoFiles(pl).isEmpty()) openCapturePage(pl) else openViewer(pl)
                    }
                    r.tag = h
                    row = r
                } else {
                    row = convertView
                    h = convertView.tag as RowHolder
                }
                h.place = p
                val num = nums[p.phone]
                h.tv.text = (if (num != null) "$num. " else if (p.phone in doneSet) "✔ " else "") + "${p.name} – ${p.phone}"
                // Ảnh nhỏ: lấy từ cache hoặc đọc ở luồng nền, không đọc file trên luồng giao diện
                val first = p.photos.firstOrNull()
                val path = first?.let { File(File(filesDir, "photos"), it).path }
                val cached = path?.let { thumbCache.get(it) }
                if (cached != null) {
                    h.iv.setImageBitmap(cached); h.iv.visibility = View.VISIBLE; h.cam.visibility = View.GONE
                } else {
                    h.iv.setImageDrawable(null); h.iv.visibility = View.GONE; h.cam.visibility = View.VISIBLE
                    if (path != null) {
                        h.wantPath = path
                        thumbExec.execute {
                            val f = File(path)
                            val bmp = if (f.exists()) loadPhoto(f, 200) else null
                            if (bmp != null) thumbCache.put(path, bmp)
                            runOnUiThread {
                                if (bmp != null && h.wantPath == path) {
                                    h.iv.setImageBitmap(bmp); h.iv.visibility = View.VISIBLE; h.cam.visibility = View.GONE
                                }
                            }
                        }
                    }
                }
                if (path == null) h.wantPath = null
                return row
            }
        }
        val lv = ListView(this)
        lv.adapter = adapter
        lv.setOnItemClickListener { _, _, which, _ ->
            val pl = list[which]
            dlg.dismiss()
            showPlace(pl)
        }
        dlg = TrackedBuilder(this)
            .setTitle(title)
            .setView(lv)
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun confirmDeletePlace(p: Place, after: () -> Unit) {
        TrackedBuilder(this)
            .setTitle("Xoá vị trí?")
            .setMessage("${p.name}${if (Phone.isNoPhone(p.phone)) "" else " – ${p.phone}"}\n\nẢnh và mã vận đơn của vị trí này cũng sẽ bị xoá. Không khôi phục được.")
            .setPositiveButton("Xoá") { _, _ ->
                deletePlace(p)
                after()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    /** Xoá hẳn một vị trí khỏi máy, bỏ khỏi chuyến đi hôm nay và xoá ảnh của vị trí. */
    private fun deletePlace(p: Place) {
        val dir = File(filesDir, "photos")
        db.deletePlace(p.phone).forEach { name ->
            val f = File(dir, name)
            thumbCache.remove(f.path)
            f.delete()
        }
        // Bỏ khỏi thứ tự và số thứ tự của chuyến hôm nay (các số còn lại giữ nguyên)
        saveOrder(savedPhones().filter { it != p.phone })
        val nums = savedNumbers().filterKeys { it != p.phone }
        routePrefs().edit()
            .putString("num_" + today(), nums.entries.joinToString("\n") { "${it.key}=${it.value}" })
            .apply()
        if (selected?.phone == p.phone) clearSelection()
        routeSeq++
        invalidateRoute()
        lastTable = null
        lastStops = emptyList()
        lastStart = null
        refreshMap()
        updateInfo()
        toast("Đã xoá ${p.name}")
    }

    // ------------------------------------------------------------------ tạo chuyến đi

    private fun routePrefs() = getSharedPreferences("route", MODE_PRIVATE)

    /** Xóa khóa order_/num_ của các ngày cũ để SharedPreferences không phình mãi. */
    private fun pruneOldRoutePrefs() {
        val sp = routePrefs()
        val t = today()
        val old = sp.all.keys.filter {
            (it.startsWith("order_") && it != "order_$t") || (it.startsWith("num_") && it != "num_$t") ||
                (it.startsWith("end_") && it != "end_$t")
        }
        if (old.isNotEmpty()) sp.edit().apply { old.forEach { remove(it) } }.apply()
    }

    /** Điểm kết thúc cố định của chuyến hôm nay (chính là vị trí lúc tạo chuyến); null nếu chưa có chuyến vòng. */
    private fun savedEnd(): LL? {
        val s = routePrefs().getString("end_" + today(), "") ?: ""
        val k = s.indexOf(',')
        if (k <= 0) return null
        val la = s.substring(0, k).toDoubleOrNull() ?: return null
        val ln = s.substring(k + 1).toDoubleOrNull() ?: return null
        return LL(la, ln)
    }

    private fun saveEnd(p: LL) {
        routePrefs().edit().putString("end_" + today(), "${p.lat},${p.lng}").apply()
    }

    /** Thứ tự các số của chuyến đi hôm nay, lưu lại để tạo lại chuyến không bị đổi thứ tự. */
    private fun savedPhones(): List<String> =
        routePrefs().getString("order_" + today(), "")!!.split("\n").filter { it.isNotBlank() }

    private fun saveOrder(phones: List<String>) {
        routePrefs().edit().putString("order_" + today(), phones.joinToString("\n")).apply()
    }

    /** Số thứ tự của từng điểm trong chuyến hôm nay (1 = điểm đi tiếp theo gần nhất). */
    private fun savedNumbers(): Map<String, Int> {
        val out = LinkedHashMap<String, Int>()
        routePrefs().getString("num_" + today(), "")!!.split("\n").forEach { line ->
            val k = line.indexOf('=')
            if (k > 0) line.substring(k + 1).toIntOrNull()?.let { out[line.substring(0, k)] = it }
        }
        return out
    }

    private fun saveNumbers(nums: Map<String, Int>) {
        routePrefs().edit()
            .putString("num_" + today(), nums.entries.joinToString("\n") { "${it.key}=${it.value}" })
            .apply()
    }

    /** Đánh số thứ tự 1, 2, 3... theo thứ tự đi lúc tạo chuyến đi (chỉ gọi khi tạo chuyến). */
    private fun setNumbers(phonesInOrder: List<String>) {
        routePrefs().edit()
            .putString("num_" + today(), phonesInOrder.withIndex().joinToString("\n") { "${it.value}=${it.index + 1}" })
            .apply()
    }

    /** Các điểm còn lại của chuyến hôm nay, đúng thứ tự đã định. */
    private fun savedRoute(todayList: List<Place>): List<Place> =
        savedPhones().mapNotNull { ph -> todayList.firstOrNull { it.phone == ph } }

    /** Đã giao xong một điểm: bỏ khỏi chuyến hôm nay, các điểm còn lại giữ nguyên thứ tự. */
    private fun deliverSelected() {
        val p = selected ?: return
        deliverPlace(p)
    }

    private fun deliverPlace(p: Place) {
        if (!db.isMarked(p.phone, today()) && db.isDelivered(p.phone, today())) {
            // Đã giao rồi mà muốn giao lại: đưa vào lại chuyến hôm nay
            db.unmarkDelivered(p.phone, today())
            db.markVisit(p.phone, today())
            invalidateRoute()
            showPlace(p, moveMap = false)
            toast("Đã đưa lại vào chuyến hôm nay. Bấm Tạo chuyến đi để tính lại.")
            return
        }
        TrackedBuilder(this)
            .setTitle("Đã giao xong?")
            .setMessage("Bỏ \"${p.name}\" khỏi chuyến đi hôm nay. Các điểm còn lại giữ nguyên thứ tự.")
            .setPositiveButton("Đã giao") { _, _ ->
                db.unmarkVisit(p.phone, today())
                db.markDelivered(p.phone, today(), System.currentTimeMillis())
                saveOrder(savedPhones().filter { it != p.phone })
                if (selected?.phone == p.phone) clearSelection()
                if (db.todayPlaces(today()).isEmpty()) {
                    toast("Đã giao hết các điểm hôm nay")
                }
                // Bỏ điểm đã giao, giữ nguyên thứ tự các điểm còn lại, đánh số lại, nối theo đường thật
                fastRecompute(p.phone)
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    /** Ẩn vị trí đang chọn (sau khi giao xong): bỏ khỏi bản đồ và bảng thông tin. */
    private fun clearSelection() {
        selected = null
        dirLine = null
        dirInfo = null
        rowPlace.visibility = View.GONE
        btnEdit.visibility = View.GONE
        phoneRow.visibility = View.GONE
        photoBox.visibility = View.GONE
    }


    /** Xoá chuyến đi hôm nay: bỏ hết điểm khỏi chuyến (không tính là đã giao), xoá đường và số thứ tự. */
    private fun deleteTrip() {
        val list = db.todayPlaces(today())
        if (list.isEmpty() && savedEnd() == null) {
            toast("Hôm nay chưa có chuyến đi")
            return
        }
        TrackedBuilder(this)
            .setTitle("Xoá chuyến đi?")
            .setMessage("Bỏ ${list.size} điểm khỏi chuyến đi hôm nay. Các vị trí vẫn được lưu trong máy.")
            .setPositiveButton("Xoá") { _, _ ->
                list.forEach { db.unmarkVisit(it.phone, today()) }
                saveOrder(emptyList())
                routePrefs().edit().remove("num_" + today()).remove("end_" + today()).apply()
                routeSeq++
                invalidateRoute()
                lastTable = null
                lastStops = emptyList()
                lastStart = null
                clearSelection()
                refreshMap()
                updateInfo()
                toast("Đã xoá chuyến đi")
            }
            .setNegativeButton("Hủy", null)
            .show()
    }



    /**
     * Tạo chuyến đi: tính thứ tự NGẮN NHẤT đi qua tất cả điểm hôm nay, xuất phát từ vị trí hiện tại
     * và VỀ ĐIỂM KẾT THÚC CỐ ĐỊNH (vị trí lúc tạo chuyến, không đổi theo vị trí đứng) - tuyến vòng.
     * (theo đường đi thật nếu có mạng, không thì theo đường chim bay).
     */
    /**
     * Bật/tắt chế độ "đang tạo chuyến đi": ẩn địa danh đang chọn và bảng thông tin dưới bản đồ,
     * hiện vòng xoay cùng dòng "Đang tạo chuyến đi…"; tắt thì trả bảng thông tin lại.
     */
    private fun setTripBuilding(on: Boolean) {
        tripBuilding = on
        if (on) {
            clearSelection()
            updateInfo()
            bottomPanel.visibility = View.GONE
            tripOverlay.visibility = View.VISIBLE
            tripOverlay.bringToFront()
        } else {
            tripOverlay.visibility = View.GONE
            bottomPanel.visibility = if (fullMap) View.GONE else View.VISIBLE
        }
        fitMapAbovePanel()
        placeFullMapButton()
    }

    /** Đang tìm số điện thoại từ app khác: che vị trí đang xem trước đó, hiện vòng xoay cho tới khi kết quả mới sẵn sàng. */
    private fun setSearching(on: Boolean) {
        if (on == searching) return
        searching = on
        if (on) {
            clearSelection()
            updateInfo()
            bottomPanel.visibility = View.GONE
            tripLabel.text = "Đang tìm vị trí…"
            tripOverlay.setBackgroundColor(Color.WHITE)
            tripOverlay.visibility = View.VISIBLE
            tripOverlay.bringToFront()
        } else {
            tripOverlay.visibility = View.GONE
            tripOverlay.setBackgroundColor(Color.parseColor("#B3FFFFFF"))
            tripLabel.text = "Đang tạo chuyến đi…"
            bottomPanel.visibility = if (fullMap) View.GONE else View.VISIBLE
        }
        fitMapAbovePanel()
        placeFullMapButton()
    }

    private fun computeRoute() {
        cancelCaptureIfOpen()
        val pts = db.todayPlaces(today())
        if (pts.isEmpty()) {
            toast("Hôm nay chưa đánh dấu vị trí nào")
            return
        }
        setTripBuilding(true)
        tvInfo.text = "Đang lấy vị trí hiện tại…"
        getLocation { loc ->
            if (loc == null) {
                setTripBuilding(false)
                toast("Không lấy được vị trí hiện tại")
                updateInfo()
                return@getLocation
            }
            val startLL = LL(loc.latitude, loc.longitude)
            // Chuyến đang chạy thì giữ nguyên điểm kết thúc cũ; chuyến mới thì lấy vị trí hiện tại làm điểm kết thúc
            val endLL: LL = (if (savedPhones().isNotEmpty()) savedEnd() else null)
                ?: startLL.also { saveEnd(it) }
            tvInfo.text = "Đang tính tuyến vòng ngắn nhất qua ${pts.size} điểm…"
            io.execute {
              try {
                val nodes = ArrayList<LL>()
                nodes.add(startLL)
                pts.forEach { nodes.add(LL(it.lat, it.lng)) }
                nodes.add(endLL)

                val roadMotor = Roads.table(nodes)
                val road = if (roadMotor != null) shortcutMatrix(nodes, roadMotor) else null
                // Cộng thêm đoạn lệch khỏi đường của từng điểm (vào + ra), để điểm nằm sâu trong hẻm/ruộng
                // bị tính đúng chi phí: nó sẽ được xếp vào lúc xe đã nhẹ (cuối tuyến, trên đường về kho)
                val snaps = if (road != null) Roads.snaps(nodes) else null
                // Chỉ tính đoạn lệch khi điểm nằm xa đường (> 15 m); sát đường thì giao luôn khi đi ngang qua
                val sp = snaps?.map { if (it.spur > WALK_METERS) it.spur else 0.0 }
                val last = nodes.size - 1
                val d: Array<DoubleArray> = when {
                    road != null && sp != null -> Array(nodes.size) { i ->
                        DoubleArray(nodes.size) { j ->
                            if (i == j || (i == 0 && j == last) || (i == last && j == 0)) road[i][j]
                            else road[i][j] + sp[i] + sp[j]
                        }
                    }
                    road != null -> road
                    else -> Array(nodes.size) { i ->
                        DoubleArray(nodes.size) { j -> Geo.haversine(nodes[i], nodes[j]) }
                    }
                }
                // Hai điểm sát nhau (trong 15 m) mà đường xe máy nối giữa chúng gần bằng đường thẳng (0.8-1.25 lần):
                // nằm dọc cùng một đường -> đi bộ thẳng, được đi ngược chiều (xét theo chiều ngắn hơn của hai chiều).
                // Đường dài hơn hẳn (phải rẽ vào hẻm) hoặc gần như không tiến dọc đường (hai bên đường) -> vẫn chạy xe.
                walkPairs.clear()
                if (road != null) {
                    val walks = ArrayList<Triple<Int, Int, Double>>()
                    for (i in nodes.indices) for (j in i + 1 until nodes.size) {
                        val h = Geo.haversine(nodes[i], nodes[j])
                        if (h > WALK_METERS) continue
                        val r = minOf(road[i][j], road[j][i])
                        if (h <= 3.0 || (r >= 0.8 * h && r <= 1.25 * h)) walks.add(Triple(i, j, h))
                    }
                    for ((i, j, h) in walks) {
                        d[i][j] = h
                        d[j][i] = h
                        walkPairs.add(legKey(nodes[i], nodes[j]))
                        walkPairs.add(legKey(nodes[j], nodes[i]))
                    }
                }

                // Tính lại toàn bộ thứ tự ngắn nhất từ vị trí hiện tại, kết thúc tại điểm kết thúc; số thứ tự đánh lại 1, 2, 3...
                // Điểm nằm sẵn trên đường đi thì giao ngay lần đầu xe đi ngang qua (không để tới lần đi qua sau)
                val seq: List<Int> = Tsp.pullEarly(d, Tsp.solve(d, true).toList(), d.size - 1)
                val ordered = seq.map { pts[it] }
                setNumbers(ordered.map { it.phone })
                saveOrder(ordered.map { it.phone })

                val legs = ArrayList<Double>()
                var prev = 0
                for (k in seq) {
                    legs.add(d[prev][k + 1])
                    prev = k + 1
                }
                legs.add(d[prev][nodes.size - 1])

                val wp = ArrayList<LL>()
                wp.add(nodes[0])
                ordered.forEach { wp.add(LL(it.lat, it.lng)) }
                wp.add(endLL)
                val mr = assemble(wp, fetchLegs(wp))

                runOnUiThread {
                    routeSeq++
                    lastTable = d
                    lastStops = pts
                    lastStart = startLL
                    lastRoadFlag = road != null
                    routeOrder = ordered
                    routeLegs = legs
                    routeLine = mr.points
                    routeTotal = mr.meters
                    routeByRoad = mr.legs > 0 && mr.roadLegs == mr.legs
                    routePartial = mr.roadLegs in 1 until mr.legs
                    dirLine = null
                    dirInfo = null
                    setTripBuilding(false)
                    // Tạo xong: hiện vị trí số 1 (điểm kế tiếp) thay cho điểm đã chọn trước đó
                    val first = ordered.firstOrNull()
                    if (first != null) showPlace(first, moveMap = false) else {
                        updateInfo()
                        refreshMap()
                    }
                    val all = ArrayList<GeoPoint>()
                    routeLine?.forEach { all.add(GeoPoint(it.lat, it.lng)) }
                    wp.forEach { all.add(GeoPoint(it.lat, it.lng)) }
                    // chờ bảng thông tin dưới dựng lại xong rồi mới căn bản đồ
                    // Tạo xong: đưa vị trí hiện tại về tâm bản đồ đang xem (giữ nguyên mức phóng), tránh bản đồ đang lướt xa
                    map.postDelayed({ centerOnLocation(startLL) }, 250)
                    map.postDelayed({ centerOnLocation(startLL) }, 700)
                }
              } catch (e: Exception) {
                runOnUiThread {
                    setTripBuilding(false)
                    updateInfo()
                    toast("Không tạo được chuyến đi")
                }
              }
            }
        }
    }

    /** Đặt một toạ độ ở chính giữa vùng nhìn thấy của bản đồ (giữa thanh trên và bảng dưới), không đổi mức phóng. */
    private fun centerOnLocation(ll: LL) {
        try {
            map.mapOrientation = 0f
            val w = map.width
            val h = map.height
            if (w == 0 || h == 0) return
            val visTop = topPanel.height
            val visBottom = if (bottomPanel.height > 0 && bottomPanel.top > visTop) bottomPanel.top else h
            val cy = (visTop + visBottom) / 2
            val proj = map.projection
            val pt = proj.toPixels(GeoPoint(ll.lat, ll.lng), null)
            map.controller.setCenter(proj.fromPixels(pt.x, pt.y + (h / 2 - cy)))
        } catch (e: Exception) {
        }
    }

    /**
     * Phóng bản đồ vừa đủ để thấy cả tuyến đường trong vùng nhìn thấy
     * (trừ bảng thông tin phía dưới), chừa lề cho dễ nhìn.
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

    /**
     * Xoay bản đồ để vị trí hiện tại nằm ngay phía dưới (Nam), vị trí cần tới nằm phía trên (Bắc),
     * rồi phóng to hết cỡ mà vẫn thấy cả hai điểm trong vùng nhìn thấy (trừ bảng nút dưới).
     */
    /**
     * Chỉ đường: bản đồ hướng Bắc lên trên (không xoay), phóng vừa đủ để thấy cả vị trí hiện tại (số 0)
     * và điểm đích (số 1, hoặc điểm đang chọn).
     */
    private fun fitCurrentAndTarget(cur: Location, p: Place) {
        try {
            map.mapOrientation = 0f
            val d = Geo.haversine(cur.latitude, cur.longitude, p.lat, p.lng)
            if (d < 3.0) {
                map.controller.setZoom(map.maxZoomLevel)
                map.controller.setCenter(GeoPoint(p.lat, p.lng))
                return
            }
            val box = BoundingBox(
                maxOf(cur.latitude, p.lat),
                maxOf(cur.longitude, p.lng),
                minOf(cur.latitude, p.lat),
                minOf(cur.longitude, p.lng)
            )
            // Lề đủ rộng để không bị thanh tìm số che điểm
            map.zoomToBoundingBox(box, true, dp(48) + topPanel.height / 2)
        } catch (e: Exception) {
            // bỏ qua
        }
    }
}
