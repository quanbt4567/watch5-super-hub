package com.watch5.hub

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.watch5.hub.databinding.ActivityMainBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private var updateBannerDismissed = false
    private var selectedFaceFilter: String = "all"
    private var downloadDialog: AlertDialog? = null
    private var downloadDialogBar: ProgressBar? = null
    private var downloadDialogText: TextView? = null
    private var pendingStartAfterListenerGrant = false
    private var pendingRestrictedSettingsReturn = false
    private val uiHandler = Handler(Looper.getMainLooper())
    private var lastQuickStripMode: WatchMode? = null
    private val renderRunnable = Runnable {
        if (!isFinishing && !isDestroyed) renderAll()
    }

    private data class AppTileMeta(
        val mode: WatchMode,
        val title: String,
        val desc: String,
        val iconRes: Int,
        val tintHex: String
    )

    private data class MacroTileMeta(
        val title: String,
        val iconRes: Int,
        val tintHex: String
    )

    private val appTiles by lazy {
        listOf(
            AppTileMeta(WatchMode.WATCHFACE_GAME, "Game Hình Nền", "Nuôi Rồng & Né Thiên Thạch qua Media Controller", R.drawable.ic_nav_faces, "#BAFB66"),
            AppTileMeta(WatchMode.CALENDAR_NOTES, "Lịch & Ghi chú", "Đồng bộ Lịch máy, Share ghi chú & hiện đủ ngày giờ", R.drawable.ic_app_cards, "#38BDF8"),
            AppTileMeta(WatchMode.AI_FEED, "AI & Tin nhanh", "2 nút hỏi nhanh → ntfy chữ to", R.drawable.ic_app_ai, "#22D3EE"),
            AppTileMeta(WatchMode.MUSIC_PASS, "Nhạc điện thoại", "Điều khiển Spotify / YT Music gốc", R.drawable.ic_app_music, "#F43F5E"),
            AppTileMeta(WatchMode.NAVIGATION, "Chỉ đường Maps", "Báo sắp rẽ tiếng Việt qua ntfy", R.drawable.ic_app_nav, "#10B981"),
            AppTileMeta(WatchMode.PC_HUD, "PC HUD & Slide", "CPU/RAM & chuyển slide PC", R.drawable.ic_app_pc, "#3B82F6"),
            AppTileMeta(WatchMode.MACRO, "Macro PC", "12 phím tắt Windows", R.drawable.ic_app_macro, "#A78BFA"),
            AppTileMeta(WatchMode.RPG, "RPG 3 Nút", "Đánh quái, leo tầng & Boss", R.drawable.ic_app_rpg, "#34D399"),
            AppTileMeta(WatchMode.FLASHCARD, "Flashcard", "IELTS, Triết học & tự nhập", R.drawable.ic_app_cards, "#38BDF8"),
            AppTileMeta(WatchMode.GPS_SPEED, "Tốc độ GPS", "Đo km/h & quãng đường", R.drawable.ic_app_speed, "#F59E0B"),
            AppTileMeta(WatchMode.SCORE, "Tỷ số & Gym", "Đếm tỷ số & hiệp tập", R.drawable.ic_app_trophy, "#FBBF24"),
            AppTileMeta(WatchMode.POMODORO, "Pomodoro", "Hẹn giờ tập trung nền", R.drawable.ic_app_timer, "#FB7185"),
            AppTileMeta(WatchMode.SPEED_MATH, "Tính nhẩm nhanh", "Mini-game 3 nút chọn đáp án", R.drawable.ic_app_math, "#60A5FA"),
            AppTileMeta(WatchMode.COUNTER, "Bộ đếm đa năng", "Uống nước, học tập, chống đẩy", R.drawable.ic_app_counter, "#2DD4BF"),
            AppTileMeta(WatchMode.WEBHOOK, "Webhook & HA", "Bật đèn & lệnh nhà thông minh", R.drawable.ic_app_webhook, "#F472B6"),
            AppTileMeta(WatchMode.TELEPROMPTER, "Nhắc ý Slide", "Dàn ý thuyết trình 3 nút + PC", R.drawable.ic_mac_mic, "#F59E0B")
        )
    }

    private val macroTiles by lazy {
        listOf(
            MacroTileMeta("Khóa máy", R.drawable.ic_mac_lock, "#F59E0B"),
            MacroTileMeta("Tắt màn hình", R.drawable.ic_mac_screen_off, "#94A3B8"),
            MacroTileMeta("Về Desktop", R.drawable.ic_mac_desktop, "#38BDF8"),
            MacroTileMeta("Tắt / Bật loa", R.drawable.ic_mac_mute, "#FB7185"),
            MacroTileMeta("Tăng âm", R.drawable.ic_mac_vol_up, "#10B981"),
            MacroTileMeta("Giảm âm", R.drawable.ic_mac_vol_down, "#22D3EE"),
            MacroTileMeta("Tắt / Bật Mic", R.drawable.ic_mac_mic, "#A78BFA"),
            MacroTileMeta("Chụp màn hình", R.drawable.ic_mac_camera, "#3B82F6"),
            MacroTileMeta("Phát / Dừng", R.drawable.ic_mac_media, "#FBBF24"),
            MacroTileMeta("Đổi cửa sổ", R.drawable.ic_mac_window, "#60A5FA"),
            MacroTileMeta("Hẹn tắt 30p", R.drawable.ic_mac_moon, "#818CF8"),
            MacroTileMeta("Hủy hẹn tắt", R.drawable.ic_mac_stop, "#F43F5E")
        )
    }

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional */ }

    private var pendingQrScanCallback: ((String) -> Unit)? = null
    private val qrImagePickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        Thread {
            try {
                val bmp = contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) }
                val decoded = if (bmp != null) Gen2WatchfaceStudio.decodeQrFromBitmap(bmp) else null
                runOnUiThread {
                    if (!decoded.isNullOrBlank()) {
                        pendingQrScanCallback?.invoke(decoded)
                    } else {
                        Toast.makeText(this, "Không nhận diện được mã QR trong ảnh này — hãy cắt sát vào mã QR!", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Lỗi đọc ảnh: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private val photoFacePickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        Thread {
            try {
                val raw = contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) }
                runOnUiThread {
                    if (raw != null) showPhotoStudioOptionsDialog(raw)
                    else Toast.makeText(this, "Không mở được ảnh này!", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Lỗi đọc ảnh: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private val timetablePhotoLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        Toast.makeText(this, "Đang gửi ảnh cho AI phân tích...", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                val bitmap = contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) }
                if (bitmap == null) {
                    runOnUiThread { Toast.makeText(this, "Không mở được ảnh!", Toast.LENGTH_SHORT).show() }
                    return@Thread
                }
                val scaled = if (bitmap.width > 1024 || bitmap.height > 1024) {
                    val ratio = minOf(1024f / bitmap.width, 1024f / bitmap.height)
                    android.graphics.Bitmap.createScaledBitmap(
                        bitmap,
                        (bitmap.width * ratio).toInt().coerceAtLeast(1),
                        (bitmap.height * ratio).toInt().coerceAtLeast(1),
                        true
                    )
                } else bitmap
                val baos = java.io.ByteArrayOutputStream()
                scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, baos)
                if (scaled !== bitmap) scaled.recycle()
                val base64 = android.util.Base64.encodeToString(baos.toByteArray(), android.util.Base64.NO_WRAP)
                WatchHubEngine.analyzeTimetableImage(base64) { entries, error ->
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (error != null) {
                            Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                        } else if (entries != null) {
                            showTimetablePreviewDialog(entries)
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        Toast.makeText(this, "Lỗi đọc ảnh: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }.start()
    }

    private fun showTimetablePreviewDialog(entries: List<TimetableEntry>) {
        val lines = entries.joinToString("\n") { e ->
            val dow = WatchHubEngine.dayOfWeekLabel(e.dayOfWeek)
            "$dow ${String.format(Locale.US, "%02d:%02d", e.hour, e.minute)} — ${e.subject}${if (e.room.isNotBlank()) " (${e.room})" else ""}"
        }
        AlertDialog.Builder(this)
            .setTitle("AI tìm thấy ${entries.size} môn học")
            .setMessage(lines)
            .setPositiveButton("Lưu tất cả") { _, _ ->
                entries.forEach { WatchHubEngine.timetable.add(it) }
                WatchHubEngine.timetable.sortWith(compareBy<TimetableEntry> { it.dayOfWeek }.thenBy { it.hour * 60 + it.minute })
                WatchHubEngine.saveTimetable()
                WatchHubEngine.addLog("AI import TKb: +${entries.size} mon")
                WatchHubEngine.notifyChanged()
                Toast.makeText(this, "Đã lưu ${entries.size} môn học!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private val icsPickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        Thread {
            try {
                val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                val added = WatchHubEngine.importIcsTimetable(text)
                runOnUiThread {
                    Toast.makeText(
                        this,
                        if (added > 0) "Đã nhập $added buổi học từ file .ICS!" else "Không tìm thấy sự kiện mới trong file .ICS.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Lỗi đọc file .ICS: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }.start()
    }

    private val gpsPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            WatchHubEngine.gpsActive = true
            WatchHubEngine.addLog("Da cap quyen GPS! San sang do toc do.")
            WatchHubEngine.notifyChanged()
        }
    }

    private val calendarPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            syncDeviceCalendarNow(showToast = true)
        } else {
            Toast.makeText(this, "Cần cấp quyền Đọc Lịch để đồng bộ trực tiếp từ điện thoại.", Toast.LENGTH_LONG).show()
        }
    }

    private val notesFolderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {}
        WatchHubEngine.saveCalendarNotesPrefs(folderUri = uri.toString())
        syncNotesFolderNow(showToast = true)
    }

    private val uiListener: () -> Unit = {
        uiHandler.removeCallbacks(renderRunnable)
        uiHandler.postDelayed(renderRunnable, 60L)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Check if onboarding is done
        val prefs = getSharedPreferences("watch5_hub_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("onboarding_done", false)) {
            startActivity(Intent(this, OnboardingActivity::class.java))
            finish()
            return
        }
        
        // Proper Android 15 edge-to-edge without status bar or gesture bar overlap
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        WatchHubEngine.init(this)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        applySystemBarInsets()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        // Init Settings inputs & version badge
        val ver = AppUpdater.getCurrentVersionName(this)
        b.tvSubtitle.text = "${WatchHubEngine.watchModel.label} • v$ver"
        b.tvAppVersion.text = "v$ver"
        b.etPcUrl.setText(WatchHubEngine.pcUrl)
        b.etGeminiKey.setText(WatchHubEngine.geminiApiKey)
        b.etGeminiModel.setText(WatchHubEngine.geminiModel)
        b.etNtfyTopic.setText(WatchHubEngine.ntfyTopic)
        b.swNtfyPushAll.isChecked = WatchHubEngine.ntfyPushAll
        b.swAsciiSafe.isChecked = WatchHubEngine.asciiSafe
        b.swComboMenu.isChecked = WatchHubEngine.comboMenuEnabled

        // Show "What's New" once per new version after user updates
        showWhatNewDialogIfNeeded(ver)

        // Model preset buttons (active Gemini API models)
        b.btnModelHelium.setOnClickListener { b.etGeminiModel.setText("gemini-3.8-flash") }
        b.btnModelFlash.setOnClickListener { b.etGeminiModel.setText("gemini-3.6-flash") }
        b.btnModelNanoBanana.setOnClickListener { b.etGeminiModel.setText("gemini-3.5-flash-lite") }
        b.swFc2Btn.isChecked = WatchHubEngine.fcPrevFlips

        // Interactive Watchface Canvas tap callback
        b.watchfaceGameCanvas.onWatchfaceTap = {
            WatchHubEngine.petDragonOnWatchface()
        }

        // Bottom Navigation (5 Tabs)
        b.bottomNav.setOnItemSelectedListener { item ->
            b.pageWatch.visibility = if (item.itemId == R.id.nav_watch) View.VISIBLE else View.GONE
            b.pageApps.visibility = if (item.itemId == R.id.nav_apps) View.VISIBLE else View.GONE
            b.pageFaces.visibility = if (item.itemId == R.id.nav_faces) View.VISIBLE else View.GONE
            b.pagePc.visibility = if (item.itemId == R.id.nav_pc) View.VISIBLE else View.GONE
            b.pageSettings.visibility = if (item.itemId == R.id.nav_settings) View.VISIBLE else View.GONE
            when (item.itemId) {
                R.id.nav_apps -> renderAppsBentoGrid()
                R.id.nav_faces -> renderWatchfacesTab()
                R.id.nav_settings -> {
                    renderRemindersCard()
                    renderBatteryAndTimetableUi()
                }
            }
            true
        }
        b.btnRefreshFaces.setOnClickListener {
            b.tvFacesHint.text = "Đang đồng bộ danh sách mặt đồng hồ từ GitHub Releases..."
            triggerUpdateCheck(silent = true)
        }
        b.btnStudioVietQr.setOnClickListener { showVietQrStudioDialog() }
        b.btnStudioCustomQr.setOnClickListener { showCustomQrStudioDialog() }
        b.btnStudioPhoto.setOnClickListener { photoFacePickerLauncher.launch("image/*") }

        // Watch Stage Controls
        val toggleServiceAction = View.OnClickListener {
            if (WatchHubEngine.isServiceRunning) {
                stopService(Intent(this, Watch5BridgeService::class.java))
            } else {
                if (!isNotificationListenerEnabled()) {
                    val needRestricted = !PermissionCenter.isRestrictedSettingsReady(this)
                    val msg = if (needRestricted) {
                        "Cấp quyền Truy cập thông báo giúp điều khiển Nhạc điện thoại & đồng bộ chỉ đường Google Maps.\n\n" +
                        "🔒 Lưu ý Android 13+: Bạn phải bật \"Cho phép cài đặt bị hạn chế\" ở Thông tin ứng dụng (Bước 1) trước thì mới mở được Truy cập thông báo (Bước 2).\n\n" +
                        "Các chế độ khác (Game Hình Nền, RPG, AI...) vẫn chạy ngay cả khi bỏ qua."
                    } else {
                        "Cấp quyền Truy cập thông báo giúp chế độ Nhạc điện thoại đọc tên bài hát & đồng bộ chỉ đường Google Maps. Các chế độ khác (Game Hình Nền, RPG, AI...) vẫn chạy bình thường ngay cả khi bỏ qua."
                    }
                    AlertDialog.Builder(this)
                        .setTitle(if (needRestricted) "Cấp quyền (2 bước — Android 13+)" else "Bật Truy cập thông báo (Khuyên dùng)")
                        .setMessage(msg)
                        .setPositiveButton(if (needRestricted) "Bắt đầu Bước 1" else "Mở Cài đặt") { _, _ -> openNotificationListenerSettings() }
                        .setNeutralButton("Bật kết nối ngay") { _, _ ->
                            val i = Intent(this, Watch5BridgeService::class.java).apply { action = Watch5BridgeService.ACTION_START }
                            ContextCompat.startForegroundService(this, i)
                        }
                        .setNegativeButton("Hủy", null)
                        .show()
                    return@OnClickListener
                }
                val i = Intent(this, Watch5BridgeService::class.java).apply { action = Watch5BridgeService.ACTION_START }
                ContextCompat.startForegroundService(this, i)
            }
        }
        b.btnToggleService.setOnClickListener(toggleServiceAction)
        b.serviceCard.setOnClickListener(toggleServiceAction)

        b.btnWristMenu.setOnClickListener {
            if (WatchHubEngine.wristMenuOpen) {
                WatchHubEngine.wristMenuOpen = false
                WatchHubEngine.notifyChanged()
            } else {
                WatchHubEngine.openWristMenu()
            }
        }

        b.btnSimPrev.setOnClickListener { WatchHubEngine.handleButton("prev", "app"); Toast.makeText(this, "⏮ Nút trước", Toast.LENGTH_SHORT).show() }
        b.btnSimCenter.setOnClickListener { WatchHubEngine.handleButton("center", "app"); Toast.makeText(this, "⏯ Nút giữa", Toast.LENGTH_SHORT).show() }
        b.btnSimNext.setOnClickListener { WatchHubEngine.handleButton("next", "app"); Toast.makeText(this, "⏭ Nút tiếp", Toast.LENGTH_SHORT).show() }

        b.btnApproveLeft.setOnClickListener {
            WatchHubEngine.activeApproval?.let { WatchHubEngine.sendApprovalAnswer(it.id, "left") }
        }
        b.btnApproveRight.setOnClickListener {
            WatchHubEngine.activeApproval?.let { WatchHubEngine.sendApprovalAnswer(it.id, "right") }
        }

        // PC & AI Tab
        b.btnProfSlide.setOnClickListener { setPcProfile("slides") }
        b.btnProfScroll.setOnClickListener { setPcProfile("scroll") }
        b.btnProfMedia.setOnClickListener { setPcProfile("media") }

        b.btnFeedCrypto.setOnClickListener {
            WatchHubEngine.selectMode(WatchMode.AI_FEED)
            WatchHubEngine.fetchFeed("crypto")
            b.bottomNav.selectedItemId = R.id.nav_watch
        }
        b.btnFeedWeather.setOnClickListener {
            WatchHubEngine.selectMode(WatchMode.AI_FEED)
            WatchHubEngine.fetchFeed("weather")
            b.bottomNav.selectedItemId = R.id.nav_watch
        }
        b.btnFeedHn.setOnClickListener {
            WatchHubEngine.selectMode(WatchMode.AI_FEED)
            WatchHubEngine.fetchFeed("hn")
            b.bottomNav.selectedItemId = R.id.nav_watch
        }
        b.btnAskGemini.setOnClickListener { showAskGeminiDialog() }
        b.btnQuickAi1.setOnClickListener {
            WatchHubEngine.selectMode(WatchMode.AI_FEED, announce = false)
            WatchHubEngine.askQuickAi(1)
            b.bottomNav.selectedItemId = R.id.nav_watch
        }
        b.btnQuickAi2.setOnClickListener {
            WatchHubEngine.selectMode(WatchMode.AI_FEED, announce = false)
            WatchHubEngine.askQuickAi(2)
            b.bottomNav.selectedItemId = R.id.nav_watch
        }
        b.btnEditQuickAi.setOnClickListener { showEditQuickAiDialog() }

        // Settings Tab
        b.btnSaveSettings.setOnClickListener {
            WatchHubEngine.saveSettings(b.etPcUrl.text.toString(), b.swAsciiSafe.isChecked, b.swComboMenu.isChecked)
            WatchHubEngine.saveGeminiKey(b.etGeminiKey.text.toString())
            WatchHubEngine.saveGeminiModel(b.etGeminiModel.text.toString())
            WatchHubEngine.saveNtfySettings(b.etNtfyTopic.text.toString(), b.swNtfyPushAll.isChecked)
            if (WatchHubEngine.isServiceRunning) {
                val i = Intent(this, Watch5BridgeService::class.java).apply { action = Watch5BridgeService.ACTION_RECONNECT_SSE }
                ContextCompat.startForegroundService(this, i)
            }
            Toast.makeText(this, "Đã lưu cấu hình!", Toast.LENGTH_SHORT).show()
        }
        b.btnTestNtfy.setOnClickListener {
            WatchHubEngine.saveNtfySettings(b.etNtfyTopic.text.toString(), b.swNtfyPushAll.isChecked)
            WatchHubEngine.pushWatchAlert(
                "Test tiếng Việt có dấu ✅",
                "Redmi Watch Hub v${AppUpdater.getCurrentVersionName(this)} đã kết nối ntfy thành công! Hiển thị rõ ràng trên Redmi Watch 5 Active.",
                "high",
                "white_check_mark"
            )
            Toast.makeText(this, "Đã bắn test thông báo có dấu qua ntfy!", Toast.LENGTH_SHORT).show()
        }
        b.swNtfyPushAll.setOnCheckedChangeListener { _, checked ->
            WatchHubEngine.saveNtfySettings(b.etNtfyTopic.text.toString(), checked)
        }
        b.btnPermissionCenter.setOnClickListener {
            startActivity(Intent(this, PermissionCenterActivity::class.java))
        }
        b.btnTailscaleGuide.setOnClickListener { showTailscaleGuideDialog() }
        b.btnAddReminder.setOnClickListener { showAddReminderDialog() }
        b.swBatteryAlert.isChecked = WatchHubEngine.batteryAlertEnabled
        b.swBatteryAlert.setOnCheckedChangeListener { _, checked ->
            WatchHubEngine.saveBatteryAlertPrefs(checked, WatchHubEngine.batteryHighPct, WatchHubEngine.batteryLowPct)
        }
        b.btnEditBatteryAlert.setOnClickListener { showBatteryThresholdsDialog() }
        b.btnAddTimetable.setOnClickListener { showAddTimetableDialog() }
        b.btnImportIcs.setOnClickListener { icsPickerLauncher.launch("*/*") }
        b.btnUploadTimetablePhoto.setOnClickListener { timetablePhotoLauncher.launch("image/*") }
        b.btnModeGuide.setOnClickListener { showAllModesGuideDialog() }
        b.btnSelectWatchModel.setOnClickListener { showWatchModelPicker() }
        selectedFaceFilter = if (WatchHubEngine.watchModel == WatchDeviceModel.OTHER) "all" else WatchHubEngine.watchModel.id

        b.swAsciiSafe.setOnCheckedChangeListener { _, checked ->
            WatchHubEngine.saveSettings(b.etPcUrl.text.toString(), checked, b.swComboMenu.isChecked)
        }
        b.swComboMenu.setOnCheckedChangeListener { _, checked ->
            WatchHubEngine.saveSettings(b.etPcUrl.text.toString(), b.swAsciiSafe.isChecked, checked)
        }
        b.btnMenuTriggerPicker.setOnClickListener { showMenuTriggerPickerDialog() }
        b.swFc2Btn.setOnCheckedChangeListener { _, checked ->
            WatchHubEngine.updateFcPrevFlips(checked)
        }
        b.btnOpenAppInfo.setOnClickListener {
            PermissionCenter.setRestrictedSettingsVisited(this, true)
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            startActivity(intent)
        }

        // In-App OTA Updater Actions
        b.btnUpdateBannerNow.setOnClickListener {
            val rel = AppUpdater.latestRelease
            if (rel != null) showUpdateDialog(rel) else triggerUpdateCheck(silent = false)
        }
        b.btnUpdateBannerDismiss.setOnClickListener {
            updateBannerDismissed = true
            b.updateBanner.visibility = View.GONE
        }
        b.btnCheckUpdate.setOnClickListener {
            val rel = AppUpdater.latestRelease
            val cur = AppUpdater.getCurrentVersionName(this)
            if (rel != null && AppUpdater.isNewerVersion(rel.tagName, cur)) {
                showUpdateDialog(rel)
            } else {
                triggerUpdateCheck(silent = false)
            }
        }

        buildMacroDeckPad()
        renderAll()
        handleIncomingShareIntent(intent)

        if (!AppUpdater.autoCheckedThisSession) {
            AppUpdater.autoCheckedThisSession = true
            triggerUpdateCheck(silent = true)
        } else {
            refreshUpdateUi()

        // Đảm bảo NotificationListener tự kết nối lại sau khi cập nhật OTA (HyperOS/MIUI)
        if (isNotificationListenerEnabled()) {
            MusicNotificationListener.ensureBound(this)
            if (WatchHubEngine.gmapsLiveSyncEnabled && MusicNotificationListener.isConnected) {
                MusicNotificationListener.syncFromGoogleMapsNow(this)
            }
        }
            renderWatchfacesTab()
        }
    }

    private fun applySystemBarInsets() {
        val baseTopPad = dp(12)
        ViewCompat.setOnApplyWindowInsetsListener(b.rootContainer) { _, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            b.topBar.setPadding(
                dp(20),
                sysBars.top + baseTopPad,
                dp(20),
                dp(10)
            )
            b.bottomNavWrap.setPadding(0, 0, 0, sysBars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(b.rootContainer)
    }

    private fun isNotificationListenerEnabled(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2) {
            android.provider.Settings.Secure.getString(
                contentResolver, "enabled_notification_listeners"
            )?.contains(packageName) == true
        } else false
    }

    private fun openNotificationListenerSettings() {
        PermissionCenter.openNotificationListenerWithGuard(
            activity = this,
            onBeforeOpenAppInfo = { pendingRestrictedSettingsReturn = true },
            onBeforeOpenListener = { pendingStartAfterListenerGrant = true }
        )
    }

    override fun onStart() {
        super.onStart()
        WatchHubEngine.addListener(uiListener)
        renderAll()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        val pending = AppUpdater.pendingInstallFile
        if (pending != null && pending.exists() && AppUpdater.canInstallPackages(this)) {
            AppUpdater.launchApkInstaller(this, pending)
        }
        refreshUpdateUi()

        // Đảm bảo NotificationListener tự kết nối lại sau khi cập nhật OTA (HyperOS/MIUI)
        if (isNotificationListenerEnabled()) {
            MusicNotificationListener.ensureBound(this)
            if (WatchHubEngine.gmapsLiveSyncEnabled && MusicNotificationListener.isConnected) {
                MusicNotificationListener.syncFromGoogleMapsNow(this)
            }
        }

        // Tự động làm mới Lịch điện thoại nếu đã cấp quyền & cách lần đồng bộ trước > 5 phút
        if (WatchHubEngine.calSyncEnabled &&
            PhoneCalendarNotesSync.hasCalendarPermission(this) &&
            (System.currentTimeMillis() - WatchHubEngine.calLastSyncMs) > 5 * 60_000L
        ) {
            syncDeviceCalendarNow(showToast = false)
        }

        // Nếu vừa quay lại từ bước 1 (Thông tin ứng dụng -> Cho phép cài đặt bị hạn chế) -> tự mở hộp thoại sang Bước 2
        if (pendingRestrictedSettingsReturn) {
            pendingRestrictedSettingsReturn = false
            if (!isNotificationListenerEnabled() && !PermissionCenter.isRestrictedSettingsReady(this)) {
                openNotificationListenerSettings()
            }
        }

        // Nếu vừa quay lại từ Cài đặt Notification Listener và đã bật -> tự động start service
        if (pendingStartAfterListenerGrant && isNotificationListenerEnabled()) {
            pendingStartAfterListenerGrant = false
            val i = Intent(this, Watch5BridgeService::class.java).apply { action = Watch5BridgeService.ACTION_START }
            ContextCompat.startForegroundService(this, i)
            Toast.makeText(this, "Đã bật Lắng nghe thông báo — kết nối thành công!", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onStop() {
        WatchHubEngine.removeListener(uiListener)
        uiHandler.removeCallbacks(renderRunnable)
        super.onStop()
    }

    override fun onDestroy() {
        uiHandler.removeCallbacksAndMessages(null)
        downloadDialog?.dismiss()
        downloadDialog = null
        super.onDestroy()
    }

    private fun setPcProfile(profile: String) {
        WatchHubEngine.pcRemoteProfile = profile
        WatchHubEngine.selectMode(WatchMode.PC_HUD)
        Toast.makeText(this, "Đã đổi chế độ điều khiển: $profile", Toast.LENGTH_SHORT).show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun makeIconBadge(iconRes: Int, tintHex: String, sizeDp: Int = 42, iconDp: Int = 20): FrameLayout {
        val color = Color.parseColor(tintHex)
        val fill = Color.argb(34, Color.red(color), Color.green(color), Color.blue(color))
        val stroke = Color.argb(75, Color.red(color), Color.green(color), Color.blue(color))
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(13).toFloat()
            setColor(fill)
            setStroke(dp(1), stroke)
        }
        return FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
            background = bg
            addView(ImageView(context).apply {
                setImageResource(iconRes)
                imageTintList = ColorStateList.valueOf(color)
                layoutParams = FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER)
            })
        }
    }

    private fun renderAll() {
        // Top subtitle & selected watch model badge
        val ver = AppUpdater.getCurrentVersionName(this)
        b.tvSubtitle.text = "${WatchHubEngine.watchModel.label} • v$ver"
        b.btnSelectWatchModel.text = "Dòng đồng hồ: ${WatchHubEngine.watchModel.label} (${WatchHubEngine.watchModel.res})"
        b.btnMenuTriggerPicker.text = "Cách mở Menu: ${WatchHubEngine.menuTriggerLabel()}"

        // Service Status & Hero Card
        if (WatchHubEngine.isServiceRunning) {
            b.tvServicePill.text = "● LIVE"
            b.tvServicePill.setTextColor(getColor(R.color.accent_bright))
            b.tvServicePill.setBackgroundResource(R.drawable.bg_pill_live)

            b.watchAura.alpha = 0.85f
            b.serviceCard.setBackgroundResource(R.drawable.bg_card_active)
            b.serviceIconBadge.setBackgroundResource(R.drawable.bg_pill_live)
            b.ivServicePower.imageTintList = ColorStateList.valueOf(getColor(R.color.accent_bright))
            b.tvServiceTitle.text = "Đang kết nối đồng hồ"
            b.tvServiceSub.text = "MediaSession chạy nền ổn định"
            b.btnToggleService.text = "Tạm dừng"
            b.btnToggleService.backgroundTintList = ColorStateList.valueOf(getColor(R.color.danger))
            b.btnToggleService.setTextColor(Color.WHITE)

            b.tvWatchBt.text = "● LIVE"
            b.tvWatchBt.setTextColor(getColor(R.color.accent_bright))
        } else {
            b.tvServicePill.text = "TẮT"
            b.tvServicePill.setTextColor(getColor(R.color.text_muted))
            b.tvServicePill.setBackgroundResource(R.drawable.bg_pill)

            b.watchAura.alpha = 0.30f
            b.serviceCard.setBackgroundResource(R.drawable.bg_card)
            b.serviceIconBadge.setBackgroundResource(R.drawable.bg_pill)
            b.ivServicePower.imageTintList = ColorStateList.valueOf(getColor(R.color.text_muted))
            b.tvServiceTitle.text = "Kết nối đồng hồ"
            b.tvServiceSub.text = "Chạm Bật để đồng bộ lên Redmi Watch 5"
            b.btnToggleService.text = "Bật"
            b.btnToggleService.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent))
            b.btnToggleService.setTextColor(Color.parseColor("#161C0F"))

            b.tvWatchBt.text = "CHỜ KẾT NỐI"
            b.tvWatchBt.setTextColor(getColor(R.color.text_muted))
        }

        if (WatchHubEngine.pcConnected) {
            b.tvPcStatus.text = "PC ●"
            b.tvPcStatus.setTextColor(getColor(R.color.accent_bright))
            b.tvPcHostName.text = "${WatchHubEngine.pcHostname} • Đang nối"
            b.tvPcHostName.setTextColor(getColor(R.color.accent_bright))
            b.tvMetricCpu.text = "${WatchHubEngine.pcCpu}%"
            b.tvMetricRam.text = "${WatchHubEngine.pcRamPct}%"
            b.tvMetricBat.text = WatchHubEngine.pcBatteryText.replace("Pin ", "")
        } else {
            b.tvPcStatus.text = "4G"
            b.tvPcStatus.setTextColor(getColor(R.color.amber))
            b.tvPcHostName.text = "Chạy độc lập 4G"
            b.tvPcHostName.setTextColor(getColor(R.color.amber))
            b.tvMetricCpu.text = "--%"
            b.tvMetricRam.text = "--%"
            b.tvMetricBat.text = "--"
        }

        // Watch LCD
        b.tvWatchClock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        val disp = WatchHubEngine.getDisplay()
        b.tvWatchModeTag.text = disp.modeTag
        b.tvWatchModeTag.setTextColor(
            when {
                disp.isApproval -> getColor(R.color.danger)
                disp.isMenu -> getColor(R.color.amber)
                else -> getColor(R.color.accent_bright)
            }
        )
        b.tvWatchTitle.text = disp.title
        b.tvWatchArtist.text = disp.artist

        // Toggle live interactive Watchface Game Canvas inside the watch bezel
        val showWfCanvas = WatchHubEngine.mode == WatchMode.WATCHFACE_GAME &&
            !WatchHubEngine.wristMenuOpen &&
            WatchHubEngine.activeApproval == null
        b.watchfaceGameCanvas.visibility = if (showWfCanvas) View.VISIBLE else View.GONE
        b.watchTextDisplay.visibility = if (showWfCanvas) View.GONE else View.VISIBLE
        if (showWfCanvas) b.watchfaceGameCanvas.invalidate()

        // Approval Banner
        val req = WatchHubEngine.activeApproval
        if (req != null) {
            b.approvalBanner.visibility = View.VISIBLE
            b.tvApprovalTitle.text = "AI cần duyệt: ${req.question}"
            b.tvApprovalDetail.text = req.detail.ifBlank { "Bấm nút trên đồng hồ hoặc chọn bên dưới để gửi lệnh về PC." }
            b.btnApproveLeft.text = req.left
            b.btnApproveRight.text = req.right
        } else {
            b.approvalBanner.visibility = View.GONE
        }

        // Highlight PC profile buttons
        highlightProfBtn(b.btnProfSlide, WatchHubEngine.pcRemoteProfile == "slides")
        highlightProfBtn(b.btnProfScroll, WatchHubEngine.pcRemoteProfile == "scroll")
        highlightProfBtn(b.btnProfMedia, WatchHubEngine.pcRemoteProfile == "media")
        b.tvFeedCurrent.text = "Nguồn hiện tại: ${WatchHubEngine.feedSource} (${WatchHubEngine.feedPages.size} trang)"
        b.btnQuickAi1.text = WatchHubEngine.quickAi1Label
        b.btnQuickAi2.text = WatchHubEngine.quickAi2Label
        if (b.etNtfyTopic.text.isNullOrBlank() && WatchHubEngine.ntfyTopic.isNotBlank()) {
            b.etNtfyTopic.setText(WatchHubEngine.ntfyTopic)
        }

        if (lastQuickStripMode != WatchHubEngine.mode || b.quickModeStrip.childCount == 0) {
            lastQuickStripMode = WatchHubEngine.mode
            renderQuickModeStrip()
        }
        if (b.pageWatch.visibility == View.VISIBLE) {
            renderActiveModeCard()
        }
        if (b.pageApps.visibility == View.VISIBLE) {
            renderAppsBentoGrid()
        }
        if (b.pageFaces.visibility == View.VISIBLE) {
            renderWatchfacesTab()
        }
        if (b.pageSettings.visibility == View.VISIBLE) {
            renderRemindersCard()
            renderBatteryAndTimetableUi()
            b.tvLogs.text = synchronized(WatchHubEngine.logs) {
                WatchHubEngine.logs.take(15).joinToString("\n").ifBlank { "Chưa có sự kiện nào." }
            }
        }
    }

    private fun highlightProfBtn(btn: MaterialButton, active: Boolean) {
        btn.setTextColor(if (active) getColor(R.color.cobalt) else getColor(R.color.text_secondary))
        btn.strokeColor = ColorStateList.valueOf(if (active) getColor(R.color.cobalt) else getColor(R.color.border_bright))
        btn.backgroundTintList = ColorStateList.valueOf(if (active) getColor(R.color.cobalt_soft) else Color.TRANSPARENT)
    }

    private fun renderQuickModeStrip() {
        val strip = b.quickModeStrip
        strip.removeAllViews()
        appTiles.forEach { tile ->
            val active = WatchHubEngine.mode == tile.mode
            val chip = TextView(this).apply {
                text = tile.title
                textSize = 12f
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (active) getColor(R.color.accent_bright) else getColor(R.color.text_secondary))
                setBackgroundResource(if (active) R.drawable.bg_pill_live else R.drawable.bg_pill)
                setPadding(dp(13), dp(7), dp(13), dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
                setOnClickListener { WatchHubEngine.selectMode(tile.mode); Toast.makeText(context, "Đã chuyển: ${tile.title}", Toast.LENGTH_SHORT).show() }
            }
            strip.addView(chip)
        }
    }

    private fun renderActiveModeCard() {
        val box = b.activeModeCard
        box.removeAllViews()

        when (WatchHubEngine.mode) {
            WatchMode.RPG -> {
                box.addView(makeCardHeader("Hầm Ngục 3 Nút — Tầng ${WatchHubEngine.rpgFloor}", "Quái: ${WatchHubEngine.rpgEnemyName}", R.drawable.ic_app_rpg, "#10B981"))
                box.addView(makeGuideBar("⏮ Đánh quái  •  ⏯ Thủ phản  •  ⏭ Uống bình hồi máu"))

                val hpPct = (WatchHubEngine.rpgHp * 100 / WatchHubEngine.rpgMaxHp.coerceAtLeast(1)).coerceIn(0, 100)
                box.addView(makeRoundedBar("Máu của bạn", "${WatchHubEngine.rpgHp} / ${WatchHubEngine.rpgMaxHp}", hpPct, R.drawable.bg_progress_green))

                val ePct = (WatchHubEngine.rpgEnemyHp * 100 / WatchHubEngine.rpgEnemyMaxHp.coerceAtLeast(1)).coerceIn(0, 100)
                box.addView(makeRoundedBar("Máu quái vật", "${WatchHubEngine.rpgEnemyHp} / ${WatchHubEngine.rpgEnemyMaxHp}", ePct, R.drawable.bg_progress_red))

                // Compact stat row
                val statsRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(12), 0, 0)
                    addView(makeStatPill("Công", "${WatchHubEngine.rpgAtk}", "#38BDF8"))
                    addView(makeStatPill("Bình hồi", "${WatchHubEngine.rpgPotions}", "#10B981"))
                    addView(makeStatPill("Vàng", "${WatchHubEngine.rpgGold}G", "#FBBF24"))
                }
                box.addView(statsRow)
                box.addView(makeSubText(WatchHubEngine.rpgLastLog, getColor(R.color.cyan)))

                val row = makeRow()
                row.addView(makeBtn("Chơi lại Tầng 1", false) { WatchHubEngine.resetRpg(); Toast.makeText(this@MainActivity, "Đã reset RPG về Tầng 1", Toast.LENGTH_SHORT).show() })
                box.addView(row)
            }

            WatchMode.FLASHCARD -> {
                box.addView(makeCardHeader("Flashcard Cổ Tay", "Đã thuộc ${WatchHubEngine.fcMastered}/${WatchHubEngine.fcTotal} thẻ", R.drawable.ic_app_cards, "#38BDF8"))
                box.addView(makeGuideBar("⏮ Chưa thuộc  •  ⏯ Lật nghĩa (báo ntfy)  •  ⏭ Đã thuộc"))
                val front = WatchHubEngine.fcQueue.firstOrNull()?.first ?: "Đã hoàn thành bộ thẻ!"
                val back = if (WatchHubEngine.fcFlipped) WatchHubEngine.fcQueue.firstOrNull()?.second ?: "" else "Chạm vào thẻ hoặc bấm nút giữa trên đồng hồ để lật nghĩa"

                val cardWell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_well)
                    setPadding(dp(16), dp(18), dp(16), dp(18))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(12)
                    }
                    setOnClickListener { WatchHubEngine.handleButton("center", "app") }
                    addView(TextView(context).apply {
                        text = front
                        setTextColor(Color.WHITE)
                        textSize = 19f
                        setTypeface(null, Typeface.BOLD)
                    })
                    addView(TextView(context).apply {
                        text = back
                        setTextColor(getColor(R.color.cyan))
                        textSize = 13f
                        setPadding(0, dp(6), 0, 0)
                    })
                }
                box.addView(cardWell)

                val row = makeRow()
                row.addView(makeBtn("IELTS", WatchHubEngine.fcDeckKey == "ielts") { WatchHubEngine.loadDeck("ielts"); Toast.makeText(this@MainActivity, "Đã chuyển sang bộ IELTS", Toast.LENGTH_SHORT).show() })
                row.addView(makeBtn("Triết học", WatchHubEngine.fcDeckKey == "triet") { WatchHubEngine.loadDeck("triet"); Toast.makeText(this@MainActivity, "Đã chuyển sang bộ Triết học", Toast.LENGTH_SHORT).show() })
                row.addView(makeBtn("Tự nhập", WatchHubEngine.fcDeckKey == "custom") { showCustomDeckDialog() })
                box.addView(row)
            }

            WatchMode.GPS_SPEED -> {
                box.addView(makeCardHeader("Đồng hồ Tốc độ GPS", if (WatchHubEngine.gpsActive) "Đang đo tốc độ trực tiếp" else "Chưa bật cảm biến GPS", R.drawable.ic_app_speed, "#F59E0B"))
                box.addView(makeGuideBar("⏮ Reset Trip  •  ⏯ Bật / Tạm dừng GPS  •  ⏭ Báo Trip qua ntfy"))
                box.addView(TextView(this).apply {
                    text = "${WatchHubEngine.gpsSpeedKmh} km/h"
                    setTextColor(if (WatchHubEngine.gpsActive) getColor(R.color.accent_bright) else getColor(R.color.text_muted))
                    textSize = 36f
                    fontFeatureSettings = "tnum"
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(12), 0, dp(4))
                })
                box.addView(makeSubText("Quãng đường: ${String.format(Locale.US, "%.2f", WatchHubEngine.gpsTripKm)} km  •  Tối đa: ${WatchHubEngine.gpsMaxKmh} km/h").apply {
                    gravity = Gravity.CENTER
                })
                val row = makeRow()
                row.addView(makeBtn(if (WatchHubEngine.gpsActive) "Dừng đo GPS" else "Bật đo GPS", true) {
                    if (!WatchHubEngine.gpsActive) {
                        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                            gpsPermLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                        } else {
                            WatchHubEngine.gpsActive = true
                            WatchHubEngine.notifyChanged()
                        }
                    } else {
                        WatchHubEngine.gpsActive = false
                        WatchHubEngine.notifyChanged()
                    }
                })
                row.addView(makeBtn("Đặt lại Trip", false) { WatchHubEngine.resetGpsTrip(); Toast.makeText(this@MainActivity, "Đã reset quãng đường Trip", Toast.LENGTH_SHORT).show() })
                box.addView(row)
            }

            WatchMode.SCORE -> {
                box.addView(makeCardHeader("Tỷ số & Tập Gym", if (WatchHubEngine.scoreIsGym) "Chế độ đếm hiệp Gym" else "Bảng điểm 2 đội", R.drawable.ic_app_trophy, "#FBBF24"))
                box.addView(makeGuideBar(if (WatchHubEngine.scoreIsGym) "⏮ -1 hiệp  •  ⏯ Đếm giờ nghỉ  •  ⏭ +1 hiệp" else "⏮ +1 Đội A  •  ⏯ Hoàn tác  •  ⏭ +1 Đội B"))
                box.addView(TextView(this).apply {
                    text = if (!WatchHubEngine.scoreIsGym) {
                        "${WatchHubEngine.teamA}   ${WatchHubEngine.scoreA} : ${WatchHubEngine.scoreB}   ${WatchHubEngine.teamB}"
                    } else {
                        "Hiệp ${WatchHubEngine.gymSet}/${WatchHubEngine.gymTarget}  •  ${WatchHubEngine.formatMMSS(WatchHubEngine.gymRestRemaining)}"
                    }
                    setTextColor(Color.WHITE)
                    textSize = 24f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(14), 0, dp(8))
                })
                val row = makeRow()
                row.addView(makeBtn("Tỷ số", !WatchHubEngine.scoreIsGym) { WatchHubEngine.scoreIsGym = false; WatchHubEngine.notifyChanged() })
                row.addView(makeBtn("Tập Gym", WatchHubEngine.scoreIsGym) { WatchHubEngine.scoreIsGym = true; WatchHubEngine.notifyChanged() })
                row.addView(makeBtn("Đặt lại", false) { WatchHubEngine.resetScore(); Toast.makeText(this@MainActivity, "Đã đặt lại tỷ số", Toast.LENGTH_SHORT).show() })
                box.addView(row)
            }

            WatchMode.POMODORO -> {
                box.addView(makeCardHeader("Pomodoro Tập Trung", "${if (WatchHubEngine.pomoIsFocus) "Phiên tập trung" else "Giờ nghỉ ngơi"} #${WatchHubEngine.pomoSession}", R.drawable.ic_app_timer, "#FB7185"))
                box.addView(makeGuideBar("⏮ Đặt lại  •  ⏯ Chạy / Dừng  •  ⏭ Đổi phiên (báo ntfy)"))
                box.addView(TextView(this).apply {
                    text = WatchHubEngine.formatMMSS(WatchHubEngine.pomoRemainingSec)
                    setTextColor(if (WatchHubEngine.pomoIsFocus) getColor(R.color.accent_bright) else getColor(R.color.cyan))
                    textSize = 40f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(10), 0, dp(4))
                })
                val row = makeRow()
                row.addView(makeBtn(if (WatchHubEngine.pomoRunning) "Tạm dừng" else "Bắt đầu", true) { WatchHubEngine.handleButton("center", "app") })
                row.addView(makeBtn("Đặt lại", false) { WatchHubEngine.handleButton("prev", "app") })
                row.addView(makeBtn("Đổi phiên", false) { WatchHubEngine.handleButton("next", "app") })
                box.addView(row)
            }

            WatchMode.PC_HUD -> {
                box.addView(makeCardHeader("PC Live HUD & Slide", "CPU ${WatchHubEngine.pcCpu}% • RAM ${WatchHubEngine.pcRamText}", R.drawable.ic_app_pc, "#3B82F6"))
                box.addView(makeGuideBar("Slide: ⏮ Lùi • ⏯ Đen • ⏭ Tiếp | Cuộn: PgUp/Space/PgDn | Loa: -/Play/+"))
                box.addView(makeSubText("Mở tab PC & AI bên dưới để đổi chế độ Slide, Cuộn trang, Âm lượng hoặc chạy 12 Macro Windows."))
                val row = makeRow()
                row.addView(makeBtn("Mở bảng PC & Stream Deck", true) { b.bottomNav.selectedItemId = R.id.nav_pc })
                box.addView(row)
            }

            WatchMode.MACRO -> {
                val idx = WatchHubEngine.macroIdx.coerceIn(0, macroTiles.lastIndex)
                val m = macroTiles[idx]
                box.addView(makeCardHeader("Macro PC: ${m.title}", WatchHubEngine.macros[idx].desc, m.iconRes, m.tintHex))
                box.addView(makeGuideBar("⏮ Chọn trước  •  ⏯ Chạy ngay trên Windows  •  ⏭ Chọn tiếp"))
                val row = makeRow()
                row.addView(makeBtn("Chạy trên Windows", true) { WatchHubEngine.executeMacro(idx) })
                row.addView(makeBtn("Mở 12 Macro", false) { b.bottomNav.selectedItemId = R.id.nav_pc })
                box.addView(row)
            }

            WatchMode.AI_FEED -> {
                box.addView(makeCardHeader("AI Nhanh → Thông báo ntfy", "Model: ${WatchHubEngine.geminiModel}", R.drawable.ic_app_ai, "#22D3EE"))
                box.addView(makeGuideBar("⏮ Hỏi nhanh AI #1  •  ⏯ Hỏi nhanh AI #2  •  ⏭ Tải Tin/Crypto → ntfy"))
                val previewTxt = WatchHubEngine.lastAiAnswer.ifBlank {
                    WatchHubEngine.feedPages.getOrNull(WatchHubEngine.feedPageIdx)?.let { "${it.title}\n${it.artist}" }
                        ?: "Bấm 1 trong 2 nút hỏi nhanh bên dưới hoặc trên đồng hồ để nhận câu trả lời chữ to qua ntfy."
                }
                box.addView(makeSubText(previewTxt, Color.WHITE))
                val r1 = makeRow()
                r1.addView(makeBtn(WatchHubEngine.quickAi1Label, true) { WatchHubEngine.askQuickAi(1) })
                r1.addView(makeBtn(WatchHubEngine.quickAi2Label, false) { WatchHubEngine.askQuickAi(2) })
                box.addView(r1)
                val r2 = makeRow()
                r2.addView(makeBtn("Hỏi câu khác", false) { showAskGeminiDialog() })
                r2.addView(makeBtn("Sửa 2 nút AI", false) { showEditQuickAiDialog() })
                box.addView(r2)
            }

            WatchMode.SPEED_MATH -> {
                box.addView(makeCardHeader("Tính nhẩm nhanh 3 nút", "Chuỗi hiện tại: ${WatchHubEngine.mathStreak} • Kỷ lục: ${WatchHubEngine.mathBestStreak}", R.drawable.ic_app_math, "#60A5FA"))
                box.addView(makeGuideBar("⏮ Chọn đáp án Trái  •  ⏯ Chọn Giữa  •  ⏭ Chọn Phải"))
                box.addView(TextView(this).apply {
                    text = WatchHubEngine.mathExpr
                    setTextColor(Color.WHITE)
                    textSize = 30f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(12), 0, dp(4))
                })
                box.addView(makeSubText(WatchHubEngine.mathLastResult, getColor(R.color.cyan)).apply { gravity = Gravity.CENTER })
                val row = makeRow()
                row.addView(makeBtn("${WatchHubEngine.mathChoices[0]}", false) { WatchHubEngine.handleButton("prev", "app") })
                row.addView(makeBtn("${WatchHubEngine.mathChoices[1]}", true) { WatchHubEngine.handleButton("center", "app") })
                row.addView(makeBtn("${WatchHubEngine.mathChoices[2]}", false) { WatchHubEngine.handleButton("next", "app") })
                box.addView(row)
            }

            WatchMode.COUNTER -> {
                val c = WatchHubEngine.counters.getOrNull(WatchHubEngine.counterIdx) ?: CounterItem("Đếm", 0, 10)
                box.addView(makeCardHeader("Bộ đếm: ${c.name}", "Mục ${WatchHubEngine.counterIdx + 1}/${WatchHubEngine.counters.size} • Đạt mục tiêu sẽ báo qua ntfy", R.drawable.ic_app_counter, "#2DD4BF"))
                box.addView(makeGuideBar("⏮ Giảm -1  •  ⏯ Tăng +1  •  ⏭ Đổi sang mục đếm tiếp theo"))
                box.addView(TextView(this).apply {
                    text = "${c.count} / ${c.target}"
                    setTextColor(getColor(R.color.accent_bright))
                    textSize = 36f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(10), 0, dp(4))
                })
                val pct = (c.count * 100 / c.target.coerceAtLeast(1)).coerceIn(0, 100)
                box.addView(makeRoundedBar("Tiến độ", "$pct%", pct, R.drawable.bg_progress_green))
                val row = makeRow()
                row.addView(makeBtn("-1", false) { WatchHubEngine.stepCounter(-1) })
                row.addView(makeBtn("+1", true) { WatchHubEngine.stepCounter(1) })
                row.addView(makeBtn("Đổi mục", false) { WatchHubEngine.handleButton("next", "app") })
                row.addView(makeBtn("Reset", false) { WatchHubEngine.resetActiveCounter() })
                box.addView(row)
            }

            WatchMode.WEBHOOK -> {
                val w = WatchHubEngine.webhooks.getOrNull(WatchHubEngine.webhookIdx)
                box.addView(makeCardHeader("Webhook & Nhà thông minh", w?.url ?: "Chưa có Webhook nào", R.drawable.ic_app_webhook, "#F472B6"))
                box.addView(makeGuideBar("⏮ Chọn URL trước  •  ⏯ Kích hoạt & báo ntfy  •  ⏭ Chọn URL sau"))
                box.addView(makeSubText("Đang chọn: ${w?.name ?: "--"} • Trạng thái: ${WatchHubEngine.webhookLastStatus.ifBlank { "Sẵn sàng" }}", getColor(R.color.cyan)))
                val row = makeRow()
                row.addView(makeBtn("Kích hoạt ngay", true) { WatchHubEngine.triggerWebhook(); Toast.makeText(this@MainActivity, "Đang gửi Webhook...", Toast.LENGTH_SHORT).show() })
                row.addView(makeBtn("+ Thêm URL", false) { showAddWebhookDialog() })
                if (w != null && WatchHubEngine.webhooks.size > 1) {
                    row.addView(makeBtn("Xóa", false) { WatchHubEngine.deleteWebhook(WatchHubEngine.webhookIdx) })
                }
                box.addView(row)
            }

            WatchMode.NAVIGATION -> {
                val hasNotifPerm = isNotificationListenerEnabled()
                val listenerLive = MusicNotificationListener.isConnected
                val headerSub = when {
                    WatchHubEngine.gmapsLiveActive -> "🟢 Đang đồng bộ trực tiếp từ Google Maps"
                    WatchHubEngine.navActive -> WatchHubEngine.navStatus
                    hasNotifPerm && listenerLive -> "🟢 Listener sẵn sàng — bấm Sync Maps hoặc mở Google Maps"
                    hasNotifPerm && !listenerLive -> "🟡 Đang kết nối lại dịch vụ đọc thông báo Maps..."
                    else -> WatchHubEngine.navStatus
                }
                box.addView(makeCardHeader("Chỉ đường & Đồng bộ Google Maps", headerSub, R.drawable.ic_app_nav, "#10B981"))
                box.addView(makeGuideBar("Mở Google Maps dẫn đường → bấm Sync từ Google Maps (hoặc tự động đồng bộ) lên đồng hồ!"))

                if (WatchHubEngine.gmapsLiveActive && WatchHubEngine.gmapsLivePrimary.isNotBlank()) {
                    box.addView(TextView(this).apply {
                        text = WatchHubEngine.gmapsLivePrimary
                        setTextColor(getColor(R.color.accent_bright))
                        textSize = 18f
                        setTypeface(null, Typeface.BOLD)
                        gravity = Gravity.CENTER
                        setPadding(0, dp(12), 0, dp(4))
                    })
                    if (WatchHubEngine.gmapsLiveEta.isNotBlank()) {
                        box.addView(makeSubText("⏱ ${WatchHubEngine.gmapsLiveEta}", Color.WHITE).apply { gravity = Gravity.CENTER })
                    }
                    box.addView(makeSubText("Cập nhật: ${WatchHubEngine.formatCompactDateTime(WatchHubEngine.gmapsLiveUpdatedAtMs)} • Bấm ⏯ để báo lại qua ntfy").apply {
                        gravity = Gravity.CENTER
                    })
                } else {
                    val st = WatchHubEngine.navSteps.getOrNull(WatchHubEngine.navStepIdx)
                    if (WatchHubEngine.navActive && st != null) {
                        val distStr = if (WatchHubEngine.navDistToNextM >= 1000) {
                            String.format(Locale.US, "%.1f km", WatchHubEngine.navDistToNextM / 1000.0)
                        } else {
                            "${WatchHubEngine.navDistToNextM} m"
                        }
                        box.addView(TextView(this).apply {
                            text = distStr
                            setTextColor(getColor(R.color.accent_bright))
                            textSize = 32f
                            setTypeface(null, Typeface.BOLD)
                            gravity = Gravity.CENTER
                            setPadding(0, dp(10), 0, dp(2))
                        })
                        box.addView(makeSubText(st.instruction, Color.WHITE).apply { gravity = Gravity.CENTER })
                        box.addView(makeSubText("Bước ${WatchHubEngine.navStepIdx + 1}/${WatchHubEngine.navSteps.size} • Tự động rung ntfy khi còn ~150m & ~40m trước ngã rẽ").apply {
                            gravity = Gravity.CENTER
                        })
                    } else {
                        val syncHint = when {
                            !hasNotifPerm -> "⚠️ Cần bật quyền \"Truy cập thông báo\" cho Redmi Watch Hub để đồng bộ trực tiếp với Google Maps."
                            !listenerLive -> "🟡 Dịch vụ đọc thông báo vừa khởi động lại sau cập nhật — bấm nút \"Sync từ Google Maps\" bên dưới để kết nối ngay!"
                            else -> "🟢 Đã sẵn sàng đồng bộ trực tiếp Google Maps! Bấm \"Sync từ Google Maps\" nếu Maps đang dẫn đường, hoặc bấm \"Mở Google Maps\" để bắt đầu lộ trình."
                        }
                        box.addView(makeSubText(syncHint))
                    }
                }

                val row = makeRow()
                row.addView(makeBtn("Sync từ Google Maps", true) {
                    if (!isNotificationListenerEnabled()) {
                        Toast.makeText(this@MainActivity, "Hãy bật Truy cập thông báo cho Redmi Watch Hub trước!", Toast.LENGTH_LONG).show()
                        openNotificationListenerSettings()
                        return@makeBtn
                    }
                    WatchHubEngine.setGoogleMapsLiveSync(true)
                    val (ok, msg) = MusicNotificationListener.syncFromGoogleMapsNow(this@MainActivity)
                    Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                    if (!ok && !MusicNotificationListener.isConnected) {
                        // Retry after requestRebind completes
                        uiHandler.postDelayed({
                            if (isFinishing || isDestroyed) return@postDelayed
                            val (ok2, msg2) = MusicNotificationListener.syncFromGoogleMapsNow(this@MainActivity)
                            if (ok2) {
                                Toast.makeText(this@MainActivity, msg2, Toast.LENGTH_SHORT).show()
                            } else if (!MusicNotificationListener.isConnected) {
                                Toast.makeText(this@MainActivity, "HyperOS chưa kích hoạt lại Listener — hãy tắt rồi bật lại công tắc Redmi Watch Hub trong Truy cập thông báo!", Toast.LENGTH_LONG).show()
                                openNotificationListenerSettings()
                            } else {
                                Toast.makeText(this@MainActivity, msg2, Toast.LENGTH_LONG).show()
                            }
                        }, 900L)
                    }
                })
                row.addView(makeBtn("Mở Google Maps", false) {
                    val dest = WatchHubEngine.navDestination.trim()
                    if (dest.isNotBlank()) {
                        val q = Uri.encode(dest)
                        runCatching {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q")))
                        }.onFailure {
                            runCatching {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://maps.google.com/?q=$q")))
                            }.onFailure {
                                Toast.makeText(this@MainActivity, "Không tìm thấy Google Maps hoặc trình duyệt.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    } else {
                        val launchMaps = packageManager.getLaunchIntentForPackage(MusicNotificationListener.PKG_GOOGLE_MAPS)
                        if (launchMaps != null) {
                            startActivity(launchMaps)
                        } else {
                            runCatching {
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")))
                            }.onFailure {
                                Toast.makeText(this@MainActivity, "Chưa cài ứng dụng Google Maps trên máy.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                })
                box.addView(row)

                val r2 = makeRow()
                r2.addView(makeBtn(if (WatchHubEngine.navActive) "Đổi điểm đến" else "Nhập điểm đến", false) { showStartNavDialog() })
                if (WatchHubEngine.navActive || WatchHubEngine.gmapsLiveActive) {
                    r2.addView(makeBtn("Dừng", false) { WatchHubEngine.stopNavigation() })
                } else {
                    r2.addView(makeBtn("Thông báo Maps", false) {
                        PermissionCenter.openAppNotificationSettings(this@MainActivity, MusicNotificationListener.PKG_GOOGLE_MAPS)
                    })
                }
                box.addView(r2)

                val r3 = makeRow()
                if (!hasNotifPerm) {
                    r3.addView(makeBtn("Bật quyền Truy cập thông báo", true) { openNotificationListenerSettings() })
                } else {
                    r3.addView(makeBtn(
                        if (WatchHubEngine.gmapsLiveSyncEnabled) "Tự động Sync Maps: BẬT" else "Tự động Sync Maps: TẮT",
                        false
                    ) {
                        WatchHubEngine.setGoogleMapsLiveSync(!WatchHubEngine.gmapsLiveSyncEnabled)
                    })
                }
                box.addView(r3)
            }

            WatchMode.MUSIC_PASS -> {
                box.addView(makeCardHeader("Nhạc điện thoại (Tính năng gốc)", "Spotify • YouTube Music • Zing MP3 • TikTok", R.drawable.ic_app_music, "#F43F5E"))
                box.addView(makeGuideBar("⏮ Bài trước  •  ⏯ Phát / Dừng  •  ⏭ Bài tiếp  •  Bấm 5 lần ⏯ về Menu"))
                val status = if (WatchHubEngine.musicPlaying) "▶ Đang phát" else "⏸ Tạm dừng"
                val nowPlaying = if (WatchHubEngine.musicTitle.isNotBlank()) {
                    "Đang phát: ${WatchHubEngine.musicTitle} — ${WatchHubEngine.musicArtist} ($status)"
                } else "Chưa có nhạc đang phát — mở app nhạc trước"
                box.addView(makeSubText(nowPlaying, getColor(R.color.cyan)))
                box.addView(makeSubText("Lệnh gần nhất: ${WatchHubEngine.musicLastAction}", getColor(R.color.text_muted)))
                val r1 = makeRow()
                r1.addView(makeBtn("Bài trước", false) { WatchHubEngine.handleButton("prev", "app") })
                r1.addView(makeBtn("Phát / Dừng", true) { WatchHubEngine.handleButton("center", "app") })
                r1.addView(makeBtn("Bài tiếp", false) { WatchHubEngine.handleButton("next", "app") })
                box.addView(r1)
                val r2 = makeRow()
                r2.addView(makeBtn("Nhường hẳn màn hình cho App Nhạc (Tạm dừng Hub)", false) {
                    if (WatchHubEngine.isServiceRunning) {
                        stopService(Intent(this, Watch5BridgeService::class.java))
                        Toast.makeText(this, "Đã nhường quyền Media gốc cho Spotify/YT Music!", Toast.LENGTH_SHORT).show()
                    }
                })
                box.addView(r2)
            }

            WatchMode.TELEPROMPTER -> {
                val total = WatchHubEngine.teleprompterCues.size.coerceAtLeast(1)
                val curIdx = WatchHubEngine.teleprompterIdx.coerceIn(0, total - 1)
                val curCue = WatchHubEngine.teleprompterCues.getOrNull(curIdx) ?: ""
                box.addView(makeCardHeader("Nhắc ý Thuyết trình (${curIdx + 1}/$total)", if (WatchHubEngine.teleprompterSyncPcSlide) "Đồng bộ chuyển Slide PC • Đẩy chữ to qua ntfy" else "Chế độ độc lập 4G • Đẩy chữ to qua ntfy", R.drawable.ic_mac_mic, "#F59E0B"))
                box.addView(makeGuideBar("⏮ Ý trước (+Lùi Slide)  •  ⏯ Đọc ntfy  •  ⏭ Ý tiếp (+Tiếp Slide)"))
                box.addView(makeSubText(curCue, getColor(R.color.text_primary)))
                val r1 = makeRow()
                r1.addView(makeBtn("⏮ Ý trước", false) { WatchHubEngine.handleButton("prev", "app") })
                r1.addView(makeBtn("⏯ Đẩy ntfy", true) { WatchHubEngine.handleButton("center", "app") })
                r1.addView(makeBtn("⏭ Ý tiếp", false) { WatchHubEngine.handleButton("next", "app") })
                box.addView(r1)
                val r2 = makeRow()
                r2.addView(makeBtn("Sửa dàn ý & Đồng bộ Slide PC", false) { showTeleprompterEditorDialog() })
                box.addView(r2)
            }

            WatchMode.WATCHFACE_GAME -> {
                val isDodge = WatchHubEngine.wfGameSubMode == "dodge"
                if (!isDodge) {
                    val stage = WatchHubEngine.getPetStage()
                    val stageName = WatchHubEngine.getPetStageName(stage)
                    val xpTarget = WatchHubEngine.getPetXpTarget()
                    val xpPct = (WatchHubEngine.wfPetXp * 100 / xpTarget.coerceAtLeast(1)).coerceIn(0, 100)
                    box.addView(makeCardHeader("Game Hình Nền: ${WatchHubEngine.wfPetName}", "LV${WatchHubEngine.wfPetLevel} • $stageName • ${WatchHubEngine.wfPetCoins} Xu", R.drawable.ic_nav_faces, "#BAFB66"))
                    box.addView(makeGuideBar("Media Controller: ⏮ Cho ăn  •  ⏯ Chơi/Luyện  •  ⏭ Ngủ  •  Chạm hình nền để vuốt ve!"))
                    box.addView(makeRoundedBar("Độ no (Đói)", "${WatchHubEngine.wfPetHunger}%", WatchHubEngine.wfPetHunger, R.drawable.bg_progress_green))
                    box.addView(makeRoundedBar("Độ vui", "${WatchHubEngine.wfPetHappy}%", WatchHubEngine.wfPetHappy, R.drawable.bg_progress_green))
                    box.addView(makeRoundedBar("Năng lượng", "${WatchHubEngine.wfPetEnergy}%", WatchHubEngine.wfPetEnergy, R.drawable.bg_progress_red))
                    box.addView(makeRoundedBar("Kinh nghiệm LV${WatchHubEngine.wfPetLevel}", "${WatchHubEngine.wfPetXp} / $xpTarget XP", xpPct, R.drawable.bg_progress_green))
                    box.addView(makeSubText(WatchHubEngine.wfPetLastMsg, getColor(R.color.cyan)))

                    val r1 = makeRow()
                    r1.addView(makeBtn("⏮ Cho ăn", false) { WatchHubEngine.handleButton("prev", "app") })
                    r1.addView(makeBtn("⏯ Chơi/Luyện", true) { WatchHubEngine.handleButton("center", "app") })
                    r1.addView(makeBtn("⏭ Ngủ", false) { WatchHubEngine.handleButton("next", "app") })
                    box.addView(r1)

                    val r2 = makeRow()
                    r2.addView(makeBtn("Xuất hình nền đồng hồ (.bin)", true) {
                        val isLite = WatchHubEngine.watchModel == WatchDeviceModel.RW5L
                        val bmp = Gen2WatchfaceStudio.renderPetWatchfaceBitmap(
                            isLite = isLite,
                            petName = WatchHubEngine.wfPetName,
                            level = WatchHubEngine.wfPetLevel,
                            stage = stage,
                            stageName = stageName,
                            hunger = WatchHubEngine.wfPetHunger,
                            happy = WatchHubEngine.wfPetHappy,
                            energy = WatchHubEngine.wfPetEnergy,
                            dodgeBest = WatchHubEngine.wfDodgeBest
                        )
                        showWatchfaceExportDialog(bmp, "${WatchHubEngine.wfPetName} LV${WatchHubEngine.wfPetLevel}", "CyberPet_LV${WatchHubEngine.wfPetLevel}.bin", isLite)
                    })
                    box.addView(r2)

                    val r3 = makeRow()
                    r3.addView(makeBtn("Đổi sang Né Thiên Thạch", false) { WatchHubEngine.setWatchfaceGameSubMode("dodge") })
                    r3.addView(makeBtn("Đổi tên", false) { showRenamePetDialog() })
                    r3.addView(makeBtn("Ấp lại", false) { WatchHubEngine.resetWatchfaceGame() })
                    box.addView(r3)
                } else {
                    box.addView(makeCardHeader("Game Hình Nền: Né Thiên Thạch", "Điểm: ${WatchHubEngine.wfDodgeScore} • Kỷ lục: ${WatchHubEngine.wfDodgeBest} • Tia laser: ${WatchHubEngine.wfDodgeBlasts}/3", R.drawable.ic_nav_faces, "#6DE4F5"))
                    box.addView(makeGuideBar("Media Controller: ⏮ Sang Trái  •  ⏯ Bắn Laser / Chơi lại  •  ⏭ Sang Phải"))
                    box.addView(makeSubText(WatchHubEngine.wfDodgeLastMsg, getColor(R.color.cyan)))
                    val r1 = makeRow()
                    r1.addView(makeBtn("⏮ Trái", false) { WatchHubEngine.handleButton("prev", "app") })
                    r1.addView(makeBtn(if (WatchHubEngine.wfDodgeRunning) "⏯ Bắn Laser (${WatchHubEngine.wfDodgeBlasts})" else "⏯ Bắt đầu", true) { WatchHubEngine.handleButton("center", "app") })
                    r1.addView(makeBtn("⏭ Phải", false) { WatchHubEngine.handleButton("next", "app") })
                    box.addView(r1)
                    val r2 = makeRow()
                    r2.addView(makeBtn("Về chế độ Nuôi Rồng Hình Nền", false) { WatchHubEngine.setWatchfaceGameSubMode("pet") })
                    box.addView(r2)
                }
            }

            WatchMode.CALENDAR_NOTES -> {
                val allItems = WatchHubEngine.getCombinedAgendaItems()
                val lastSyncStr = if (WatchHubEngine.calLastSyncMs > 0L) {
                    "Đồng bộ: ${WatchHubEngine.formatCompactDateTime(WatchHubEngine.calLastSyncMs)}"
                } else {
                    "Chưa đồng bộ lịch máy"
                }
                val permTag = if (PhoneCalendarNotesSync.hasCalendarPermission(this)) "Lịch: Đã cấp quyền" else "Lịch: Chưa cấp quyền"
                box.addView(
                    makeCardHeader(
                        "Lịch & Ghi chú (${WatchHubEngine.syncedCalendarEvents.size} lịch • ${WatchHubEngine.hubNotes.size} ghi chú)",
                        "$lastSyncStr • $permTag • ${WatchHubEngine.calDaysAhead} ngày tới",
                        R.drawable.ic_app_cards,
                        "#38BDF8"
                    )
                )
                box.addView(makeGuideBar("⏮ Mục trước  •  ⏯ Đọc đủ ngày giờ qua ntfy  •  ⏭ Mục sau  •  Hoặc Share từ Notes/Keep!"))

                // Filter bar
                val filterRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(10), 0, dp(4))
                }
                val filters = listOf(
                    "all" to "Tất cả",
                    "calendar" to "Chỉ Lịch",
                    "notes" to "Ghi chú",
                    "pinned" to "Đã ghim"
                )
                filters.forEach { (key, lbl) ->
                    val active = WatchHubEngine.calNotesFilter == key
                    filterRow.addView(TextView(this).apply {
                        text = lbl
                        textSize = 11.5f
                        setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                        setTextColor(if (active) getColor(R.color.accent_bright) else getColor(R.color.text_secondary))
                        setBackgroundResource(if (active) R.drawable.bg_pill_live else R.drawable.bg_pill)
                        setPadding(dp(11), dp(6), dp(11), dp(6))
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { marginEnd = dp(6) }
                        setOnClickListener {
                            WatchHubEngine.saveCalendarNotesPrefs(filter = key)
                        }
                    })
                }
                box.addView(filterRow)

                // List of items showing FULL date & time
                if (allItems.isEmpty()) {
                    box.addView(
                        makeSubText(
                            "Chưa có lịch hẹn hoặc ghi chú nào.\n• Bấm \"Đồng bộ Lịch máy\" để kéo lịch trực tiếp từ Google Calendar / Lịch Xiaomi.\n• Bấm \"+ Ghi chú\" hoặc Chia sẻ (Share → Redmi Watch Hub) từ bất kỳ app ghi chú nào!"
                        )
                    )
                } else {
                    val activeIdx = WatchHubEngine.calNotesIdx.coerceIn(0, allItems.lastIndex)
                    allItems.take(12).forEachIndexed { idx, item ->
                        val isSelected = idx == activeIdx
                        val itemCard = LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL
                            setBackgroundResource(if (isSelected) R.drawable.bg_card_active else R.drawable.bg_well)
                            setPadding(dp(12), dp(10), dp(12), dp(10))
                            layoutParams = LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = dp(8) }
                            setOnClickListener {
                                WatchHubEngine.calNotesIdx = idx
                                WatchHubEngine.notifyChanged()
                            }

                            // Row 1: Full Date & Time + Category/Calendar Badge
                            addView(LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                addView(TextView(context).apply {
                                    text = "${if (item.isEvent) "📅" else if (item.pinned) "📌" else "📝"} ${item.headerDateTime}"
                                    setTextColor(if (item.isEvent) getColor(R.color.cyan) else getColor(R.color.accent_bright))
                                    textSize = 11.5f
                                    setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                                })
                                addView(TextView(context).apply {
                                    text = item.badge
                                    setTextColor(getColor(R.color.text_muted))
                                    textSize = 10.5f
                                })
                            })

                            // Row 2: Title
                            addView(TextView(context).apply {
                                text = item.title
                                setTextColor(if (item.done) getColor(R.color.text_muted) else Color.WHITE)
                                textSize = 14f
                                setTypeface(null, Typeface.BOLD)
                                setPadding(0, dp(4), 0, 0)
                            })

                            // Row 3: Body / location snippet
                            if (item.body.isNotBlank() && item.body != item.title) {
                                addView(TextView(context).apply {
                                    text = item.body
                                    setTextColor(getColor(R.color.text_secondary))
                                    textSize = 12f
                                    maxLines = 2
                                    setPadding(0, dp(2), 0, 0)
                                })
                            }

                            // Row 4: Quick actions
                            addView(LinearLayout(context).apply {
                                orientation = LinearLayout.HORIZONTAL
                                setPadding(0, dp(6), 0, 0)
                                addView(TextView(context).apply {
                                    text = "Đẩy ntfy"
                                    setTextColor(getColor(R.color.cyan))
                                    textSize = 11.5f
                                    setTypeface(null, Typeface.BOLD)
                                    setPadding(0, dp(4), dp(14), dp(2))
                                    setOnClickListener {
                                        WatchHubEngine.pushAgendaItemToWatch(item)
                                        Toast.makeText(context, "Đã đẩy lên đồng hồ!", Toast.LENGTH_SHORT).show()
                                    }
                                })
                                if (!item.isEvent) {
                                    val noteObj = WatchHubEngine.hubNotes.find { it.id == item.id }
                                    addView(TextView(context).apply {
                                        text = if (item.pinned) "Bỏ ghim" else "Ghim"
                                        setTextColor(getColor(R.color.accent_bright))
                                        textSize = 11.5f
                                        setPadding(0, dp(4), dp(14), dp(2))
                                        setOnClickListener { WatchHubEngine.toggleNotePin(item.id) }
                                    })
                                    addView(TextView(context).apply {
                                        text = if (item.done) "Chưa xong" else "✓ Xong"
                                        setTextColor(getColor(R.color.amber))
                                        textSize = 11.5f
                                        setPadding(0, dp(4), dp(14), dp(2))
                                        setOnClickListener { WatchHubEngine.toggleNoteDone(item.id) }
                                    })
                                    if (noteObj != null) {
                                        addView(TextView(context).apply {
                                            text = "Sửa"
                                            setTextColor(getColor(R.color.text_secondary))
                                            textSize = 11.5f
                                            setPadding(0, dp(4), dp(14), dp(2))
                                            setOnClickListener { showAddOrEditNoteDialog(noteObj) }
                                        })
                                    }
                                    addView(TextView(context).apply {
                                        text = "Xóa"
                                        setTextColor(getColor(R.color.danger))
                                        textSize = 11.5f
                                        setPadding(0, dp(4), dp(8), dp(2))
                                        setOnClickListener { WatchHubEngine.deleteNote(item.id) }
                                    })
                                }
                            })
                        }
                        box.addView(itemCard)
                    }
                }

                // Primary action row
                val r1 = makeRow()
                r1.addView(makeBtn("Đồng bộ Lịch máy", true) {
                    if (!PhoneCalendarNotesSync.hasCalendarPermission(this)) {
                        calendarPermLauncher.launch(Manifest.permission.READ_CALENDAR)
                    } else {
                        syncDeviceCalendarNow(showToast = true)
                    }
                })
                r1.addView(makeBtn("+ Ghi chú", false) { showAddOrEditNoteDialog(null) })
                box.addView(r1)

                // Secondary sync & customize row
                val r2 = makeRow()
                r2.addView(makeBtn("Thư mục .md/.txt", false) {
                    if (WatchHubEngine.calNotesFolderUri.isNotBlank()) {
                        AlertDialog.Builder(this)
                            .setTitle("Đồng bộ thư mục Ghi chú (.md/.txt)")
                            .setItems(arrayOf("Quét cập nhật lại thư mục hiện tại", "Chọn thư mục ghi chú mới")) { _, which ->
                                if (which == 0) syncNotesFolderNow(showToast = true)
                                else notesFolderPickerLauncher.launch(null)
                            }
                            .show()
                    } else {
                        notesFolderPickerLauncher.launch(null)
                    }
                })
                r2.addView(makeBtn("Dán Clipboard", false) { pasteNoteFromClipboard() })
                r2.addView(makeBtn("Tùy biến", false) { showCustomizeCalendarNotesDialog() })
                box.addView(r2)

                // Export to .bin watchface row
                val r3 = makeRow()
                r3.addView(makeBtn("Xuất Lịch & Ghi chú làm mặt ĐH (.bin)", false) {
                    val isLite = WatchHubEngine.watchModel == WatchDeviceModel.RW5L
                    val bmp = Gen2WatchfaceStudio.renderAgendaNotesWatchfaceBitmap(
                        isLite = isLite,
                        items = WatchHubEngine.getCombinedAgendaItems()
                    )
                    showWatchfaceExportDialog(bmp, "Lich & Ghi chu", "AgendaNotes_Watch5.bin", isLite)
                })
                box.addView(r3)
            }
        }
    }

    private fun renderAppsBentoGrid() {
        val container = b.appsBentoContainer
        container.removeAllViews()

        for (pair in appTiles.chunked(2)) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            }
            pair.forEachIndexed { colIdx, tile ->
                val active = WatchHubEngine.mode == tile.mode
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(if (active) R.drawable.bg_card_active else R.drawable.bg_card)
                    setPadding(dp(15), dp(15), dp(15), dp(15))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (colIdx == 0) marginEnd = dp(6) else marginStart = dp(6)
                    }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        WatchHubEngine.selectMode(tile.mode)
                        b.bottomNav.selectedItemId = R.id.nav_watch
                    }

                    // Top row: squircle icon badge + active indicator dot
                    val topRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        addView(makeIconBadge(tile.iconRes, tile.tintHex, 42, 20))
                        addView(View(context).apply {
                            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                        })
                        if (active) {
                            addView(TextView(context).apply {
                                text = "ĐANG BẬT"
                                textSize = 9f
                                setTypeface(null, Typeface.BOLD)
                                setTextColor(getColor(R.color.accent_bright))
                                setBackgroundResource(R.drawable.bg_pill_live)
                                setPadding(dp(7), dp(3), dp(7), dp(3))
                            })
                        }
                    }
                    addView(topRow)

                    addView(TextView(context).apply {
                        text = tile.title
                        setTextColor(if (active) getColor(R.color.accent_bright) else getColor(R.color.text_primary))
                        textSize = 15f
                        setTypeface(null, Typeface.BOLD)
                        setPadding(0, dp(12), 0, dp(3))
                    })
                    addView(TextView(context).apply {
                        text = tile.desc
                        setTextColor(getColor(R.color.text_muted))
                        textSize = 12f
                        maxLines = 2
                    })
                }
                row.addView(card)
            }
            container.addView(row)
        }
    }

    private fun buildMacroDeckPad() {
        val container = b.macroDeckContainer
        container.removeAllViews()
        for ((rIdx, trio) in macroTiles.chunked(3).withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }
            trio.forEachIndexed { cIdx, m ->
                val idx = rIdx * 3 + cIdx
                val pad = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setBackgroundResource(R.drawable.bg_card)
                    setPadding(dp(8), dp(14), dp(8), dp(14))
                    layoutParams = LinearLayout.LayoutParams(0, dp(98), 1f).apply {
                        if (cIdx > 0) marginStart = dp(5)
                        if (cIdx < 2) marginEnd = dp(5)
                    }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        WatchHubEngine.executeMacro(idx)
                        Toast.makeText(context, "Đang gửi: ${m.title}", Toast.LENGTH_SHORT).show()
                    }
                    addView(makeIconBadge(m.iconRes, m.tintHex, 38, 19))
                    addView(TextView(context).apply {
                        text = m.title
                        setTextColor(getColor(R.color.text_secondary))
                        textSize = 11.5f
                        setTypeface(null, Typeface.BOLD)
                        gravity = Gravity.CENTER
                        maxLines = 2
                        setPadding(0, dp(9), 0, 0)
                    })
                }
                row.addView(pad)
            }
            container.addView(row)
        }
    }

    private fun showAskGeminiDialog() {
        val input = EditText(this).apply {
            hint = "VD: Tóm tắt 3 quy luật phép biện chứng..."
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        AlertDialog.Builder(this)
            .setTitle("Hỏi Gemini (${WatchHubEngine.geminiModel}) → ntfy")
            .setView(input)
            .setPositiveButton("Hỏi & Bắn ntfy") { _, _ ->
                WatchHubEngine.selectMode(WatchMode.AI_FEED, announce = false)
                WatchHubEngine.askGemini4G(input.text.toString())
                b.bottomNav.selectedItemId = R.id.nav_watch
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showEditQuickAiDialog() {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(4))
        }
        val etL1 = EditText(this).apply { hint = "Tên nút AI #1 (Nút Trái ⏮)"; setText(WatchHubEngine.quickAi1Label) }
        val etP1 = EditText(this).apply { hint = "Câu hỏi AI #1"; setText(WatchHubEngine.quickAi1Prompt); minLines = 2 }
        val etL2 = EditText(this).apply { hint = "Tên nút AI #2 (Nút Giữa ⏯)"; setText(WatchHubEngine.quickAi2Label) }
        val etP2 = EditText(this).apply { hint = "Câu hỏi AI #2"; setText(WatchHubEngine.quickAi2Prompt); minLines = 2 }
        wrap.addView(etL1); wrap.addView(etP1); wrap.addView(etL2); wrap.addView(etP2)

        AlertDialog.Builder(this)
            .setTitle("Cài đặt 2 nút hỏi nhanh AI → ntfy")
            .setView(wrap)
            .setPositiveButton("Lưu") { _, _ ->
                WatchHubEngine.saveQuickAiButtons(etL1.text.toString(), etP1.text.toString(), etL2.text.toString(), etP2.text.toString())
                Toast.makeText(this, "Đã lưu 2 nút AI nhanh!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showAddWebhookDialog() {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(4))
        }
        val etName = EditText(this).apply { hint = "Tên (VD: Bật đèn phòng)" }
        val etUrl = EditText(this).apply { hint = "URL (http://homeassistant.local:8123/api/webhook/...)" }
        wrap.addView(etName); wrap.addView(etUrl)
        AlertDialog.Builder(this)
            .setTitle("Thêm Webhook / Home Assistant")
            .setView(wrap)
            .setPositiveButton("Thêm") { _, _ ->
                WatchHubEngine.addWebhook(etName.text.toString(), etUrl.text.toString(), "POST")
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showStartNavDialog() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            gpsPermLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            Toast.makeText(this, "Hãy cấp quyền Vị trí để dẫn đường GPS!", Toast.LENGTH_LONG).show()
            return
        }
        val input = EditText(this).apply {
            hint = "VD: Chợ Bến Thành, Sân bay Tân Sơn Nhất..."
            setText(WatchHubEngine.navDestination)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        AlertDialog.Builder(this)
            .setTitle("Chỉ đường qua thông báo ntfy")
            .setMessage("Nhập địa điểm cần đến. Khi chạy nền, app sẽ tự động báo trước ~150m và lúc cần rẽ bằng tiếng Việt có dấu!")
            .setView(input)
            .setPositiveButton("Bắt đầu dẫn đường") { _, _ ->
                if (!WatchHubEngine.isServiceRunning) {
                    val i = Intent(this, Watch5BridgeService::class.java).apply { action = Watch5BridgeService.ACTION_START }
                    ContextCompat.startForegroundService(this, i)
                }
                WatchHubEngine.selectMode(WatchMode.NAVIGATION, announce = false)
                WatchHubEngine.startNavigation(input.text.toString(), this)
            }
            .setNeutralButton("📋 Copy từ Google Maps / Clipboard") { _, _ ->
                try {
                    val clip = getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                    val clipText = clip?.primaryClip?.getItemAt(0)?.text?.toString()?.trim() ?: ""
                    if (clipText.isBlank()) {
                        Toast.makeText(this, "Không tìm thấy địa chỉ nào trong Clipboard!", Toast.LENGTH_LONG).show()
                        AlertDialog.Builder(this)
                            .setTitle("Không có dữ liệu trong Clipboard")
                            .setMessage("Hãy mở Google Maps, chọn điểm đến và bấm \"Chia sẻ\" -> \"Sao chép địa chỉ\" rồi quay lại bấm nút \"Copy từ Clipboard\" này nhé!")
                            .setPositiveButton("Đã hiểu", null)
                            .show()
                    } else {
                        input.setText(clipText)
                        Toast.makeText(this, "Đã nạp địa chỉ từ Clipboard: $clipText", Toast.LENGTH_SHORT).show()
                        if (!WatchHubEngine.isServiceRunning) {
                            val i = Intent(this, Watch5BridgeService::class.java).apply { action = Watch5BridgeService.ACTION_START }
                            ContextCompat.startForegroundService(this, i)
                        }
                        WatchHubEngine.selectMode(WatchMode.NAVIGATION, announce = false)
                        WatchHubEngine.startNavigation(clipText, this)
                    }
                } catch (e: Exception) {
                    Toast.makeText(this, "Lỗi đọc Clipboard: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showAddReminderDialog() {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(4))
        }
        val etTime = EditText(this).apply { hint = "Giờ HH:MM (VD: 20:30)"; setText("20:00") }
        val etTitle = EditText(this).apply { hint = "Tiêu đề (VD: Uống nước / Học IELTS)" }
        val etMsg = EditText(this).apply { hint = "Nội dung chi tiết (tùy chọn)" }
        wrap.addView(etTime); wrap.addView(etTitle); wrap.addView(etMsg)
        AlertDialog.Builder(this)
            .setTitle("Thêm lịch nhắc tự động (ntfy)")
            .setView(wrap)
            .setPositiveButton("Lưu lịch") { _, _ ->
                val ok = WatchHubEngine.addReminder(etTime.text.toString(), etTitle.text.toString(), etMsg.text.toString(), true)
                if (!ok) {
                    Toast.makeText(this, "Giờ không hợp lệ! Hãy nhập dạng HH:MM (VD: 08:30 hoặc 20:00).", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showWatchModelPicker() {
        val models = WatchDeviceModel.values()
        val labels = models.map { "${it.label} (${it.res})" }.toTypedArray()
        val curIdx = models.indexOf(WatchHubEngine.watchModel).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Chọn dòng Redmi Watch của bạn")
            .setSingleChoiceItems(labels, curIdx) { dialog, which ->
                val chosen = models[which]
                WatchHubEngine.saveWatchModel(chosen)
                selectedFaceFilter = if (chosen == WatchDeviceModel.OTHER) "all" else chosen.id
                renderAll()
                dialog.dismiss()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun renderWatchfacesTab() {
        // 1. Model filter chips
        val strip = b.faceModelFilterStrip
        strip.removeAllViews()
        val filters = listOf(
            "all" to "Tất cả",
            "rw3a" to "Watch 3 Active",
            "rw5a" to "Watch 5 Active",
            "rw5l" to "Watch 5 Lite",
            "rw6a" to "Watch 6 Active"
        )
        filters.forEach { (fid, flabel) ->
            val active = selectedFaceFilter == fid
            strip.addView(TextView(this).apply {
                text = flabel
                textSize = 12f
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (active) getColor(R.color.accent_bright) else getColor(R.color.text_secondary))
                setBackgroundResource(if (active) R.drawable.bg_pill_live else R.drawable.bg_pill)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
                setOnClickListener {
                    selectedFaceFilter = fid
                    renderWatchfacesTab()
                }
            })
        }

        val box = b.watchfacesContainer
        box.removeAllViews()

        val rel = AppUpdater.latestRelease
        val allFaces = if (rel != null && rel.watchfaces.isNotEmpty()) {
            rel.watchfaces
        } else {
            val baseDl = "https://github.com/${AppUpdater.REPO_OWNER}/${AppUpdater.REPO_NAME}/releases/latest/download"
            listOf(
                WatchfaceAsset("CyberDragonProMax_v2.bin", "CyberDragon V2 — Watch 5 Active", "Rồng 5 cấp • CAL/BAT/BPM • Thứ/Ngày VN • °C • SPO2/STEP/HR", "$baseDl/CyberDragonProMax_v2.bin", 19232L, "v2.5.0", "rw5a", "Watch 5 Active • 320×385"),
                WatchfaceAsset("CyberDragonV2_Watch3Active.bin", "CyberDragon V2 — Watch 3 Active", "Rồng 5 cấp • CAL/BAT/BPM • Thứ/Ngày VN • °C", "$baseDl/CyberDragonV2_Watch3Active.bin", 26344L, "v2.5.0", "rw3a", "Watch 3 Active • 240×280"),
                WatchfaceAsset("CyberDragonV2_Watch5Lite.bin", "CyberDragon V2 — Watch 5 Lite", "Rồng 5 cấp • CAL/BAT/BPM • Thứ/Ngày VN • °C • SPO2/STEP/HR", "$baseDl/CyberDragonV2_Watch5Lite.bin", 26544L, "v2.5.0", "rw5l", "Watch 5 Lite • 410×502"),
                WatchfaceAsset("CyberDragonV2_Watch6Active.bin", "CyberDragon V2 — Watch 6 Active", "Rồng 5 cấp • CAL/BAT/BPM • Thứ/Ngày VN • °C • SPO2/STEP/HR", "$baseDl/CyberDragonV2_Watch6Active.bin", 17115L, "v2.5.0", "rw6a", "Watch 6 Active • 390×450")
            )
        }

        val faces = if (selectedFaceFilter == "all") allFaces else allFaces.filter { it.modelId == selectedFaceFilter || it.modelId == "all" }
        b.tvFacesHint.text = "Hiển thị ${faces.size}/${allFaces.size} mặt đồng hồ • Chọn đúng dòng máy để đảm bảo đúng độ phân giải màn hình."

        if (faces.isEmpty()) {
            box.addView(makeSubText("Chưa có mặt đồng hồ nào cho bộ lọc này. Chọn \"Tất cả\" hoặc bấm Làm mới."))
            return
        }

        faces.forEach { face ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card)
                setPadding(dp(16), dp(16), dp(16), dp(16))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }

                addView(makeCardHeader(face.title, "${face.modelBadge} • ${AppUpdater.formatSizeKb(face.sizeBytes)}", R.drawable.ic_nav_faces, "#10B981"))
                addView(makeSubText("${face.subtitle}\nFile: ${face.fileName}", getColor(R.color.text_secondary)))

                val row = makeRow()
                row.addView(makeBtn("Lưu vào Downloads", true) {
                    Toast.makeText(context, "Đang tải ${face.fileName}...", Toast.LENGTH_SHORT).show()
                    AppUpdater.downloadWatchfaceBin(context, face, saveToDownloads = true) { label, _, err ->
                        if (err != null) {
                            Toast.makeText(context, "Lỗi tải: $err", Toast.LENGTH_LONG).show()
                        } else {
                            Toast.makeText(context, label ?: "Đã lưu xong!", Toast.LENGTH_LONG).show()
                        }
                    }
                })
                row.addView(makeBtn("Nạp qua Notify", false) {
                    Toast.makeText(context, "Đang tải ${face.fileName}...", Toast.LENGTH_SHORT).show()
                    AppUpdater.downloadWatchfaceBin(context, face, saveToDownloads = true) { _, file, err ->
                        if (err != null || file == null) {
                            Toast.makeText(context, "Lỗi tải: ${err ?: "Thất bại"}", Toast.LENGTH_LONG).show()
                        } else {
                            val msg = AppUpdater.openWatchfaceFile(context, file)
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    }
                })
                addView(row)
            }
            box.addView(card)
        }
    }

    private fun renderRemindersCard() {
        val box = b.reminderListContainer
        box.removeAllViews()
        if (WatchHubEngine.reminders.isEmpty()) {
            box.addView(makeSubText("Chưa có lịch nhắc nào trên điện thoại. Bạn cũng có thể tạo lịch trên Laptop (http://localhost:3456/muse)."))
            return
        }
        WatchHubEngine.reminders.forEach { r ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_well)
                setPadding(dp(12), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                alpha = if (r.enabled) 1f else 0.5f

                addView(TextView(context).apply {
                    text = r.time
                    setTextColor(getColor(R.color.cyan))
                    textSize = 14f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(0, 0, dp(10), 0)
                })
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    addView(TextView(context).apply {
                        text = r.title
                        setTextColor(getColor(R.color.text_primary))
                        textSize = 13f
                        setTypeface(null, Typeface.BOLD)
                    })
                    if (r.message.isNotBlank()) {
                        addView(TextView(context).apply {
                            text = r.message
                            setTextColor(getColor(R.color.text_muted))
                            textSize = 11.5f
                        })
                    }
                })
                addView(TextView(context).apply {
                    text = if (r.enabled) "Tắt" else "Bật"
                    setTextColor(getColor(R.color.accent_bright))
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    setOnClickListener {
                        WatchHubEngine.toggleReminder(r.id)
                        Toast.makeText(context, if (r.enabled) "Đã bật nhắc" else "Đã tắt nhắc", Toast.LENGTH_SHORT).show()
                    }
                })
                addView(TextView(context).apply {
                    text = "Xóa"
                    setTextColor(getColor(R.color.danger))
                    textSize = 12f
                    setPadding(dp(8), dp(6), dp(6), dp(6))
                    setOnClickListener { WatchHubEngine.deleteReminder(r.id); Toast.makeText(context, "Đã xóa nhắc", Toast.LENGTH_SHORT).show() }
                })
            }
            box.addView(row)
        }
    }

    private fun renderBatteryAndTimetableUi() {
        val batNow = if (WatchHubEngine.phoneBatteryPct >= 0) {
            " • Pin hiện tại: ${WatchHubEngine.phoneBatteryPct}%${if (WatchHubEngine.phoneCharging) " (Đang sạc)" else ""}"
        } else ""
        b.tvBatteryAlertInfo.text = "Báo lên đồng hồ khi sạc >= ${WatchHubEngine.batteryHighPct}% hoặc tụt <= ${WatchHubEngine.batteryLowPct}%$batNow"

        val ttBox = b.timetableListContainer
        ttBox.removeAllViews()
        if (WatchHubEngine.timetable.isEmpty()) {
            ttBox.addView(makeSubText("Chưa có môn học nào. Bấm + Thêm môn học hoặc Nhập file .ICS từ Google Calendar để tự nhắc trước 10 phút qua ntfy."))
            return
        }
        WatchHubEngine.timetable.forEach { item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundResource(R.drawable.bg_well)
                setPadding(dp(12), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    val timeTxt = String.format(Locale.US, "%02d:%02d", item.hour, item.minute)
                    val roomTxt = if (item.room.isNotBlank()) " • Phòng ${item.room}" else ""
                    addView(TextView(context).apply {
                        text = "${WatchHubEngine.dayOfWeekLabel(item.dayOfWeek)} $timeTxt — ${item.subject}"
                        setTextColor(getColor(R.color.text_primary))
                        textSize = 13f
                        setTypeface(null, Typeface.BOLD)
                    })
                    addView(TextView(context).apply {
                        text = "Nhắc trước ${item.leadMinutes} phút qua ntfy$roomTxt"
                        setTextColor(getColor(R.color.text_muted))
                        textSize = 11.5f
                    })
                })
                addView(TextView(context).apply {
                    text = "Xóa"
                    setTextColor(getColor(R.color.danger))
                    textSize = 12f
                    setPadding(dp(8), dp(6), dp(6), dp(6))
                    setOnClickListener { WatchHubEngine.deleteTimetableEntry(item.id); Toast.makeText(context, "Đã xóa môn học", Toast.LENGTH_SHORT).show() }
                })
            }
            ttBox.addView(row)
        }
    }

    // ==================== OFFLINE WATCHFACE STUDIO (VIETQR / QR / PHOTO -> .BIN) ====================

    private fun showVietQrStudioDialog() {
        val scroll = android.widget.ScrollView(this)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(8))
        }
        scroll.addView(wrap)

        var selectedBankIdx = 0
        val btnPickBank = MaterialButton(this).apply {
            text = "Ngân hàng: ${Gen2WatchfaceStudio.VN_BANKS[0].displayName}"
            isAllCaps = false
        }
        btnPickBank.setOnClickListener {
            val labels = Gen2WatchfaceStudio.VN_BANKS.map { "${it.shortName} — ${it.displayName}" }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Chọn ngân hàng (NAPAS VietQR)")
                .setItems(labels) { _, which ->
                    selectedBankIdx = which
                    btnPickBank.text = "Ngân hàng: ${Gen2WatchfaceStudio.VN_BANKS[which].displayName}"
                }
                .show()
        }

        val etAcc = EditText(this).apply { hint = "Số tài khoản (VD: 0987654321)"; inputType = android.text.InputType.TYPE_CLASS_TEXT }
        val etName = EditText(this).apply { hint = "Tên chủ TK hiển thị dưới QR (VD: MINH QUAN)" }
        val etAmt = EditText(this).apply { hint = "Số tiền cố định VNĐ (để trống = người quét tự nhập)"; inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        val btnScanGallery = MaterialButton(this).apply {
            text = "Hoặc quét từ ảnh QR Ngân hàng có sẵn trong máy"
            isAllCaps = false
        }

        wrap.addView(btnPickBank)
        wrap.addView(etAcc)
        wrap.addView(etName)
        wrap.addView(etAmt)
        wrap.addView(btnScanGallery)

        val dlg = AlertDialog.Builder(this)
            .setTitle("Tạo Mặt Đồng Hồ VietQR (.bin)")
            .setMessage("Mã VietQR tạo 100% offline chuẩn NAPAS — không gửi số tài khoản lên mạng.")
            .setView(scroll)
            .setPositiveButton("Xem trước & Tạo .bin") { _, _ ->
                val bank = Gen2WatchfaceStudio.VN_BANKS[selectedBankIdx]
                val acc = etAcc.text.toString().trim()
                if (acc.isBlank()) {
                    Toast.makeText(this, "Vui lòng nhập số tài khoản!", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val payload = Gen2WatchfaceStudio.buildVietQrPayload(bank.bin, acc, etAmt.text.toString())
                val footer = etName.text.toString().trim().ifBlank { acc }
                val isLite = WatchHubEngine.watchModel == WatchDeviceModel.RW5L
                val bmp = Gen2WatchfaceStudio.renderQrWatchfaceBitmap(
                    isLite = isLite,
                    qrPayload = payload,
                    headerLabel = "VIETQR • ${bank.shortName}",
                    footerLabel = footer,
                    accentColor = Color.parseColor("#10B981")
                )
                showWatchfaceExportDialog(bmp, "VietQR ${bank.shortName}", "VietQR_${bank.shortName}.bin", isLite)
            }
            .setNegativeButton("Đóng", null)
            .create()

        btnScanGallery.setOnClickListener {
            pendingQrScanCallback = { scannedPayload ->
                dlg.dismiss()
                val footer = etName.text.toString().trim().ifBlank { "QUET CHUYEN KHOAN" }
                val isLite = WatchHubEngine.watchModel == WatchDeviceModel.RW5L
                val bmp = Gen2WatchfaceStudio.renderQrWatchfaceBitmap(
                    isLite = isLite,
                    qrPayload = scannedPayload,
                    headerLabel = "VIETQR",
                    footerLabel = footer,
                    accentColor = Color.parseColor("#10B981")
                )
                showWatchfaceExportDialog(bmp, "VietQR Scan", "VietQR_Scanned.bin", isLite)
            }
            qrImagePickerLauncher.launch("image/*")
        }
        dlg.show()
    }

    private fun showCustomQrStudioDialog() {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(8))
        }
        var isWifi = true
        val btnToggle = MaterialButton(this).apply {
            text = "Loại: QR Wi-Fi (chạm để đổi sang QR Zalo / Link)"
            isAllCaps = false
        }
        val etField1 = EditText(this).apply { hint = "Tên Wi-Fi (SSID)" }
        val etField2 = EditText(this).apply { hint = "Mật khẩu Wi-Fi (để trống nếu không có pass)" }
        val etLabel = EditText(this).apply { hint = "Chú thích dưới mã QR (VD: WIFI NHA QUAN)" }

        btnToggle.setOnClickListener {
            isWifi = !isWifi
            if (isWifi) {
                btnToggle.text = "Loại: QR Wi-Fi (chạm để đổi sang QR Zalo / Link)"
                etField1.hint = "Tên Wi-Fi (SSID)"
                etField2.visibility = View.VISIBLE
                etLabel.hint = "Chú thích dưới mã QR (VD: WIFI NHA)"
            } else {
                btnToggle.text = "Loại: QR Zalo / Facebook / Link (chạm đổi Wi-Fi)"
                etField1.hint = "Dán link Zalo / Facebook / Website / Nội dung QR"
                etField2.visibility = View.GONE
                etLabel.hint = "Tiêu đề hiển thị (VD: ZALO MINH QUAN)"
            }
        }
        wrap.addView(btnToggle); wrap.addView(etField1); wrap.addView(etField2); wrap.addView(etLabel)

        AlertDialog.Builder(this)
            .setTitle("Tạo Mặt Đồng Hồ QR Wi-Fi / Zalo")
            .setView(wrap)
            .setPositiveButton("Xem trước & Tạo .bin") { _, _ ->
                val f1 = etField1.text.toString().trim()
                if (f1.isBlank()) {
                    Toast.makeText(this, "Vui lòng nhập nội dung QR!", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val payload = if (isWifi) Gen2WatchfaceStudio.buildWifiQrPayload(f1, etField2.text.toString()) else f1
                val header = if (isWifi) "WI-FI QR" else "QR LINK"
                val footer = etLabel.text.toString().trim().ifBlank { f1.take(22) }
                val isLite = WatchHubEngine.watchModel == WatchDeviceModel.RW5L
                val bmp = Gen2WatchfaceStudio.renderQrWatchfaceBitmap(
                    isLite = isLite,
                    qrPayload = payload,
                    headerLabel = header,
                    footerLabel = footer,
                    accentColor = Color.parseColor("#38BDF8")
                )
                val fname = if (isWifi) "WiFiQR_Watch5.bin" else "CustomQR_Watch5.bin"
                showWatchfaceExportDialog(bmp, header, fname, isLite)
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showPhotoStudioOptionsDialog(sourcePhoto: android.graphics.Bitmap) {
        val opts = arrayOf(
            "Ảnh cá nhân (Cắt vừa kín màn hình đồng hồ)",
            "Thời khóa biểu / Thẻ / Mã vạch (Giữ nguyên 100% khung ảnh)",
            "📋 Thời khóa biểu AI (Phân tích ảnh → bảng TKB → .bin)"
        )
        AlertDialog.Builder(this)
            .setTitle("Chọn kiểu hiển thị ảnh lên đồng hồ")
            .setItems(opts) { _, which ->
                when (which) {
                    0, 1 -> {
                        val fitCenter = (which == 1)
                        val isLite = WatchHubEngine.watchModel == WatchDeviceModel.RW5L
                        Toast.makeText(this, "Đang xử lý ảnh 240 màu chuẩn Gen2...", Toast.LENGTH_SHORT).show()
                        Thread {
                            val rendered = Gen2WatchfaceStudio.renderPhotoWatchfaceBitmap(isLite, sourcePhoto, fitCenter)
                            runOnUiThread {
                                val title = if (fitCenter) "MyTimetable" else "MyPhotoFace"
                                val fname = if (fitCenter) "Timetable_Watch5.bin" else "CustomPhoto_Watch5.bin"
                                showWatchfaceExportDialog(rendered, title, fname, isLite)
                            }
                        }.start()
                    }
                    2 -> startAiTimetableWatchface(sourcePhoto)
                }
            }
            .show()
    }

    private fun startAiTimetableWatchface(sourcePhoto: android.graphics.Bitmap) {
        if (WatchHubEngine.geminiApiKey.isBlank()) {
            Toast.makeText(this, "Cần Gemini API Key — vào Cài đặt để nhập.", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "AI đang phân tích ảnh thời khóa biểu...", Toast.LENGTH_LONG).show()
        Thread {
            val scaled = if (sourcePhoto.width > 1024 || sourcePhoto.height > 1024) {
                val ratio = minOf(1024f / sourcePhoto.width, 1024f / sourcePhoto.height)
                android.graphics.Bitmap.createScaledBitmap(
                    sourcePhoto,
                    (sourcePhoto.width * ratio).toInt().coerceAtLeast(1),
                    (sourcePhoto.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else sourcePhoto
            val baos = java.io.ByteArrayOutputStream()
            scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, baos)
            if (scaled !== sourcePhoto) scaled.recycle()
            val base64 = android.util.Base64.encodeToString(baos.toByteArray(), android.util.Base64.NO_WRAP)
            WatchHubEngine.analyzeTimetableImage(base64) { entries, error ->
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (error != null || entries.isNullOrEmpty()) {
                        Toast.makeText(this, error ?: "Không đọc được môn học nào — thử ảnh rõ hơn.", Toast.LENGTH_LONG).show()
                        return@runOnUiThread
                    }
                    Toast.makeText(this, "AI tìm thấy ${entries.size} môn — đang render bảng TKB...", Toast.LENGTH_SHORT).show()
                    val isLite = WatchHubEngine.watchModel == WatchDeviceModel.RW5L
                    Thread {
                        val rendered = Gen2WatchfaceStudio.renderTimetableWatchfaceBitmap(isLite, entries)
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                showWatchfaceExportDialog(rendered, "MyTimetableAI", "TimetableAI_Watch5.bin", isLite)
                            }
                        }
                    }.start()
                }
            }
        }.start()
    }

    private fun showWatchfaceExportDialog(previewBmp: android.graphics.Bitmap, faceTitle: String, fileName: String, isLite: Boolean) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
        }
        val iv = ImageView(this).apply {
            setImageBitmap(previewBmp)
            adjustViewBounds = true
            layoutParams = LinearLayout.LayoutParams(dp(220), dp(264))
        }
        val tvInfo = TextView(this).apply {
            text = "Đích: ${if (isLite) "Redmi Watch 5 Lite (410×502)" else "Redmi Watch 5 Active (320×385)"}\nGiờ số 24h & Pin % sẽ hiển thị trực tiếp ở thanh trên cùng."
            setTextColor(getColor(R.color.text_secondary))
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }
        wrap.addView(iv); wrap.addView(tvInfo)

        AlertDialog.Builder(this)
            .setTitle("Xem trước Mặt Đồng Hồ (.bin)")
            .setView(wrap)
            .setPositiveButton("Tạo .bin & Nạp qua Notify") { _, _ ->
                exportCustomWatchfaceBin(previewBmp, faceTitle, fileName, isLite, openNotify = true)
            }
            .setNeutralButton("Chỉ lưu vào Downloads") { _, _ ->
                exportCustomWatchfaceBin(previewBmp, faceTitle, fileName, isLite, openNotify = false)
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun exportCustomWatchfaceBin(
        bmp: android.graphics.Bitmap,
        title: String,
        fileName: String,
        isLite: Boolean,
        openNotify: Boolean
    ) {
        Toast.makeText(this, "Đang biên dịch file .bin offline...", Toast.LENGTH_SHORT).show()
        Thread {
            try {
                // Generate unique 9-digit Xiaomi Watchface ID (167210201..900) so it installs cleanly alongside CyberDragon!
                val suffix = (System.currentTimeMillis() / 1000L % 700L + 201L).toInt()
                val uniqueId = String.format(Locale.US, "167210%03d", suffix)
                val binData = Gen2WatchfaceStudio.buildWatchfaceBin(this, isLite, bmp, title, uniqueId)
                val (localFile, savedPath) = Gen2WatchfaceStudio.saveBinToDownloads(this, fileName, binData)
                WatchHubEngine.addLog("Da tao mat DH offline: $fileName (${binData.size}B, ID=$uniqueId)")
                runOnUiThread {
                    val kb = String.format(Locale.US, "%.1f KB", binData.size / 1024.0)
                    Toast.makeText(this, "Đã tạo $fileName ($kb) tại $savedPath!", Toast.LENGTH_LONG).show()
                    if (openNotify) {
                        val status = AppUpdater.openWatchfaceFile(this, localFile)
                        Toast.makeText(this, status, Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Lỗi đóng gói .bin: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    // ==================== TELEPROMPTER, BATTERY ALERT & TIMETABLE DIALOGS ====================

    private fun showTeleprompterEditorDialog() {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(6))
        }
        val etScript = EditText(this).apply {
            hint = "Mỗi dòng là 1 ý thuyết trình..."
            setText(WatchHubEngine.teleprompterCues.joinToString("\n"))
            minLines = 6
            gravity = Gravity.TOP or Gravity.START
        }
        val cbSync = android.widget.CheckBox(this).apply {
            text = "Đồng bộ chuyển Slide PC khi bấm ⏮ / ⏭"
            isChecked = WatchHubEngine.teleprompterSyncPcSlide
        }
        wrap.addView(etScript); wrap.addView(cbSync)
        AlertDialog.Builder(this)
            .setTitle("Dàn ý Thuyết trình (Mỗi dòng = 1 ý)")
            .setView(wrap)
            .setPositiveButton("Lưu kịch bản") { _, _ ->
                WatchHubEngine.saveTeleprompter(etScript.text.toString(), cbSync.isChecked)
                Toast.makeText(this, "Đã lưu ${WatchHubEngine.teleprompterCues.size} ý thuyết trình!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showBatteryThresholdsDialog() {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(6))
        }
        val etHigh = EditText(this).apply {
            hint = "Ngưỡng báo đầy pin (%) — VD: 90"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(WatchHubEngine.batteryHighPct.toString())
        }
        val etLow = EditText(this).apply {
            hint = "Ngưỡng báo pin yếu (%) — VD: 15"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(WatchHubEngine.batteryLowPct.toString())
        }
        wrap.addView(etHigh); wrap.addView(etLow)
        AlertDialog.Builder(this)
            .setTitle("Ngưỡng báo Pin điện thoại (ntfy)")
            .setView(wrap)
            .setPositiveButton("Lưu") { _, _ ->
                val hi = etHigh.text.toString().toIntOrNull() ?: 90
                val lo = etLow.text.toString().toIntOrNull() ?: 15
                WatchHubEngine.saveBatteryAlertPrefs(b.swBatteryAlert.isChecked, hi, lo)
                Toast.makeText(this, "Đã lưu ngưỡng pin: Đầy $hi% / Yếu $lo%", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showAddTimetableDialog() {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(6))
        }
        var selectedDow = 2
        val days = arrayOf("Thứ 2", "Thứ 3", "Thứ 4", "Thứ 5", "Thứ 6", "Thứ 7", "Chủ nhật")
        val btnDay = MaterialButton(this).apply {
            text = "Ngày học: Thứ 2"
            isAllCaps = false
        }
        btnDay.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Chọn thứ trong tuần")
                .setItems(days) { _, which ->
                    selectedDow = which + 2
                    btnDay.text = "Ngày học: ${days[which]}"
                }
                .show()
        }
        val etTime = EditText(this).apply { hint = "Giờ vào lớp (HH:mm — VD: 07:30)"; setText("07:30") }
        val etSubj = EditText(this).apply { hint = "Tên môn học (VD: Giải tích 2)" }
        val etRoom = EditText(this).apply { hint = "Phòng học (VD: B204)" }
        val etLead = EditText(this).apply { hint = "Nhắc trước bao nhiêu phút (mặc định 10)"; inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText("10") }
        wrap.addView(btnDay); wrap.addView(etTime); wrap.addView(etSubj); wrap.addView(etRoom); wrap.addView(etLead)

        AlertDialog.Builder(this)
            .setTitle("Thêm lịch học vào Thời Khóa Biểu")
            .setView(wrap)
            .setPositiveButton("Lưu") { _, _ ->
                val parts = etTime.text.toString().trim().split(":")
                val hr = parts.getOrNull(0)?.toIntOrNull() ?: 7
                val mn = parts.getOrNull(1)?.toIntOrNull() ?: 30
                val lead = etLead.text.toString().toIntOrNull() ?: 10
                WatchHubEngine.addTimetableEntry(selectedDow, hr, mn, etSubj.text.toString(), etRoom.text.toString(), lead)
                Toast.makeText(this, "Đã thêm lịch học!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    // ==================== IN-APP OTA UPDATER ====================

    private fun triggerUpdateCheck(silent: Boolean) {
        if (!silent) {
            b.btnCheckUpdate.isEnabled = false
            b.btnCheckUpdate.text = "Đang kiểm tra GitHub..."
            b.tvUpdateStatus.text = "Đang kết nối GitHub Releases..."
            b.tvUpdateStatus.setTextColor(getColor(R.color.cyan))
        }
        AppUpdater.checkLatestRelease(this) { release, hasUpdate, error ->
            if (isFinishing || isDestroyed) return@checkLatestRelease
            b.btnCheckUpdate.isEnabled = true

            if (error != null) {
                if (!silent) {
                    b.tvUpdateStatus.text = error
                    b.tvUpdateStatus.setTextColor(getColor(R.color.amber))
                    b.btnCheckUpdate.text = "Thử kiểm tra lại"
                    Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                }
                return@checkLatestRelease
            }

            refreshUpdateUi()

        // Đảm bảo NotificationListener tự kết nối lại sau khi cập nhật OTA (HyperOS/MIUI)
        if (isNotificationListenerEnabled()) {
            MusicNotificationListener.ensureBound(this)
            if (WatchHubEngine.gmapsLiveSyncEnabled && MusicNotificationListener.isConnected) {
                MusicNotificationListener.syncFromGoogleMapsNow(this)
            }
        }
            renderWatchfacesTab()

            if (hasUpdate && release != null) {
                if (!silent) showUpdateDialog(release)
            } else if (!silent && release != null) {
                val cur = AppUpdater.getCurrentVersionName(this)
                b.tvUpdateStatus.text = "Bạn đang dùng phiên bản mới nhất (v$cur)"
                b.tvUpdateStatus.setTextColor(getColor(R.color.accent_bright))
                Toast.makeText(this, "Đã là bản mới nhất (v$cur)!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun refreshUpdateUi() {
        val cur = AppUpdater.getCurrentVersionName(this)
        val rel = AppUpdater.latestRelease
        val hasUpdate = rel != null && AppUpdater.isNewerVersion(rel.tagName, cur)

        if (hasUpdate && rel != null) {
            if (!updateBannerDismissed) {
                b.updateBanner.visibility = View.VISIBLE
                b.tvUpdateBannerTitle.text = "Có bản cập nhật mới ${rel.tagName}"
                b.tvUpdateBannerSub.text = "Hiện tại v$cur • ${AppUpdater.formatSizeMb(rel.apkSizeBytes)} • Cập nhật trực tiếp trong app."
            }
            b.tvUpdateStatus.text = "Phát hiện bản mới ${rel.tagName} (${AppUpdater.formatSizeMb(rel.apkSizeBytes)}) — hiện tại v$cur"
            b.tvUpdateStatus.setTextColor(getColor(R.color.accent_bright))
            b.btnCheckUpdate.text = "Tải & Cài đặt ${rel.tagName}"
            b.btnCheckUpdate.setIconResource(R.drawable.ic_download)
            b.btnCheckUpdate.iconTint = ColorStateList.valueOf(Color.parseColor("#161C0F"))
            b.btnCheckUpdate.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent))
            b.btnCheckUpdate.setTextColor(Color.parseColor("#161C0F"))
        } else {
            b.updateBanner.visibility = View.GONE
            if (!AppUpdater.isDownloading) {
                b.btnCheckUpdate.text = "Kiểm tra cập nhật ngay"
                b.btnCheckUpdate.setIconResource(R.drawable.ic_refresh)
                b.btnCheckUpdate.iconTint = ColorStateList.valueOf(Color.WHITE)
                b.btnCheckUpdate.backgroundTintList = ColorStateList.valueOf(getColor(R.color.cobalt))
                b.btnCheckUpdate.setTextColor(Color.WHITE)
            }
        }
    }

    private fun handleIncomingShareIntent(incoming: Intent?) {
        val shared = PhoneCalendarNotesSync.parseSharedNoteIntent(incoming) ?: return
        // Prevent re-importing the same share intent on configuration change
        incoming?.action = Intent.ACTION_MAIN
        val note = WatchHubEngine.importSharedNote(shared.first, shared.second, source = "share")
        WatchHubEngine.selectMode(WatchMode.CALENDAR_NOTES, announce = false)
        b.bottomNav.selectedItemId = R.id.nav_watch
        Toast.makeText(
            this,
            "Đã lưu ghi chú chia sẻ: ${note.title} (${WatchHubEngine.formatCompactDateTime(note.updatedAtMs)})",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun syncDeviceCalendarNow(showToast: Boolean) {
        Thread {
            val events = PhoneCalendarNotesSync.syncCalendarEvents(
                this,
                daysAhead = WatchHubEngine.calDaysAhead,
                selectedCalendarIds = WatchHubEngine.calSelectedIds
            )
            WatchHubEngine.updateSyncedCalendarEvents(events)
            runOnUiThread {
                if (showToast && !isFinishing && !isDestroyed) {
                    Toast.makeText(
                        this,
                        "Đã đồng bộ ${events.size} sự kiện trong ${WatchHubEngine.calDaysAhead} ngày tới!",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }.start()
    }

    private fun syncNotesFolderNow(showToast: Boolean) {
        val uri = WatchHubEngine.calNotesFolderUri
        if (uri.isBlank()) return
        Thread {
            val notes = PhoneCalendarNotesSync.syncNotesFromFolderUri(this, uri)
            WatchHubEngine.mergeFolderNotes(notes)
            runOnUiThread {
                if (showToast && !isFinishing && !isDestroyed) {
                    Toast.makeText(
                        this,
                        "Đã đồng bộ ${notes.size} file ghi chú từ thư mục!",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }.start()
    }

    private fun pasteNoteFromClipboard() {
        try {
            val clip = getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            val text = clip?.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
            if (text.isBlank()) {
                Toast.makeText(this, "Clipboard đang trống — hãy copy ghi chú trước!", Toast.LENGTH_SHORT).show()
                return
            }
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            val title = lines.firstOrNull()?.take(60) ?: "Ghi chú Clipboard"
            val body = if (lines.size > 1) lines.drop(1).joinToString("\n") else text
            val note = WatchHubEngine.addOrUpdateNote(
                title = title,
                content = body,
                category = "Clipboard",
                pinned = false,
                source = "clipboard"
            )
            Toast.makeText(this, "Đã lưu ghi chú (${WatchHubEngine.formatCompactDateTime(note.updatedAtMs)})", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Lỗi đọc Clipboard: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showAddOrEditNoteDialog(existing: HubNoteItem?) {
        val scroll = android.widget.ScrollView(this)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(6))
        }
        scroll.addView(wrap)

        val etTitle = EditText(this).apply {
            hint = "Tiêu đề ghi chú (VD: Mua đồ / Nộp báo cáo)"
            setText(existing?.title ?: "")
        }
        val etContent = EditText(this).apply {
            hint = "Nội dung chi tiết..."
            setText(existing?.content ?: "")
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
        }
        val etCat = EditText(this).apply {
            hint = "Nhãn/Danh mục (VD: Công việc, Học tập, Cá nhân)"
            setText(existing?.category ?: "Chung")
        }
        val existingDueTxt = if ((existing?.dueAtMs ?: 0L) > 0L) {
            val c = java.util.Calendar.getInstance().apply { timeInMillis = existing!!.dueAtMs }
            String.format(
                Locale.US,
                "%02d/%02d/%04d %02d:%02d",
                c.get(java.util.Calendar.DAY_OF_MONTH),
                c.get(java.util.Calendar.MONTH) + 1,
                c.get(java.util.Calendar.YEAR),
                c.get(java.util.Calendar.HOUR_OF_DAY),
                c.get(java.util.Calendar.MINUTE)
            )
        } else ""
        val etDue = EditText(this).apply {
            hint = "Ngày giờ hạn/nhắc (VD: 25/12 14:30 hoặc 25/12/2026 08:00)"
            setText(existingDueTxt)
        }
        val cbPin = android.widget.CheckBox(this).apply {
            text = "Ghim lên đầu danh sách"
            isChecked = existing?.pinned ?: false
        }
        wrap.addView(etTitle)
        wrap.addView(etContent)
        wrap.addView(etCat)
        wrap.addView(etDue)
        wrap.addView(cbPin)

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Thêm Ghi chú (có ngày giờ)" else "Sửa Ghi chú")
            .setView(scroll)
            .setPositiveButton("Lưu") { _, _ ->
                val dueInput = etDue.text.toString().trim()
                val dueMs = if (dueInput.isNotBlank()) WatchHubEngine.parseVietnameseDateTime(dueInput) else 0L
                if (dueInput.isNotBlank() && dueMs == 0L) {
                    Toast.makeText(this, "Định dạng ngày giờ chưa đúng (VD: 25/12 14:30) — đã lưu không có hạn.", Toast.LENGTH_LONG).show()
                }
                WatchHubEngine.addOrUpdateNote(
                    title = etTitle.text.toString(),
                    content = etContent.text.toString(),
                    category = etCat.text.toString(),
                    pinned = cbPin.isChecked,
                    dueAtMs = dueMs,
                    editId = existing?.id
                )
                Toast.makeText(this, "Đã lưu ghi chú!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showCustomizeCalendarNotesDialog() {
        val scroll = android.widget.ScrollView(this)
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(6))
        }
        scroll.addView(wrap)

        val dayOpts = intArrayOf(1, 3, 7, 14, 30)
        var chosenDays = WatchHubEngine.calDaysAhead
        val btnDays = MaterialButton(this).apply {
            text = "Khoảng đồng bộ lịch: $chosenDays ngày tới"
            isAllCaps = false
        }
        btnDays.setOnClickListener {
            val labels = dayOpts.map { if (it == 1) "Chỉ hôm nay (1 ngày)" else "$it ngày tới" }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Chọn số ngày đồng bộ lịch")
                .setItems(labels) { _, which ->
                    chosenDays = dayOpts[which]
                    btnDays.text = "Khoảng đồng bộ lịch: $chosenDays ngày tới"
                }
                .show()
        }

        val leadOpts = intArrayOf(0, 5, 10, 15, 30, 60)
        var chosenLead = WatchHubEngine.calRemindLeadMin
        val btnLead = MaterialButton(this).apply {
            text = if (chosenLead == 0) "Nhắc trước qua ntfy: Tắt" else "Nhắc trước qua ntfy: $chosenLead phút"
            isAllCaps = false
        }
        btnLead.setOnClickListener {
            val labels = leadOpts.map { if (it == 0) "Tắt nhắc tự động" else "Nhắc trước $it phút" }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle("Thời gian nhắc lịch & ghi chú qua ntfy")
                .setItems(labels) { _, which ->
                    chosenLead = leadOpts[which]
                    btnLead.text = if (chosenLead == 0) "Nhắc trước qua ntfy: Tắt" else "Nhắc trước qua ntfy: $chosenLead phút"
                }
                .show()
        }

        val selectedIds = WatchHubEngine.calSelectedIds.toMutableSet()
        val btnPickCals = MaterialButton(this).apply {
            text = if (selectedIds.isEmpty()) "Chọn nguồn Lịch trên máy (Đang lấy tất cả)" else "Nguồn Lịch đã chọn (${selectedIds.size} lịch)"
            isAllCaps = false
        }
        btnPickCals.setOnClickListener {
            if (!PhoneCalendarNotesSync.hasCalendarPermission(this)) {
                calendarPermLauncher.launch(Manifest.permission.READ_CALENDAR)
                return@setOnClickListener
            }
            val cals = PhoneCalendarNotesSync.listDeviceCalendars(this)
            if (cals.isEmpty()) {
                Toast.makeText(this, "Không tìm thấy tài khoản Lịch nào trên máy.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val labels = cals.map { "${it.name}${if (it.accountName.isNotBlank()) " (${it.accountName})" else ""}" }.toTypedArray()
            val checked = BooleanArray(cals.size) { i -> selectedIds.isEmpty() || cals[i].id in selectedIds }
            AlertDialog.Builder(this)
                .setTitle("Chọn Lịch muốn đồng bộ")
                .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                    checked[which] = isChecked
                }
                .setPositiveButton("Áp dụng") { _, _ ->
                    selectedIds.clear()
                    val pickedCount = checked.count { it }
                    if (pickedCount in 1 until cals.size) {
                        for (i in cals.indices) if (checked[i]) selectedIds.add(cals[i].id)
                    }
                    btnPickCals.text = if (selectedIds.isEmpty()) "Chọn nguồn Lịch trên máy (Đang lấy tất cả)" else "Nguồn Lịch đã chọn (${selectedIds.size} lịch)"
                }
                .setNegativeButton("Hủy", null)
                .show()
        }

        val cbShowEnd = android.widget.CheckBox(this).apply {
            text = "Hiện đầy đủ giờ bắt đầu – kết thúc (VD: 08:30–10:00)"
            isChecked = WatchHubEngine.calShowEndTime
        }
        val cbShowYear = android.widget.CheckBox(this).apply {
            text = "Hiện thêm cả năm (VD: T6 25/12/2026)"
            isChecked = WatchHubEngine.calShowYear
        }
        val cbAutoPushShare = android.widget.CheckBox(this).apply {
            text = "Tự đẩy qua ntfy ngay khi Share ghi chú vào Hub"
            isChecked = WatchHubEngine.calAutoPushSharedNote
        }

        wrap.addView(btnPickCals)
        wrap.addView(btnDays)
        wrap.addView(btnLead)
        wrap.addView(cbShowEnd)
        wrap.addView(cbShowYear)
        wrap.addView(cbAutoPushShare)

        AlertDialog.Builder(this)
            .setTitle("Tùy biến Lịch & Ghi chú")
            .setView(scroll)
            .setPositiveButton("Lưu & Đồng bộ") { _, _ ->
                WatchHubEngine.saveCalendarNotesPrefs(
                    daysAhead = chosenDays,
                    remindLeadMin = chosenLead,
                    selectedIds = selectedIds,
                    showEndTime = cbShowEnd.isChecked,
                    showYear = cbShowYear.isChecked,
                    autoPushShared = cbAutoPushShare.isChecked
                )
                if (PhoneCalendarNotesSync.hasCalendarPermission(this)) {
                    syncDeviceCalendarNow(showToast = true)
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showMenuTriggerPickerDialog() {
        val keys = arrayOf("both", "triple_center", "double_center", "prev_next")
        val labels = keys.map { WatchHubEngine.menuTriggerLabel(it) }.toTypedArray()
        val curIdx = keys.indexOf(WatchHubEngine.menuTriggerMode).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Chọn cách trở về Mini-OS Menu trên đồng hồ")
            .setSingleChoiceItems(labels, curIdx) { dlg, which ->
                WatchHubEngine.saveMenuTriggerMode(keys[which])
                b.swComboMenu.isChecked = WatchHubEngine.comboMenuEnabled
                Toast.makeText(this, "Đã đổi: ${labels[which]}", Toast.LENGTH_SHORT).show()
                dlg.dismiss()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun showTailscaleGuideDialog() {
        val guide = """
Tailscale giúp điện thoại & Redmi Watch điều khiển máy tính Windows từ xa qua 4G/5G (đi học, đi cà phê vẫn dùng được PC HUD, Slide, 12 Macro) mà KHÔNG cần mở port router!

📌 BƯỚC 1: Cài Tailscale trên Máy tính (Windows)
• Tải miễn phí tại: tailscale.com/download
• Cài đặt xong → đăng nhập bằng tài khoản Google / GitHub.
• Nhìn vào biểu tượng Tailscale góc phải thanh Taskbar → bấm vào tên máy tính để copy IP dạng 100.x.y.z (VD: 100.91.42.18).
• Bật PC Server của Hub trên Windows (chạy node server.js, mặc định cổng 3456).

📌 BƯỚC 2: Cài Tailscale trên Điện thoại Android
• Tải app "Tailscale" từ Google Play.
• Đăng nhập CÙNG tài khoản Google / GitHub như trên máy tính.
• Gạt công tắc kết nối (Active) → thấy tên máy tính Windows hiện dấu xanh lá là đã thông mạng!

📌 BƯỚC 3: Điền địa chỉ vào Redmi Watch Hub
• Ở ô "Địa chỉ PC" ngay phía trên, nhập:
  http://100.x.y.z:3456
  (thay 100.x.y.z bằng IP Tailscale của máy tính bạn)
• Bấm "Lưu cấu hình" → góc trên phải đổi từ "4G" thành "PC ●" là kết nối thành công!

💡 MẸO KHẮC PHỤC NẾU KHÔNG KẾT NỐI ĐƯỢC:
• Kiểm tra Windows Firewall đã cho phép Node.js / cổng 3456 chưa.
• Kiểm tra cả điện thoại và PC đều đang bật Tailscale (đèn xanh) và dùng chung 1 tài khoản.
• Nếu chỉ dùng ở nhà chung Wi-Fi, bạn có thể dùng IP LAN nội bộ dạng http://192.168.1.x:3456 mà không cần bật Tailscale.
        """.trimIndent()

        AlertDialog.Builder(this)
            .setTitle("Hướng dẫn dùng Tailscale kết nối PC qua 4G")
            .setMessage(guide)
            .setPositiveButton("Đã hiểu", null)
            .setNeutralButton("Mở Tailscale / Tải app") { _, _ ->
                val launch = packageManager.getLaunchIntentForPackage("com.tailscale.ipn")
                if (launch != null) {
                    startActivity(launch)
                } else {
                    runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.tailscale.ipn")))
                    }.onFailure {
                        runCatching {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.tailscale.ipn")))
                        }
                    }
                }
            }
            .show()
    }

    private fun showRenamePetDialog() {
        val input = EditText(this).apply {
            hint = "Nhập tên Rồng của bạn"
            setText(WatchHubEngine.wfPetName)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        AlertDialog.Builder(this)
            .setTitle("Đổi tên Rồng Hình Nền")
            .setView(input)
            .setPositiveButton("Lưu") { _, _ ->
                WatchHubEngine.renameWatchfacePet(input.text.toString())
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showWhatNewDialogIfNeeded(currentVer: String) {
        val prefs = getSharedPreferences("watch5_hub_prefs", Context.MODE_PRIVATE)
        val lastShown = prefs.getString("last_shown_version", "")
        if (lastShown == currentVer) return
        prefs.edit().putString("last_shown_version", currentVer).apply()

        val notes = AppUpdater.latestRelease?.notes?.trim()
            ?.ifBlank { defaultChangelog() }
            ?: defaultChangelog()

        val cleanNotes = notes
            .replace(Regex("[#*`]"), "")
            .trim()
            .take(1200)

        AlertDialog.Builder(this)
            .setTitle("Có gì mới trong v$currentVer")
            .setMessage(cleanNotes)
            .setPositiveButton("Đã hiểu", null)
            .show()
    }

    private fun defaultChangelog(): String =
        """- MỚI: Đồng bộ Lịch điện thoại (CalendarContract) & Ghi chú (Share 1 chạm từ Notes/Keep/Zalo + Thư mục .md/.txt + Clipboard), hiển thị ĐẦY ĐỦ thứ, ngày/tháng, giờ bắt đầu–kết thúc trên app, đồng hồ, ntfy & mặt đồng hồ .bin!
- MỚI: Đồng bộ trực tiếp chỉ đường Google Maps qua Truy cập thông báo (mở Google Maps dẫn đường như bình thường → tự bắt hướng rẽ, khoảng cách & giờ đến đẩy lên Redmi Watch!)
- Sửa lỗi bấm "Mở Google Maps" bị ép chỉ đường đi TP. Hồ Chí Minh khi chưa nhập điểm đến
- Bổ sung hướng dẫn chi tiết cách cài & dùng Tailscale kết nối PC từ xa qua 4G ngay trong Cài đặt
- Game Hình Nền tương tác qua Media Controller (Nuôi Rồng 5 cấp + Né Thiên Thạch 3 làn + xuất .bin)"""

    private fun showUpdateDialog(release: ReleaseInfo) {
        val cur = AppUpdater.getCurrentVersionName(this)
        val cleanNotes = release.notes
            .replace(Regex("[#*`]"), "")
            .trim()
            .take(600)
            .ifBlank { "Cải thiện giao diện, hiệu năng và sửa lỗi cho Redmi Watch 5 Active." }

        AlertDialog.Builder(this)
            .setTitle("Cập nhật ${release.tagName}")
            .setMessage(
                "Phiên bản hiện tại: v$cur\n" +
                "Phiên bản mới: ${release.tagName} (${AppUpdater.formatSizeMb(release.apkSizeBytes)})\n\n" +
                "Có gì mới:\n$cleanNotes"
            )
            .setPositiveButton("Tải & Cài ngay") { _, _ -> startApkDownload(release) }
            .setNegativeButton("Để sau", null)
            .show()
    }

    private fun startApkDownload(release: ReleaseInfo) {
        b.pbUpdateDownload.visibility = View.VISIBLE
        b.pbUpdateDownload.progress = 0
        b.btnCheckUpdate.isEnabled = false
        b.btnCheckUpdate.text = "Đang tải ${release.tagName}..."
        b.tvUpdateStatus.text = "Đang tải ${release.apkName}..."
        b.tvUpdateStatus.setTextColor(getColor(R.color.cyan))

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(16), dp(22), dp(8))
        }
        val statusTv = TextView(this).apply {
            text = "Đang kết nối GitHub Releases..."
            setTextColor(getColor(R.color.text_secondary))
            textSize = 13f
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressDrawable = ContextCompat.getDrawable(context, R.drawable.bg_progress_green)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(10)).apply {
                topMargin = dp(12)
            }
        }
        box.addView(statusTv)
        box.addView(bar)
        downloadDialogText = statusTv
        downloadDialogBar = bar
        downloadDialog?.dismiss()
        downloadDialog = AlertDialog.Builder(this)
            .setTitle("Đang tải Redmi Watch Hub ${release.tagName}")
            .setView(box)
            .setCancelable(false)
            .show()

        AppUpdater.downloadApk(
            context = this,
            release = release,
            onProgress = { downloaded, total, pct ->
                if (isFinishing || isDestroyed) return@downloadApk
                val progressVal = pct.coerceIn(0, 100)
                b.pbUpdateDownload.progress = progressVal
                downloadDialogBar?.progress = progressVal
                val info = if (total > 0L) {
                    "$progressVal%  (${AppUpdater.formatSizeMb(downloaded)} / ${AppUpdater.formatSizeMb(total)})"
                } else {
                    "Đã tải ${AppUpdater.formatSizeMb(downloaded)}..."
                }
                downloadDialogText?.text = info
                b.tvUpdateStatus.text = "Đang tải: $info"
            },
            onDone = { file, error ->
                if (isFinishing || isDestroyed) return@downloadApk
                downloadDialog?.dismiss()
                downloadDialog = null
                b.pbUpdateDownload.visibility = View.GONE
                b.btnCheckUpdate.isEnabled = true
                refreshUpdateUi()

        // Đảm bảo NotificationListener tự kết nối lại sau khi cập nhật OTA (HyperOS/MIUI)
        if (isNotificationListenerEnabled()) {
            MusicNotificationListener.ensureBound(this)
            if (WatchHubEngine.gmapsLiveSyncEnabled && MusicNotificationListener.isConnected) {
                MusicNotificationListener.syncFromGoogleMapsNow(this)
            }
        }
            renderWatchfacesTab()

                if (error != null || file == null) {
                    val msg = error ?: "Tải thất bại"
                    b.tvUpdateStatus.text = msg
                    b.tvUpdateStatus.setTextColor(getColor(R.color.danger))
                    Toast.makeText(this, "Lỗi cập nhật: $msg", Toast.LENGTH_LONG).show()
                    return@downloadApk
                }

                b.tvUpdateStatus.text = "Đã tải xong ${release.tagName}, đang mở trình cài đặt..."
                b.tvUpdateStatus.setTextColor(getColor(R.color.accent_bright))

                if (!AppUpdater.canInstallPackages(this)) {
                    AlertDialog.Builder(this)
                        .setTitle("Cấp quyền cài đặt bản cập nhật")
                        .setMessage(
                            "Android cần bạn bật quyền \"Cài đặt ứng dụng không xác định\" cho Redmi Watch Hub (chỉ cần bật 1 lần).\n\n" +
                            "Sau khi bật công tắc và bấm quay lại, bản cập nhật ${release.tagName} sẽ tự động mở trình cài đặt!"
                        )
                        .setPositiveButton("Mở Cài đặt") { _, _ -> AppUpdater.openInstallPermissionSettings(this) }
                        .setNegativeButton("Hủy", null)
                        .show()
                } else {
                    AppUpdater.launchApkInstaller(this, file)
                }
            }
        )
    }

    private fun showCustomDeckDialog() {
        val input = EditText(this).apply {
            setText(WatchHubEngine.getCustomDeckRaw())
            minLines = 5
            hint = "Mỗi dòng: Mặt trước | Mặt sau"
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        AlertDialog.Builder(this)
            .setTitle("Bộ thẻ Flashcard tự nhập")
            .setView(input)
            .setPositiveButton("Lưu & Học") { _, _ -> WatchHubEngine.saveCustomDeck(input.text.toString()) }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showAllModesGuideDialog() {
        val guide = """
HƯỚNG DẪN SỬ DỤNG 15 CHẾ ĐỘ:

📋 CÁCH DÙNG CHUNG:
• Bật "Kết nối đồng hồ" ở tab Đồng hồ
• Mở màn hình Nhạc trên Redmi Watch
• Bấm 4 lần nút giữa (⏯) để mở Mini-OS Menu (5 lần ở chế độ Nhạc)
• Chọn chế độ bằng ⏮/⏭, xác nhận bằng ⏯

━━━━━━━━━━━━━━━━━━━━━━━━━━━━

🐉 0. GAME HÌNH NỀN (MỚI!)
   • Nuôi Rồng 5 cấp: ⏮ Cho ăn | ⏯ Chơi/Luyện | ⏭ Ngủ
   • Né Thiên Thạch: ⏮ Trái | ⏯ Bắn Laser | ⏭ Phải
   • Chạm trực tiếp hình nền để vuốt ve Rồng, hỗ trợ xuất .bin!

🎵 1. NHẠC ĐIỆN THOẠI
   ⏮ Bài trước | ⏯ Phát/Dừng | ⏭ Bài tiếp
   • Hiển thị tên bài + ca sĩ trên app
   • Tự báo ntfy khi đổi bài
   • Cần cấp quyền "Truy cập thông báo"

🧭 2. CHỈ ĐƯỜNG MAPS
   Nhập điểm đến → nhận thông báo rẽ đường
   ⏮ Bước trước | ⏯ Báo lại | ⏭ Bước tiếp
   • Tự báo khi còn ~150m và ~40m

🤖 3. AI GEMINI
   ⏮ Hỏi AI #1 | ⏯ Hỏi AI #2 | ⏭ Tin/Crypto
   • Câu trả lời chữ to qua ntfy
   • Đổi câu hỏi trong tab PC & AI

💻 4. PC HUD & SLIDE
   ⏮ Lùi | ⏯ Đen/Space | ⏭ Tiếp
   • Xem CPU/RAM/Pin PC
   • Đổi chế độ trong tab PC & AI

🎛️ 5. MACRO PC (12 phím tắt)
   ⏮ Chọn trước | ⏯ Chạy | ⏭ Chọn tiếp
   • Khóa PC, tắt màn hình, Alt+Tab...

⚔️ 6. RPG 3 NÚT
   ⏮ Đánh quái | ⏯ Thủ phản | ⏭ Hồi máu

🃏 7. FLASHCARD
   ⏮ Chưa thuộc | ⏯ Lật nghĩa | ⏭ Đã thuộc
   • IELTS, Triết học, tự nhập

🏍️ 8. GPS SPEED
   ⏮ Reset | ⏯ Bật GPS | ⏭ Báo Trip

🏆 9. TỶ SỐ & GYM
   Tỷ số: ⏮ +A | ⏯ Hoàn tác | ⏭ +B
   Gym: ⏮ -1 | ⏯ Giờ nghỉ | ⏭ +1

⏱️ 10. POMODORO
   ⏮ Đặt lại | ⏯ Chạy/Dừng | ⏭ Đổi phiên

🧮 11. TÍNH NHẨM
   ⏮ Trái | ⏯ Giữa | ⏭ Phải

🔢 12. BỘ ĐẾM
   ⏮ -1 | ⏯ +1 | ⏭ Đổi mục

⚡ 13. WEBHOOK
   ⏮ URL trước | ⏯ Kích hoạt | ⏭ URL sau

🎤 14. NHẮC Ý THUYẾT TRÌNH
   ⏮ Ý trước | ⏯ Đọc ntfy | ⏭ Ý tiếp
   • Nhập dàn ý, đồng bộ Slide PC

━━━━━━━━━━━━━━━━━━━━━━━━━━━━

💡 MẸO:
• Mọi thông báo đều qua ntfy → Mi Fitness
• Bấm 4 lần ⏯ bất cứ lúc nào về Menu
• Xem video hướng dẫn trên GitHub
        """.trimIndent()

        AlertDialog.Builder(this)
            .setTitle("Hướng dẫn 14 chế độ")
            .setMessage(guide)
            .setPositiveButton("Đã hiểu", null)
            .show()
    }

    private fun makeGuideBar(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(getColor(R.color.cyan))
        textSize = 11.5f
        setBackgroundResource(R.drawable.bg_well)
        setPadding(dp(11), dp(8), dp(11), dp(8))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) }
    }

    private fun makeCardHeader(title: String, subtitle: String, iconRes: Int, tintHex: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(makeIconBadge(iconRes, tintHex, 40, 19))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, 0, 0)
                addView(TextView(context).apply {
                    text = title
                    setTextColor(getColor(R.color.text_primary))
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                })
                addView(TextView(context).apply {
                    text = subtitle
                    setTextColor(getColor(R.color.text_muted))
                    textSize = 12f
                    setPadding(0, dp(2), 0, 0)
                })
            })
        }
    }

    private fun makeSubText(txt: String, color: Int = getColor(R.color.text_muted)) = TextView(this).apply {
        text = txt
        setTextColor(color)
        textSize = 13f
        setPadding(0, dp(8), 0, 0)
    }

    private fun makeStatPill(label: String, value: String, colorHex: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_well)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
            addView(TextView(context).apply {
                text = label
                setTextColor(getColor(R.color.text_muted))
                textSize = 10.5f
            })
            addView(TextView(context).apply {
                text = value
                setTextColor(Color.parseColor(colorHex))
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(2), 0, 0)
            })
        }
    }

    private fun makeRoundedBar(label: String, valueText: String, pct: Int, drawableRes: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(TextView(context).apply {
                    text = label
                    setTextColor(getColor(R.color.text_secondary))
                    textSize = 12f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(TextView(context).apply {
                    text = valueText
                    setTextColor(getColor(R.color.text_primary))
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                })
            })
            addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = pct
                progressDrawable = ContextCompat.getDrawable(context, drawableRes)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(8)).apply {
                    topMargin = dp(6)
                }
            })
        }
    }

    private fun makeRow() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(14), 0, 0)
    }

    private fun makeBtn(label: String, primary: Boolean, onClick: () -> Unit): MaterialButton {
        return MaterialButton(
            this, null,
            if (primary) com.google.android.material.R.attr.materialButtonStyle else com.google.android.material.R.attr.materialButtonOutlinedStyle
        ).apply {
            text = label
            isAllCaps = false
            textSize = 13f
            cornerRadius = dp(12)
            insetTop = 0
            insetBottom = 0
            if (primary) {
                backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent))
                setTextColor(Color.parseColor("#161C0F"))
            } else {
                setTextColor(getColor(R.color.text_primary))
                strokeColor = ColorStateList.valueOf(getColor(R.color.border_bright))
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(6) }
            setOnClickListener { onClick() }
        }
    }
}
