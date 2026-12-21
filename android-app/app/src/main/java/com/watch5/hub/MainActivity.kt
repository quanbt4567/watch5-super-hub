package com.watch5.hub

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.watch5.hub.databinding.ActivityMainBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private var updateBannerDismissed = false
    private var downloadDialog: AlertDialog? = null
    private var downloadDialogBar: ProgressBar? = null
    private var downloadDialogText: TextView? = null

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
        WatchHubEngine.init(this)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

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
        b.swAsciiSafe.isChecked = WatchHubEngine.asciiSafe
        b.swComboMenu.isChecked = WatchHubEngine.comboMenuEnabled
        b.swFc2Btn.isChecked = WatchHubEngine.fcPrevFlips

        // Bottom Navigation
        b.bottomNav.setOnItemSelectedListener { item ->
            b.pageWatch.visibility = if (item.itemId == R.id.nav_watch) View.VISIBLE else View.GONE
            b.pageApps.visibility = if (item.itemId == R.id.nav_apps) View.VISIBLE else View.GONE
            b.pagePc.visibility = if (item.itemId == R.id.nav_pc) View.VISIBLE else View.GONE
            b.pageSettings.visibility = if (item.itemId == R.id.nav_settings) View.VISIBLE else View.GONE
            true
        }

        // Watch Stage Controls
        b.btnToggleService.setOnClickListener {
            if (WatchHubEngine.isServiceRunning) {
                stopService(Intent(this, Watch5BridgeService::class.java))
            } else {
                val i = Intent(this, Watch5BridgeService::class.java).apply { action = Watch5BridgeService.ACTION_START }
                ContextCompat.startForegroundService(this, i)
            }
        }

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

        b.btnFeedCrypto.setOnClickListener { WatchHubEngine.selectMode(WatchMode.AI_FEED); WatchHubEngine.fetchFeed("crypto"); b.bottomNav.selectedItemId = R.id.nav_watch }
        b.btnFeedWeather.setOnClickListener { WatchHubEngine.selectMode(WatchMode.AI_FEED); WatchHubEngine.fetchFeed("weather"); b.bottomNav.selectedItemId = R.id.nav_watch }
        b.btnFeedHn.setOnClickListener { WatchHubEngine.selectMode(WatchMode.AI_FEED); WatchHubEngine.fetchFeed("hn"); b.bottomNav.selectedItemId = R.id.nav_watch }
        b.btnAskGemini.setOnClickListener { showAskGeminiDialog() }

        // Settings Tab
        b.btnSaveSettings.setOnClickListener {
            WatchHubEngine.saveSettings(b.etPcUrl.text.toString(), b.swAsciiSafe.isChecked, b.swComboMenu.isChecked)
            WatchHubEngine.saveGeminiKey(b.etGeminiKey.text.toString())
            if (WatchHubEngine.isServiceRunning) {
                val i = Intent(this, Watch5BridgeService::class.java).apply { action = Watch5BridgeService.ACTION_RECONNECT_SSE }
                ContextCompat.startForegroundService(this, i)
            }
            Toast.makeText(this, "Đã lưu cấu hình!", Toast.LENGTH_SHORT).show()
        }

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

        // Silent auto-check on app launch (once per session)
        if (!AppUpdater.autoCheckedThisSession) {
            AppUpdater.autoCheckedThisSession = true
            triggerUpdateCheck(silent = true)
        } else {
            refreshUpdateUi()
        }
    }

    override fun onStart() {
        super.onStart()
        WatchHubEngine.addListener(uiListener)
        renderAll()
    }

    override fun onResume() {
        super.onResume()
        // Auto-resume APK installation after user returns from "Install unknown apps" Settings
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
        Toast.makeText(this, "Đã đổi chế độ PC: $profile", Toast.LENGTH_SHORT).show()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun renderAll() {
        // Top Status Pills
        if (WatchHubEngine.isServiceRunning) {
            b.tvServicePill.text = "● LIVE"
            b.tvServicePill.setTextColor(getColor(R.color.accent))
            b.tvServicePill.setBackgroundResource(R.drawable.bg_pill_live)
            b.btnToggleService.text = "⏹ Tạm dừng Watch5 Service"
            b.btnToggleService.backgroundTintList = ColorStateList.valueOf(getColor(R.color.danger))
            b.btnToggleService.setTextColor(Color.WHITE)
            b.tvWatchBt.text = "BT ● LIVE"
            b.tvWatchBt.setTextColor(getColor(R.color.cyan))
        } else {
            b.tvServicePill.text = "○ Tắt"
            b.tvServicePill.setTextColor(getColor(R.color.text_muted))
            b.tvServicePill.setBackgroundResource(R.drawable.bg_pill)
            b.btnToggleService.text = "▶ Khởi chạy Watch5 Service"
            b.btnToggleService.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent))
            b.btnToggleService.setTextColor(Color.parseColor("#041B11"))
            b.tvWatchBt.text = "BT ○ OFF"
            b.tvWatchBt.setTextColor(getColor(R.color.text_muted))
        }

        if (WatchHubEngine.pcConnected) {
            b.tvPcStatus.text = "PC ●"
            b.tvPcStatus.setTextColor(getColor(R.color.accent))
            b.tvPcHostName.text = "${WatchHubEngine.pcHostname} (Đang nối)"
            b.tvPcHostName.setTextColor(getColor(R.color.accent))
            b.tvMetricCpu.text = "${WatchHubEngine.pcCpu}%"
            b.tvMetricRam.text = "${WatchHubEngine.pcRamPct}%"
            b.tvMetricBat.text = WatchHubEngine.pcBatteryText.replace("Pin ", "")
        } else {
            b.tvPcStatus.text = "4G"
            b.tvPcStatus.setTextColor(getColor(R.color.amber))
            b.tvPcHostName.text = "Offline (Đang chạy độc lập 4G)"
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
                else -> getColor(R.color.accent)
            }
        )
        b.tvWatchTitle.text = disp.title
        b.tvWatchArtist.text = disp.artist

        // Approval Banner
        val req = WatchHubEngine.activeApproval
        if (req != null) {
            b.approvalBanner.visibility = View.VISIBLE
            b.tvApprovalTitle.text = "✋ AI cần duyệt: ${req.question}"
            b.tvApprovalDetail.text = req.detail.ifBlank { "Bấm nút trên đồng hồ hoặc chọn bên dưới để gửi lệnh về PC." }
            b.btnApproveLeft.text = "⏮ ${req.left}"
            b.btnApproveRight.text = "⏭ ${req.right}"
        } else {
            b.approvalBanner.visibility = View.GONE
        }

        // Highlight PC profile buttons
        highlightProfBtn(b.btnProfSlide, WatchHubEngine.pcRemoteProfile == "slides")
        highlightProfBtn(b.btnProfScroll, WatchHubEngine.pcRemoteProfile == "scroll")
        highlightProfBtn(b.btnProfMedia, WatchHubEngine.pcRemoteProfile == "media")
        b.tvFeedCurrent.text = "Nguồn hiện tại: ${WatchHubEngine.feedSource} (${WatchHubEngine.feedPages.size} trang)"

        renderActiveModeCard()
        renderAppsBentoGrid()

        // Logs
        b.tvLogs.text = synchronized(WatchHubEngine.logs) {
            WatchHubEngine.logs.take(15).joinToString("\n").ifBlank { "Chưa có sự kiện nào." }
        }
    }

    private fun highlightProfBtn(btn: MaterialButton, active: Boolean) {
        btn.setTextColor(if (active) getColor(R.color.cobalt) else getColor(R.color.text_secondary))
        btn.strokeColor = ColorStateList.valueOf(if (active) getColor(R.color.cobalt) else getColor(R.color.border_bright))
    }

    private fun renderActiveModeCard() {
        val box = b.activeModeCard
        box.removeAllViews()

        when (WatchHubEngine.mode) {
            WatchMode.RPG -> {
                box.addView(makeSectionTitle("⚔️ Hầm Ngục 3 Nút — Tầng ${WatchHubEngine.rpgFloor}"))
                box.addView(makeSubText("Quái: ${WatchHubEngine.rpgEnemyName} (${WatchHubEngine.rpgEnemyHp}/${WatchHubEngine.rpgEnemyMaxHp} HP)"))

                // Player HP Bar
                val hpPct = (WatchHubEngine.rpgHp * 100 / WatchHubEngine.rpgMaxHp.coerceAtLeast(1)).coerceIn(0, 100)
                box.addView(makeLabeledBar("Máu của bạn: ${WatchHubEngine.rpgHp}/${WatchHubEngine.rpgMaxHp}", hpPct, getColor(R.color.accent)))
                val ePct = (WatchHubEngine.rpgEnemyHp * 100 / WatchHubEngine.rpgEnemyMaxHp.coerceAtLeast(1)).coerceIn(0, 100)
                box.addView(makeLabeledBar("Máu quái vật: ${WatchHubEngine.rpgEnemyHp}/${WatchHubEngine.rpgEnemyMaxHp}", ePct, getColor(R.color.danger)))

                box.addView(makeSubText("⚔️ ATK ${WatchHubEngine.rpgAtk}   •   🧪 Bình ${WatchHubEngine.rpgPotions}   •   🪙 ${WatchHubEngine.rpgGold}G"))
                box.addView(makeSubText("💬 ${WatchHubEngine.rpgLastLog}", getColor(R.color.cyan)))
                val row = makeRow()
                row.addView(makeBtn("🔄 Chơi lại Tầng 1", false) { WatchHubEngine.resetRpg() })
                box.addView(row)
            }

            WatchMode.FLASHCARD -> {
                box.addView(makeSectionTitle("🃏 Flashcard Cổ Tay (${WatchHubEngine.fcMastered}/${WatchHubEngine.fcTotal})"))
                val front = WatchHubEngine.fcQueue.firstOrNull()?.first ?: "🎉 Đã thuộc hết!"
                val back = if (WatchHubEngine.fcFlipped) WatchHubEngine.fcQueue.firstOrNull()?.second ?: "" else "Chạm vào thẻ này hoặc bấm ⏯ để lật nghĩa"

                val cardWell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_well)
                    setPadding(dp(16), dp(18), dp(16), dp(18))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(10)
                    }
                    setOnClickListener { WatchHubEngine.handleButton("center", "app") }
                    addView(TextView(context).apply {
                        text = front
                        setTextColor(Color.WHITE)
                        textSize = 20f
                        setTypeface(null, Typeface.BOLD)
                    })
                    addView(TextView(context).apply {
                        text = back
                        setTextColor(getColor(R.color.cyan))
                        textSize = 14f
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
                box.addView(makeSectionTitle("🏍️ Đồng hồ Tốc Độ GPS Xe Máy"))
                val bigSpeed = TextView(this).apply {
                    text = "${WatchHubEngine.gpsSpeedKmh} km/h"
                    setTextColor(if (WatchHubEngine.gpsActive) getColor(R.color.accent) else getColor(R.color.text_muted))
                    textSize = 36f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(10), 0, dp(4))
                }
                box.addView(bigSpeed)
                box.addView(makeSubText("Quãng đường: ${String.format(Locale.US, "%.2f", WatchHubEngine.gpsTripKm)} km   •   Tốc độ tối đa: ${WatchHubEngine.gpsMaxKmh} km/h").apply {
                    gravity = Gravity.CENTER
                })
                val row = makeRow()
                row.addView(makeBtn(if (WatchHubEngine.gpsActive) "⏸ Dừng GPS" else "▶ Bật đo GPS", true) {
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
                row.addView(makeBtn("🔄 Reset Trip", false) { WatchHubEngine.resetGpsTrip() })
                box.addView(row)
            }

            WatchMode.SCORE -> {
                box.addView(makeSectionTitle("🏆 Tỷ số & Tập Gym"))
                val bigScore = TextView(this).apply {
                    text = if (!WatchHubEngine.scoreIsGym) {
                        "${WatchHubEngine.teamA}   ${WatchHubEngine.scoreA}  :  ${WatchHubEngine.scoreB}   ${WatchHubEngine.teamB}"
                    } else {
                        "Hiệp ${WatchHubEngine.gymSet}/${WatchHubEngine.gymTarget}  •  ${WatchHubEngine.formatMMSS(WatchHubEngine.gymRestRemaining)}"
                    }
                    setTextColor(Color.WHITE)
                    textSize = 24f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(12), 0, dp(8))
                }
                box.addView(bigScore)
                val row = makeRow()
                row.addView(makeBtn("⚽ Tỷ số", !WatchHubEngine.scoreIsGym) { WatchHubEngine.scoreIsGym = false; WatchHubEngine.notifyChanged() })
                row.addView(makeBtn("🏋️ Tập Gym", WatchHubEngine.scoreIsGym) { WatchHubEngine.scoreIsGym = true; WatchHubEngine.notifyChanged() })
                row.addView(makeBtn("🔄 Reset", false) { WatchHubEngine.resetScore() })
                box.addView(row)
            }

            WatchMode.POMODORO -> {
                box.addView(makeSectionTitle("⏱️ Pomodoro Tập Trung"))
                val bigClock = TextView(this).apply {
                    text = WatchHubEngine.formatMMSS(WatchHubEngine.pomoRemainingSec)
                    setTextColor(if (WatchHubEngine.pomoIsFocus) getColor(R.color.accent) else getColor(R.color.cyan))
                    textSize = 40f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, dp(4))
                }
                box.addView(bigClock)
                box.addView(makeSubText("${if (WatchHubEngine.pomoIsFocus) "Phiên Tập Trung" else "Giờ Nghỉ Ngơi"} #${WatchHubEngine.pomoSession}").apply {
                    gravity = Gravity.CENTER
                })
                val row = makeRow()
                row.addView(makeBtn(if (WatchHubEngine.pomoRunning) "⏸ Tạm dừng" else "▶ Bắt đầu", true) { WatchHubEngine.handleButton("center", "app") })
                row.addView(makeBtn("🔄 Đặt lại", false) { WatchHubEngine.handleButton("prev", "app") })
                row.addView(makeBtn("⏭ Đổi phiên", false) { WatchHubEngine.handleButton("next", "app") })
                box.addView(row)
            }

            WatchMode.PC_HUD -> {
                box.addView(makeSectionTitle("💻 PC Live HUD & Slide Remote"))
                box.addView(makeSubText("CPU ${WatchHubEngine.pcCpu}% • RAM ${WatchHubEngine.pcRamText} • ${WatchHubEngine.pcBatteryText}"))
                box.addView(makeSubText("Mở tab PC & AI bên dưới để đổi chế độ Slide/Cuộn/Loa hoặc chạy 12 Macro Windows."))
                val row = makeRow()
                row.addView(makeBtn("Mở bảng PC & Stream Deck", true) { b.bottomNav.selectedItemId = R.id.nav_pc })
                box.addView(row)
            }

            WatchMode.MACRO -> {
                val m = WatchHubEngine.macros[WatchHubEngine.macroIdx]
                box.addView(makeSectionTitle("🎛️ Macro PC đang chọn: ${m.icon} ${m.title}"))
                box.addView(makeSubText(m.desc))
                val row = makeRow()
                row.addView(makeBtn("▶ Chạy ngay trên Windows", true) { WatchHubEngine.executeMacro(WatchHubEngine.macroIdx) })
                row.addView(makeBtn("Mở 12 Macro", false) { b.bottomNav.selectedItemId = R.id.nav_pc })
                box.addView(row)
            }

            WatchMode.AI_FEED -> {
                val p = WatchHubEngine.feedPages.getOrNull(WatchHubEngine.feedPageIdx)
                box.addView(makeSectionTitle("🤖 ${WatchHubEngine.feedSource} (${WatchHubEngine.feedPageIdx + 1}/${WatchHubEngine.feedPages.size})"))
                box.addView(makeSubText(p?.title ?: "", Color.WHITE))
                box.addView(makeSubText(p?.artist ?: "", getColor(R.color.cyan)))
                val row = makeRow()
                row.addView(makeBtn("✨ Hỏi Gemini 4G", true) { showAskGeminiDialog() })
                row.addView(makeBtn("Đổi nguồn tin", false) { b.bottomNav.selectedItemId = R.id.nav_pc })
                box.addView(row)
            }
        }
    }

    private fun renderAppsBentoGrid() {
        val container = b.appsBentoContainer
        container.removeAllViews()

        val meta = listOf(
            Triple(WatchMode.RPG, "⚔️", "Đánh quái, lên tầng & Boss"),
            Triple(WatchMode.FLASHCARD, "🃏", "IELTS, Triết học & Tự nhập"),
            Triple(WatchMode.GPS_SPEED, "🏍️", "Đo km/h & Trip bằng GPS ĐT"),
            Triple(WatchMode.PC_HUD, "💻", "CPU/RAM & Chuyển Slide PC"),
            Triple(WatchMode.MACRO, "🎛️", "12 phím tắt điều khiển Windows"),
            Triple(WatchMode.AI_FEED, "🤖", "Crypto, Thời tiết, HN & Gemini"),
            Triple(WatchMode.SCORE, "🏆", "Bảng tỷ số & Đếm hiệp Gym"),
            Triple(WatchMode.POMODORO, "⏱️", "Hẹn giờ tập trung chạy ngầm")
        )

        for (pair in meta.chunked(2)) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(10)
                }
            }
            pair.forEachIndexed { colIdx, (mode, icon, desc) ->
                val active = WatchHubEngine.mode == mode
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(if (active) R.drawable.bg_card_active else R.drawable.bg_card)
                    setPadding(dp(14), dp(14), dp(14), dp(14))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (colIdx == 0) marginEnd = dp(5) else marginStart = dp(5)
                    }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        WatchHubEngine.selectMode(mode)
                        b.bottomNav.selectedItemId = R.id.nav_watch
                    }
                    addView(TextView(context).apply {
                        text = icon
                        textSize = 24f
                    })
                    addView(TextView(context).apply {
                        text = mode.label
                        setTextColor(if (active) getColor(R.color.accent) else getColor(R.color.text_primary))
                        textSize = 15f
                        setTypeface(null, Typeface.BOLD)
                        setPadding(0, dp(8), 0, dp(3))
                    })
                    addView(TextView(context).apply {
                        text = desc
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
        for ((rIdx, trio) in WatchHubEngine.macros.chunked(3).withIndex()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(8)
                }
            }
            trio.forEachIndexed { cIdx, m ->
                val idx = rIdx * 3 + cIdx
                val pad = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setBackgroundResource(R.drawable.bg_card)
                    setPadding(dp(8), dp(12), dp(8), dp(12))
                    layoutParams = LinearLayout.LayoutParams(0, dp(92), 1f).apply {
                        if (cIdx > 0) marginStart = dp(4)
                        if (cIdx < 2) marginEnd = dp(4)
                    }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        WatchHubEngine.executeMacro(idx)
                        Toast.makeText(context, "Đang gửi: ${m.title}", Toast.LENGTH_SHORT).show()
                    }
                    addView(TextView(context).apply {
                        text = m.icon
                        textSize = 22f
                        gravity = Gravity.CENTER
                    })
                    addView(TextView(context).apply {
                        text = m.title
                        setTextColor(getColor(R.color.text_secondary))
                        textSize = 11f
                        gravity = Gravity.CENTER
                        maxLines = 2
                        setPadding(0, dp(6), 0, 0)
                    })
                }
                row.addView(pad)
            }
            container.addView(row)
        }
    }

    private fun showAskGeminiDialog() {
        val input = EditText(this).apply {
            hint = "VD: Tom tat 3 quy luat phep bien chung..."
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        AlertDialog.Builder(this)
            .setTitle("✨ Hỏi Gemini AI (4G)")
            .setView(input)
            .setPositiveButton("Hỏi & Đẩy lên đồng hồ") { _, _ ->
                WatchHubEngine.selectMode(WatchMode.AI_FEED)
                WatchHubEngine.askGemini4G(input.text.toString())
                b.bottomNav.selectedItemId = R.id.nav_watch
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    // ==================== IN-APP OTA UPDATER ====================

    private fun triggerUpdateCheck(silent: Boolean) {
        if (!silent) {
            b.btnCheckUpdate.isEnabled = false
            b.btnCheckUpdate.text = "⏳ Đang kiểm tra GitHub Releases..."
            b.tvUpdateStatus.text = "Đang kết nối GitHub..."
            b.tvUpdateStatus.setTextColor(getColor(R.color.cyan))
        }
        AppUpdater.checkLatestRelease(this) { release, hasUpdate, error ->
            if (isFinishing || isDestroyed) return@checkLatestRelease
            b.btnCheckUpdate.isEnabled = true

            if (error != null) {
                if (!silent) {
                    b.tvUpdateStatus.text = "⚠️ $error"
                    b.tvUpdateStatus.setTextColor(getColor(R.color.amber))
                    b.btnCheckUpdate.text = "🔄 Thử kiểm tra lại"
                    Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                }
                return@checkLatestRelease
            }

            refreshUpdateUi()

            if (hasUpdate && release != null) {
                if (!silent) {
                    showUpdateDialog(release)
                }
            } else if (!silent && release != null) {
                val cur = AppUpdater.getCurrentVersionName(this)
                b.tvUpdateStatus.text = "✅ Bạn đang dùng bản mới nhất (v$cur)"
                b.tvUpdateStatus.setTextColor(getColor(R.color.accent))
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
                b.tvUpdateBannerTitle.text = "🚀 Bản mới ${rel.tagName} đã sẵn sàng!"
                b.tvUpdateBannerSub.text = "Bản hiện tại v$cur • Dung lượng ${AppUpdater.formatSizeMb(rel.apkSizeBytes)} • Bấm để cập nhật trong app."
            }
            b.tvUpdateStatus.text = "🆕 Có bản mới ${rel.tagName} (${AppUpdater.formatSizeMb(rel.apkSizeBytes)}) — hiện tại v$cur"
            b.tvUpdateStatus.setTextColor(getColor(R.color.accent))
            b.btnCheckUpdate.text = "⬇️ Tải & Cài đặt ${rel.tagName}"
            b.btnCheckUpdate.backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent))
            b.btnCheckUpdate.setTextColor(Color.parseColor("#041B11"))
        } else {
            b.updateBanner.visibility = View.GONE
            if (!AppUpdater.isDownloading) {
                b.btnCheckUpdate.text = "🔄 Kiểm tra cập nhật ngay"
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
            .setTitle("🚀 Cập nhật ${release.tagName}")
            .setMessage(
                "Phiên bản hiện tại: v$cur\n" +
                "Phiên bản mới: ${release.tagName} (${AppUpdater.formatSizeMb(release.apkSizeBytes)})\n\n" +
                "Có gì mới:\n$cleanNotes"
            )
            .setPositiveButton("⬇️ Tải & Cài ngay") { _, _ ->
                startApkDownload(release)
            }
            .setNegativeButton("Để sau", null)
            .show()
    }

    private fun startApkDownload(release: ReleaseInfo) {
        b.pbUpdateDownload.visibility = View.VISIBLE
        b.pbUpdateDownload.progress = 0
        b.btnCheckUpdate.isEnabled = false
        b.btnCheckUpdate.text = "⬇️ Đang tải ${release.tagName}..."
        b.tvUpdateStatus.text = "Đang tải ${release.apkName}..."
        b.tvUpdateStatus.setTextColor(getColor(R.color.cyan))

        // Build clean progress dialog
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
            progressTintList = ColorStateList.valueOf(getColor(R.color.accent))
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

                if (error != null || file == null) {
                    val msg = error ?: "Tải thất bại"
                    b.tvUpdateStatus.text = "⚠️ $msg"
                    b.tvUpdateStatus.setTextColor(getColor(R.color.danger))
                    Toast.makeText(this, "Lỗi cập nhật: $msg", Toast.LENGTH_LONG).show()
                    return@downloadApk
                }

                b.tvUpdateStatus.text = "✅ Đã tải xong ${release.tagName}, đang mở trình cài đặt..."
                b.tvUpdateStatus.setTextColor(getColor(R.color.accent))

                if (!AppUpdater.canInstallPackages(this)) {
                    AlertDialog.Builder(this)
                        .setTitle("Cấp quyền cài đặt bản cập nhật")
                        .setMessage(
                            "Android cần bạn bật quyền \"Cài đặt ứng dụng không xác định\" cho Watch5 Hub (chỉ cần bật 1 lần duy nhất).\n\n" +
                            "Sau khi bật công tắc và bấm quay lại, bản cập nhật ${release.tagName} sẽ tự động cài ngay!"
                        )
                        .setPositiveButton("Mở Cài đặt") { _, _ ->
                            AppUpdater.openInstallPermissionSettings(this)
                        }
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
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        AlertDialog.Builder(this)
            .setTitle("Bộ thẻ Flashcard tự nhập")
            .setView(input)
            .setPositiveButton("Lưu & Học") { _, _ -> WatchHubEngine.saveCustomDeck(input.text.toString()) }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun makeSectionTitle(txt: String) = TextView(this).apply {
        text = txt
        setTextColor(getColor(R.color.text_primary))
        textSize = 16f
        setTypeface(null, Typeface.BOLD)
    }

    private fun makeSubText(txt: String, color: Int = getColor(R.color.text_muted)) = TextView(this).apply {
        text = txt
        setTextColor(color)
        textSize = 13f
        setPadding(0, dp(6), 0, 0)
    }

    private fun makeLabeledBar(label: String, pct: Int, tint: Int): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, 0)
            addView(TextView(context).apply {
                text = label
                setTextColor(getColor(R.color.text_secondary))
                textSize = 12f
            })
            addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = pct
                progressTintList = ColorStateList.valueOf(tint)
                progressBackgroundTintList = ColorStateList.valueOf(getColor(R.color.surface_3))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(8)).apply {
                    topMargin = dp(4)
                }
            })
        }
    }

    private fun makeRow() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, dp(12), 0, 0)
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
            if (primary) {
                backgroundTintList = ColorStateList.valueOf(getColor(R.color.accent))
                setTextColor(Color.parseColor("#041B11"))
            } else {
                setTextColor(getColor(R.color.text_primary))
                strokeColor = ColorStateList.valueOf(getColor(R.color.border_bright))
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(6) }
            setOnClickListener { onClick() }
        }
    }
}
