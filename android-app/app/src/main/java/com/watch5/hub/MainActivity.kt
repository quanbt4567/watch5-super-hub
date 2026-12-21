package com.watch5.hub

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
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
            AppTileMeta(WatchMode.WEBHOOK, "Webhook & HA", "Bật đèn & lệnh nhà thông minh", R.drawable.ic_app_webhook, "#F472B6")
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

    private val gpsPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            WatchHubEngine.gpsActive = true
            WatchHubEngine.addLog("Da cap quyen GPS! San sang do toc do.")
            WatchHubEngine.notifyChanged()
        }
    }

    private val uiListener: () -> Unit = {
        runOnUiThread { renderAll() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        b.tvSubtitle.text = "Redmi Watch 5 Active • v$ver"
        b.tvAppVersion.text = "v$ver"
        b.etPcUrl.setText(WatchHubEngine.pcUrl)
        b.etGeminiKey.setText(WatchHubEngine.geminiApiKey)
        b.etGeminiModel.setText(WatchHubEngine.geminiModel)
        b.etNtfyTopic.setText(WatchHubEngine.ntfyTopic)
        b.swNtfyPushAll.isChecked = WatchHubEngine.ntfyPushAll
        b.swAsciiSafe.isChecked = WatchHubEngine.asciiSafe
        b.swComboMenu.isChecked = WatchHubEngine.comboMenuEnabled
        b.swFc2Btn.isChecked = WatchHubEngine.fcPrevFlips

        // Bottom Navigation (5 Tabs)
        b.bottomNav.setOnItemSelectedListener { item ->
            b.pageWatch.visibility = if (item.itemId == R.id.nav_watch) View.VISIBLE else View.GONE
            b.pageApps.visibility = if (item.itemId == R.id.nav_apps) View.VISIBLE else View.GONE
            b.pageFaces.visibility = if (item.itemId == R.id.nav_faces) View.VISIBLE else View.GONE
            b.pagePc.visibility = if (item.itemId == R.id.nav_pc) View.VISIBLE else View.GONE
            b.pageSettings.visibility = if (item.itemId == R.id.nav_settings) View.VISIBLE else View.GONE
            if (item.itemId == R.id.nav_faces) renderWatchfacesTab()
            true
        }
        b.btnRefreshFaces.setOnClickListener {
            b.tvFacesHint.text = "Đang đồng bộ danh sách mặt đồng hồ từ GitHub Releases..."
            triggerUpdateCheck(silent = true)
        }

        // Watch Stage Controls
        val toggleServiceAction = View.OnClickListener {
            if (WatchHubEngine.isServiceRunning) {
                stopService(Intent(this, Watch5BridgeService::class.java))
            } else {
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

        b.btnSimPrev.setOnClickListener { WatchHubEngine.handleButton("prev", "app") }
        b.btnSimCenter.setOnClickListener { WatchHubEngine.handleButton("center", "app") }
        b.btnSimNext.setOnClickListener { WatchHubEngine.handleButton("next", "app") }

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
                "Watch5 Hub v${AppUpdater.getCurrentVersionName(this)} đã kết nối ntfy thành công! Hiển thị rõ ràng trên Redmi Watch 5 Active.",
                "high",
                "white_check_mark"
            )
            Toast.makeText(this, "Đã bắn test thông báo có dấu qua ntfy!", Toast.LENGTH_SHORT).show()
        }
        b.swNtfyPushAll.setOnCheckedChangeListener { _, checked ->
            WatchHubEngine.saveNtfySettings(b.etNtfyTopic.text.toString(), checked)
        }
        b.btnAddReminder.setOnClickListener { showAddReminderDialog() }
        b.btnModeGuide.setOnClickListener { showAllModesGuideDialog() }
        b.btnSelectWatchModel.setOnClickListener { showWatchModelPicker() }
        selectedFaceFilter = if (WatchHubEngine.watchModel == WatchDeviceModel.OTHER) "all" else WatchHubEngine.watchModel.id

        b.swAsciiSafe.setOnCheckedChangeListener { _, checked ->
            WatchHubEngine.saveSettings(b.etPcUrl.text.toString(), checked, b.swComboMenu.isChecked)
        }
        b.swComboMenu.setOnCheckedChangeListener { _, checked ->
            WatchHubEngine.saveSettings(b.etPcUrl.text.toString(), b.swAsciiSafe.isChecked, checked)
        }
        b.swFc2Btn.setOnCheckedChangeListener { _, checked ->
            WatchHubEngine.updateFcPrevFlips(checked)
        }
        b.btnOpenAppInfo.setOnClickListener {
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

        if (!AppUpdater.autoCheckedThisSession) {
            AppUpdater.autoCheckedThisSession = true
            triggerUpdateCheck(silent = true)
        } else {
            refreshUpdateUi()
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

    override fun onStart() {
        super.onStart()
        WatchHubEngine.addListener(uiListener)
        renderAll()
        handleDemoIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDemoIntent(intent)
    }

    private fun handleDemoIntent(it: Intent?) {
        if (it == null) return
        if (it.hasExtra("demo_mask")) {
            val mask = it.getBooleanExtra("demo_mask", false)
            if (mask) {
                b.etPcUrl.setText("http://192.168.1.100:3456")
                b.etGeminiKey.setText("AIzaSy••••••••••••••••••••••")
                b.etNtfyTopic.setText("watch5-demo-channel")
            } else {
                b.etPcUrl.setText(WatchHubEngine.pcUrl)
                b.etGeminiKey.setText(WatchHubEngine.geminiApiKey)
                b.etNtfyTopic.setText(WatchHubEngine.ntfyTopic)
            }
            it.removeExtra("demo_mask")
        }
        if (it.hasExtra("demo_tab")) {
            val tabIdx = it.getIntExtra("demo_tab", 0)
            val navId = when (tabIdx) {
                1 -> R.id.nav_apps
                2 -> R.id.nav_faces
                3 -> R.id.nav_pc
                4 -> R.id.nav_settings
                else -> R.id.nav_watch
            }
            b.bottomNav.selectedItemId = navId
            it.removeExtra("demo_tab")
        }
        val filter = it.getStringExtra("demo_filter")
        if (!filter.isNullOrBlank()) {
            selectedFaceFilter = filter
            renderWatchfacesTab()
            it.removeExtra("demo_filter")
        }
        val modeName = it.getStringExtra("demo_mode")
        if (!modeName.isNullOrBlank()) {
            WatchMode.values().firstOrNull { m -> m.name.equals(modeName, ignoreCase = true) }?.let { m ->
                WatchHubEngine.wristMenuOpen = false
                WatchHubEngine.selectMode(m, announce = false)
            }
            it.removeExtra("demo_mode")
        }
        val btn = it.getStringExtra("demo_btn")
        if (!btn.isNullOrBlank()) {
            when (btn.lowercase()) {
                "menu" -> WatchHubEngine.openWristMenu()
                "close_menu" -> { WatchHubEngine.wristMenuOpen = false; WatchHubEngine.notifyChanged() }
                "prev", "center", "next" -> WatchHubEngine.handleButton(btn.lowercase(), "demo")
            }
            it.removeExtra("demo_btn")
        }
        if (it.hasExtra("demo_scroll")) {
            val targetY = it.getIntExtra("demo_scroll", 0)
            val activeSv = listOf(b.pageWatch, b.pageApps, b.pageFaces, b.pagePc, b.pageSettings)
                .firstOrNull { v -> v.visibility == View.VISIBLE }
            activeSv?.post {
                android.animation.ObjectAnimator.ofInt(activeSv, "scrollY", targetY).apply {
                    duration = 750L
                    start()
                }
            }
            it.removeExtra("demo_scroll")
        }
    }

    override fun onResume() {
        super.onResume()
        val pending = AppUpdater.pendingInstallFile
        if (pending != null && pending.exists() && AppUpdater.canInstallPackages(this)) {
            AppUpdater.launchApkInstaller(this, pending)
        }
        refreshUpdateUi()
    }

    override fun onStop() {
        WatchHubEngine.removeListener(uiListener)
        super.onStop()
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
            b.btnToggleService.setTextColor(Color.parseColor("#041B11"))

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

        renderQuickModeStrip()
        renderActiveModeCard()
        renderAppsBentoGrid()
        renderWatchfacesTab()
        renderRemindersCard()

        // Logs
        b.tvLogs.text = synchronized(WatchHubEngine.logs) {
            WatchHubEngine.logs.take(15).joinToString("\n").ifBlank { "Chưa có sự kiện nào." }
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
                setOnClickListener { WatchHubEngine.selectMode(tile.mode) }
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
                row.addView(makeBtn("Chơi lại Tầng 1", false) { WatchHubEngine.resetRpg() })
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
                row.addView(makeBtn("IELTS", WatchHubEngine.fcDeckKey == "ielts") { WatchHubEngine.loadDeck("ielts") })
                row.addView(makeBtn("Triết học", WatchHubEngine.fcDeckKey == "triet") { WatchHubEngine.loadDeck("triet") })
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
                row.addView(makeBtn("Đặt lại Trip", false) { WatchHubEngine.resetGpsTrip() })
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
                row.addView(makeBtn("Đặt lại", false) { WatchHubEngine.resetScore() })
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
                row.addView(makeBtn("Kích hoạt ngay", true) { WatchHubEngine.triggerWebhook() })
                row.addView(makeBtn("+ Thêm URL", false) { showAddWebhookDialog() })
                if (w != null && WatchHubEngine.webhooks.size > 1) {
                    row.addView(makeBtn("Xóa", false) { WatchHubEngine.deleteWebhook(WatchHubEngine.webhookIdx) })
                }
                box.addView(row)
            }

            WatchMode.NAVIGATION -> {
                box.addView(makeCardHeader("Chỉ đường thông qua thông báo", WatchHubEngine.navStatus, R.drawable.ic_app_nav, "#10B981"))
                box.addView(makeGuideBar("⏮ Bước trước  •  ⏯ Báo lại ngã rẽ qua ntfy  •  ⏭ Bước tiếp theo"))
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
                    box.addView(makeSubText("Tự động gửi thông báo tiếng Việt có dấu qua ntfy lên đồng hồ khi sắp rẽ (còn ~150m) và lúc cần rẽ ngay."))
                }
                val row = makeRow()
                row.addView(makeBtn(if (WatchHubEngine.navActive) "Đổi điểm đến" else "Nhập điểm đến", true) { showStartNavDialog() })
                if (WatchHubEngine.navActive) {
                    row.addView(makeBtn("Dừng", false) { WatchHubEngine.stopNavigation() })
                }
                row.addView(makeBtn("Mở G.Maps", false) {
                    val q = Uri.encode(WatchHubEngine.navDestination.ifBlank { "Ho Chi Minh" })
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$q"))
                    runCatching { startActivity(intent) }.onFailure {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://maps.google.com/?q=$q")))
                    }
                })
                box.addView(row)
            }

            WatchMode.MUSIC_PASS -> {
                box.addView(makeCardHeader("Nhạc điện thoại (Tính năng gốc)", "Spotify • YouTube Music • Zing MP3 • TikTok", R.drawable.ic_app_music, "#F43F5E"))
                box.addView(makeGuideBar("⏮ Bài trước  •  ⏯ Phát / Dừng  •  ⏭ Bài tiếp  •  Bấm 4 lần ⏯ về Menu"))
                box.addView(makeSubText("Lệnh gần nhất: ${WatchHubEngine.musicLastAction}", getColor(R.color.cyan)))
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
                WatchHubEngine.addReminder(etTime.text.toString(), etTitle.text.toString(), etMsg.text.toString(), true)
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
                    setOnClickListener { WatchHubEngine.toggleReminder(r.id) }
                })
                addView(TextView(context).apply {
                    text = "Xóa"
                    setTextColor(getColor(R.color.danger))
                    textSize = 12f
                    setPadding(dp(8), dp(6), dp(6), dp(6))
                    setOnClickListener { WatchHubEngine.deleteReminder(r.id) }
                })
            }
            box.addView(row)
        }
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
            b.btnCheckUpdate.iconTint = ColorStateList.valueOf(Color.parseColor("#041B11"))
            b.btnCheckUpdate.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent))
            b.btnCheckUpdate.setTextColor(Color.parseColor("#041B11"))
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
            .setTitle("Đang tải Watch5 Hub ${release.tagName}")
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
                            "Android cần bạn bật quyền \"Cài đặt ứng dụng không xác định\" cho Watch5 Hub (chỉ cần bật 1 lần).\n\n" +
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
MẸO DÙNG CHUNG:
• Bật "Kết nối đồng hồ" ở tab Đồng hồ, sau đó mở màn hình Nhạc trên Redmi Watch 5 Active.
• Bấm 4 lần nút giữa (⏯) liên tiếp (hoặc bấm nhanh ⏮ rồi ⏭) để về Mini-OS Menu chuyển đổi giữa 13 chế độ ngay trên cổ tay.
• Mọi thay đổi chế độ, câu trả lời AI và chỉ đường sẽ tự động đẩy thông báo tiếng Việt có dấu chữ TO qua ntfy → Mi Fitness!

CHI TIẾT 13 CHẾ ĐỘ:
1. AI & Tin nhanh (ntfy):
   ⏮ Hỏi nhanh AI #1 | ⏯ Hỏi nhanh AI #2 | ⏭ Tải Crypto / Thời tiết / Tin HN. (Vào tab PC & AI -> Sửa 2 nút để đổi câu hỏi).

2. Nhạc điện thoại (Tính năng gốc):
   Điều khiển trực tiếp Spotify, YouTube Music, Zing MP3, TikTok đang phát trên điện thoại!
   ⏮ Bài trước | ⏯ Phát / Dừng | ⏭ Bài tiếp. Bấm 4 lần ⏯ bất cứ lúc nào để quay lại Menu Watch5 Hub!

3. Chỉ đường Maps (ntfy):
   Nhập điểm đến trên app. Khi di chuyển, app tự động báo tiếng Việt có dấu khi còn ~150m (Sắp rẽ) và ~40m (Rẽ ngay).
   ⏮ Bước trước | ⏯ Báo lại ngã rẽ | ⏭ Bước tiếp theo.

3. PC HUD & Slide:
   Xem CPU/RAM/Pin PC. Đổi kiểu điều khiển Slide / Cuộn trang / Âm lượng trong tab PC & AI.
   ⏮ Lùi | ⏯ Màn đen/Space/Play | ⏭ Tiếp.

4. Macro PC (12 phím tắt Windows):
   ⏮ Chọn trước | ⏯ Chạy ngay trên Windows | ⏭ Chọn tiếp (có báo kết quả qua ntfy).

5. RPG 3 Nút:
   ⏮ Đánh quái | ⏯ Thủ phản đòn | ⏭ Uống bình hồi máu.

6. Flashcard Cổ Tay:
   ⏮ Chưa thuộc | ⏯ Lật nghĩa (gửi nghĩa đầy đủ qua ntfy) | ⏭ Đã thuộc.

7. Tốc độ GPS Xe Máy:
   ⏮ Đặt lại Trip | ⏯ Bật/Tạm dừng GPS | ⏭ Gửi báo cáo Trip qua ntfy.

8. Tỷ số & Tập Gym:
   Tỷ số: ⏮ +1 Đội A | ⏯ Hoàn tác | ⏭ +1 Đội B.
   Gym: ⏮ -1 hiệp | ⏯ Bấm giờ nghỉ | ⏭ +1 hiệp (hết giờ nghỉ báo ntfy).

9. Pomodoro Tập Trung:
   ⏮ Đặt lại | ⏯ Chạy/Dừng | ⏭ Đổi phiên (chuyển phiên báo ntfy).

10. Tính nhẩm nhanh (Speed Math):
   ⏮ Chọn đáp án Trái | ⏯ Chọn Giữa | ⏭ Chọn Phải.

11. Bộ đếm đa năng (Counter):
   ⏮ -1 | ⏯ +1 (đạt mục tiêu báo ntfy) | ⏭ Đổi sang mục đếm khác.

12. Webhook & Nhà thông minh (HA):
   ⏮ Chọn URL trước | ⏯ Gọi HTTP Webhook & báo ntfy | ⏭ Chọn URL sau.
        """.trimIndent()

        AlertDialog.Builder(this)
            .setTitle("Hướng dẫn sử dụng 13 chế độ")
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
                setTextColor(Color.parseColor("#041B11"))
            } else {
                setTextColor(getColor(R.color.text_primary))
                strokeColor = ColorStateList.valueOf(getColor(R.color.border_bright))
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(6) }
            setOnClickListener { onClick() }
        }
    }
}
