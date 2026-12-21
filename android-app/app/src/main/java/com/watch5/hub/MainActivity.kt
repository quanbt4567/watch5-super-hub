package com.watch5.hub

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.watch5.hub.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private var lastRenderedMode: WatchMode? = null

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

        b.etPcUrl.setText(WatchHubEngine.pcUrl)
        b.swAsciiSafe.isChecked = WatchHubEngine.asciiSafe
        b.swComboMenu.isChecked = WatchHubEngine.comboMenuEnabled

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

        b.btnSavePcUrl.setOnClickListener {
            WatchHubEngine.saveSettings(b.etPcUrl.text.toString(), b.swAsciiSafe.isChecked, b.swComboMenu.isChecked)
            if (WatchHubEngine.isServiceRunning) {
                val i = Intent(this, Watch5BridgeService::class.java).apply { action = Watch5BridgeService.ACTION_RECONNECT_SSE }
                ContextCompat.startForegroundService(this, i)
            }
        }

        b.swAsciiSafe.setOnCheckedChangeListener { _, checked ->
            WatchHubEngine.saveSettings(b.etPcUrl.text.toString(), checked, b.swComboMenu.isChecked)
        }
        b.swComboMenu.setOnCheckedChangeListener { _, checked ->
            WatchHubEngine.saveSettings(b.etPcUrl.text.toString(), b.swAsciiSafe.isChecked, checked)
        }

        buildModeChips()
        renderAll()
    }

    override fun onStart() {
        super.onStart()
        WatchHubEngine.addListener(uiListener)
        renderAll()
    }

    override fun onStop() {
        WatchHubEngine.removeListener(uiListener)
        super.onStop()
    }

    private fun buildModeChips() {
        b.modeChipRow.removeAllViews()
        val emojis = mapOf(
            WatchMode.RPG to "⚔️",
            WatchMode.FLASHCARD to "🃏",
            WatchMode.GPS_SPEED to "🏍️",
            WatchMode.PC_HUD to "💻",
            WatchMode.MACRO to "🎛️",
            WatchMode.AI_FEED to "🤖",
            WatchMode.SCORE to "🏆",
            WatchMode.POMODORO to "⏱️"
        )
        for (m in WatchMode.values()) {
            val btn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = "${emojis[m]} ${m.label}"
                isAllCaps = false
                textSize = 13f
                cornerRadius = 24
                tag = m
                setOnClickListener { WatchHubEngine.selectMode(m) }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = 16 }
            b.modeChipRow.addView(btn, lp)
        }
    }

    private fun renderAll() {
        // Service Button
        if (WatchHubEngine.isServiceRunning) {
            b.btnToggleService.text = "⏹ Dừng Watch5 Service"
            b.btnToggleService.setBackgroundColor(getColor(R.color.danger))
            b.btnToggleService.setTextColor(Color.WHITE)
        } else {
            b.btnToggleService.text = "▶ Bật Watch5 Service"
            b.btnToggleService.setBackgroundColor(getColor(R.color.accent))
            b.btnToggleService.setTextColor(Color.parseColor("#03150A"))
        }

        // PC Status Pill
        if (WatchHubEngine.pcConnected) {
            b.tvPcStatus.text = "PC: ${WatchHubEngine.pcHostname}"
            b.tvPcStatus.setTextColor(getColor(R.color.accent))
        } else {
            b.tvPcStatus.text = "4G / Offline"
            b.tvPcStatus.setTextColor(getColor(R.color.amber))
        }

        // Watch Preview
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

        // Highlight active mode chip
        for (i in 0 until b.modeChipRow.childCount) {
            val btn = b.modeChipRow.getChildAt(i) as? MaterialButton ?: continue
            val active = btn.tag == WatchHubEngine.mode
            btn.setTextColor(if (active) getColor(R.color.accent) else getColor(R.color.text_muted))
            btn.strokeWidth = if (active) 3 else 1
        }

        renderModeDetails()

        // Logs
        val logText = synchronized(WatchHubEngine.logs) {
            WatchHubEngine.logs.take(12).joinToString("\n").ifBlank { "San sang. Bam Bat Watch5 Service." }
        }
        b.tvLogs.text = logText
    }

    private fun renderModeDetails() {
        val box = b.modeDetailContainer
        box.removeAllViews()

        // Show active AI approval card on top if any
        WatchHubEngine.activeApproval?.let { req ->
            box.addView(makeTitle("✋ AI Agent cần duyệt: ${req.question}", getColor(R.color.danger)))
            if (req.detail.isNotBlank()) box.addView(makeHint(req.detail))
            val row = makeRow()
            row.addView(makeSmallBtn("⏮ ${req.left}") { WatchHubEngine.sendApprovalAnswer(req.id, "left") })
            row.addView(makeSmallBtn("⏯ ${req.center}") { WatchHubEngine.sendApprovalAnswer(req.id, "center") })
            row.addView(makeSmallBtn("⏭ ${req.right}", primary = true) { WatchHubEngine.sendApprovalAnswer(req.id, "right") })
            box.addView(row)
            return
        }

        when (WatchHubEngine.mode) {
            WatchMode.RPG -> {
                box.addView(makeTitle("⚔️ Hầm Ngục 3 Nút — Tầng ${WatchHubEngine.rpgFloor}"))
                box.addView(makeHint("HP: ${WatchHubEngine.rpgHp}/${WatchHubEngine.rpgMaxHp} • ATK: ${WatchHubEngine.rpgAtk} • Bình: ${WatchHubEngine.rpgPotions} • Vàng: ${WatchHubEngine.rpgGold}G"))
                box.addView(makeHint("Quái: ${WatchHubEngine.rpgEnemyName} (${WatchHubEngine.rpgEnemyHp}/${WatchHubEngine.rpgEnemyMaxHp})"))
                box.addView(makeHint("Log: ${WatchHubEngine.rpgLastLog}"))
                box.addView(makeSmallBtn("🔄 Chơi lại từ Tầng 1") { WatchHubEngine.resetRpg() })
            }

            WatchMode.FLASHCARD -> {
                box.addView(makeTitle("🃏 Flashcard (${WatchHubEngine.fcMastered}/${WatchHubEngine.fcTotal} đã thuộc)"))
                box.addView(makeHint("⏮ Chưa thuộc • ⏯ Lật đáp án • ⏭ Đã thuộc"))
                val row = makeRow()
                row.addView(makeSmallBtn("IELTS", WatchHubEngine.fcDeckKey == "ielts") { WatchHubEngine.loadDeck("ielts") })
                row.addView(makeSmallBtn("Triết học", WatchHubEngine.fcDeckKey == "triet") { WatchHubEngine.loadDeck("triet") })
                row.addView(makeSmallBtn("Tự nhập", WatchHubEngine.fcDeckKey == "custom") { showCustomDeckDialog() })
                box.addView(row)
                box.addView(makeSmallBtn(if (WatchHubEngine.fcPrevFlips) "✅ Đang bật chế độ 2 nút (<< lật thẻ)" else "Chế độ 2 nút (<< lật Anh-Việt)", WatchHubEngine.fcPrevFlips) {
                    WatchHubEngine.updateFcPrevFlips(!WatchHubEngine.fcPrevFlips)
                })
            }

            WatchMode.GPS_SPEED -> {
                box.addView(makeTitle("🏍️ Đồng hồ Tốc Độ GPS Xe Máy"))
                box.addView(makeHint("Tốc độ: ${WatchHubEngine.gpsSpeedKmh} km/h • Quãng đường: ${String.format("%.2f", WatchHubEngine.gpsTripKm)} km • Max: ${WatchHubEngine.gpsMaxKmh} km/h"))
                box.addView(makeHint("Biến Redmi Watch 5 Active thành đồng hồ có GPS đo tốc độ thật khi chạy xe!"))
                val row = makeRow()
                row.addView(makeSmallBtn(if (WatchHubEngine.gpsActive) "⏸ Dừng GPS" else "▶ Bật đo GPS", true) {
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
                row.addView(makeSmallBtn("🔄 Reset Trip") { WatchHubEngine.resetGpsTrip() })
                box.addView(row)
            }

            WatchMode.PC_HUD -> {
                box.addView(makeTitle("💻 PC Live HUD & Remote Slide"))
                box.addView(makeHint("CPU: ${WatchHubEngine.pcCpu}% • RAM: ${WatchHubEngine.pcRamText} (${WatchHubEngine.pcRamPct}%) • ${WatchHubEngine.pcBatteryText}"))
                val row = makeRow()
                row.addView(makeSmallBtn("Slide", WatchHubEngine.pcRemoteProfile == "slides") { WatchHubEngine.pcRemoteProfile = "slides"; WatchHubEngine.notifyChanged() })
                row.addView(makeSmallBtn("Cuộn", WatchHubEngine.pcRemoteProfile == "scroll") { WatchHubEngine.pcRemoteProfile = "scroll"; WatchHubEngine.notifyChanged() })
                row.addView(makeSmallBtn("Loa PC", WatchHubEngine.pcRemoteProfile == "media") { WatchHubEngine.pcRemoteProfile = "media"; WatchHubEngine.notifyChanged() })
                box.addView(row)
            }

            WatchMode.MACRO -> {
                box.addView(makeTitle("🎛️ Wrist Macro Deck (12 lệnh PC)"))
                box.addView(makeHint("Trên đồng hồ: ⏮/⏭ chọn lệnh, ⏯ chạy ngay trên Windows!"))
                val chunked = WatchHubEngine.macros.chunked(2)
                for ((rowIdx, pair) in chunked.withIndex()) {
                    val row = makeRow()
                    pair.forEachIndexed { colIdx, m ->
                        val idx = rowIdx * 2 + colIdx
                        row.addView(makeSmallBtn("${m.icon} ${m.title}", idx == WatchHubEngine.macroIdx) {
                            WatchHubEngine.executeMacro(idx)
                        })
                    }
                    box.addView(row)
                }
            }

            WatchMode.AI_FEED -> {
                box.addView(makeTitle("🤖 AI & Tin Nhanh (${WatchHubEngine.feedSource})"))
                box.addView(makeHint("Crypto, Thời tiết, HackerNews & Gemini AI chạy trực tiếp bằng 4G không cần PC!"))
                val row = makeRow()
                row.addView(makeSmallBtn("🪙 Crypto", WatchHubEngine.feedType == "crypto") { WatchHubEngine.fetchFeed("crypto") })
                row.addView(makeSmallBtn("🌤️ Thời tiết", WatchHubEngine.feedType == "weather") { WatchHubEngine.fetchFeed("weather") })
                row.addView(makeSmallBtn("🔥 Tin HN", WatchHubEngine.feedType == "hn") { WatchHubEngine.fetchFeed("hn") })
                row.addView(makeSmallBtn("🖥️ PC", WatchHubEngine.feedType == "pc") { WatchHubEngine.fetchFeed("pc") })
                box.addView(row)
                val row2 = makeRow()
                row2.addView(makeSmallBtn("✨ Hỏi Gemini 4G", true) { showAskGeminiDialog() })
                row2.addView(makeSmallBtn("🔑 Cài Gemini Key") { showGeminiKeyDialog() })
                box.addView(row2)
            }

            WatchMode.SCORE -> {
                box.addView(makeTitle("🏆 Bảng Tỷ Số & Đếm Hiệp Gym"))
                val row = makeRow()
                row.addView(makeSmallBtn("⚽ Tỷ số", !WatchHubEngine.scoreIsGym) { WatchHubEngine.scoreIsGym = false; WatchHubEngine.notifyChanged() })
                row.addView(makeSmallBtn("🏋️ Tập Gym", WatchHubEngine.scoreIsGym) { WatchHubEngine.scoreIsGym = true; WatchHubEngine.notifyChanged() })
                row.addView(makeSmallBtn("🔄 Reset") { WatchHubEngine.resetScore() })
                box.addView(row)
            }

            WatchMode.POMODORO -> {
                box.addView(makeTitle("⏱️ Pomodoro — ${WatchHubEngine.formatMMSS(WatchHubEngine.pomoRemainingSec)}"))
                box.addView(makeHint("Chạy đếm ngược nền trong Service kể cả khi khóa màn hình điện thoại."))
                val row = makeRow()
                row.addView(makeSmallBtn(if (WatchHubEngine.pomoRunning) "⏸ Tạm dừng" else "▶ Chạy", true) { WatchHubEngine.handleButton("center", "app") })
                row.addView(makeSmallBtn("🔄 Reset") { WatchHubEngine.handleButton("prev", "app") })
                row.addView(makeSmallBtn("⏭ Đổi phiên") { WatchHubEngine.handleButton("next", "app") })
                box.addView(row)
            }
        }
        lastRenderedMode = WatchHubEngine.mode
    }

    private fun showGeminiKeyDialog() {
        val input = EditText(this).apply {
            setText(WatchHubEngine.geminiApiKey)
            hint = "Dán GEMINI_API_KEY của bạn"
            setPadding(24, 20, 24, 20)
        }
        AlertDialog.Builder(this)
            .setTitle("Cài đặt Gemini API Key (4G)")
            .setView(input)
            .setPositiveButton("Lưu") { _, _ -> WatchHubEngine.saveGeminiKey(input.text.toString()) }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showAskGeminiDialog() {
        val input = EditText(this).apply {
            hint = "Nhập câu hỏi (trả lời tự phân trang lên đồng hồ)..."
            setPadding(24, 20, 24, 20)
        }
        AlertDialog.Builder(this)
            .setTitle("Hỏi Gemini AI (chạy thẳng 4G)")
            .setView(input)
            .setPositiveButton("Hỏi & Đẩy lên ĐH") { _, _ -> WatchHubEngine.askGemini4G(input.text.toString()) }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showCustomDeckDialog() {
        val input = EditText(this).apply {
            setText(WatchHubEngine.getCustomDeckRaw())
            minLines = 5
            hint = "Mỗi dòng: Mặt trước | Mặt sau"
            setPadding(24, 20, 24, 20)
        }
        AlertDialog.Builder(this)
            .setTitle("Bộ thẻ Flashcard tự nhập")
            .setView(input)
            .setPositiveButton("Lưu & Học") { _, _ -> WatchHubEngine.saveCustomDeck(input.text.toString()) }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun makeTitle(txt: String, color: Int = getColor(R.color.text_primary)) = TextView(this).apply {
        text = txt
        setTextColor(color)
        textSize = 15f
        setTypeface(null, android.graphics.Typeface.BOLD)
    }

    private fun makeHint(txt: String) = TextView(this).apply {
        text = txt
        setTextColor(getColor(R.color.text_muted))
        textSize = 13f
        setPadding(0, 6, 0, 2)
    }

    private fun makeRow() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, 10, 0, 0)
    }

    private fun makeSmallBtn(label: String, primary: Boolean = false, onClick: () -> Unit): Button {
        return MaterialButton(this, null, if (primary) com.google.android.material.R.attr.materialButtonStyle else com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            cornerRadius = 18
            if (primary) {
                setBackgroundColor(getColor(R.color.accent))
                setTextColor(Color.parseColor("#03150A"))
            } else {
                setTextColor(getColor(R.color.text_primary))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = 8
            }
            setOnClickListener { onClick() }
        }
    }
}
