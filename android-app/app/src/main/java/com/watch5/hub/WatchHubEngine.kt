package com.watch5.hub

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

enum class WatchMode(val label: String, val tag: String) {
    RPG("RPG 3 Nut", "RPG 3 NUT"),
    FLASHCARD("Flashcard", "FLASHCARD"),
    GPS_SPEED("GPS Toc Do", "GPS SPEED"),
    PC_HUD("PC HUD & Slide", "PC HUD"),
    MACRO("Macro Deck PC", "MACRO PC"),
    AI_FEED("AI & Tin Nhanh", "AI / FEED"),
    SCORE("Ty So & Gym", "TY SO"),
    POMODORO("Pomodoro", "POMODORO")
}

data class WatchDisplay(
    val title: String,
    val artist: String,
    val modeTag: String,
    val isMenu: Boolean = false,
    val isApproval: Boolean = false
)

data class ApprovalRequest(
    val id: String,
    val question: String,
    val detail: String,
    val left: String,
    val center: String,
    val right: String,
    var showingDetail: Boolean = false
)

data class PcMacro(val id: String, val icon: String, val title: String, val desc: String)

data class FeedPage(val title: String, val artist: String)

object WatchHubEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var prefs: SharedPreferences? = null

    var isServiceRunning: Boolean = false
    var pcConnected: Boolean = false
    var pcHostname: String = "--"
    var pcUrl: String = "http://10.11.4.179:3456"
    var geminiApiKey: String = ""
    var geminiModel: String = "gemini-helium"
    var asciiSafe: Boolean = true
    var comboMenuEnabled: Boolean = true
    var fcPrevFlips: Boolean = false

    // GPS Speedometer & Trip state (Gives Redmi Watch 5 Active live phone GPS!)
    var gpsSpeedKmh: Int = 0
    var gpsMaxKmh: Int = 0
    var gpsTripKm: Double = 0.0
    var gpsActive: Boolean = false
    var gpsHasFix: Boolean = false

    var mode: WatchMode = WatchMode.RPG
    var wristMenuOpen: Boolean = false
    var wristMenuIdx: Int = 0
    var activeApproval: ApprovalRequest? = null

    private var lastBtn: String? = null
    private var lastBtnAt: Long = 0L

    // Telemetry
    var pcCpu: Int = 0
    var pcRamText: String = "--"
    var pcRamPct: Int = 0
    var pcBatteryText: String = "--"
    var pcRemoteProfile: String = "slides"
    var pcLastAction: String = ""
    var customHudTitle: String? = null
    var customHudArtist: String? = null

    // RPG state
    var rpgFloor = 1
    var rpgHp = 100
    var rpgMaxHp = 100
    var rpgAtk = 14
    var rpgPotions = 3
    var rpgGold = 0
    var rpgPhase = "combat" // combat | shop | dead
    var rpgEnemyName = "Slime Da"
    var rpgEnemyHp = 32
    var rpgEnemyMaxHp = 32
    var rpgEnemyAtk = 7
    var rpgEnemyGold = 12
    var rpgLastLog = "Bat dau tai Tang 1!"

    // Flashcard state
    var fcDeckKey = "ielts"
    val fcQueue = mutableListOf<Pair<String, String>>()
    var fcMastered = 0
    var fcTotal = 0
    var fcFlipped = false

    private val builtInIelts = listOf(
        "Ubiquitous" to "Co mat khap noi, pho bien",
        "Ephemeral" to "Ngan ngui, phu du",
        "Pragmatic" to "Thuc te, thuc dung",
        "Mitigate" to "Giam thieu, lam diu bot",
        "Resilient" to "Kien cuong, phuc hoi nhanh",
        "Ambiguous" to "Mo ho, nhieu nghia",
        "Idempotent" to "Goi nhieu lan ket qua nhu mot",
        "Latency" to "Do tre phan hoi he thong",
        "Bottleneck" to "Nut that co chai hieu nang",
        "Arbitrary" to "Tuy tien, ngau nhien",
        "Alleviate" to "Lam giam bot kho khan",
        "Consensus" to "Su dong thuan chung"
    )

    private val builtInTriet = listOf(
        "Vat chat (Lenin)" to "Thuc tai khach quan, doc lap y thuc",
        "Y thuc la gi?" to "Hinh anh chu quan cua the gioi khach quan",
        "2 nguyen ly PBCDV" to "Lien he pho bien & Su phat trien",
        "3 quy luat co ban" to "Luong-Chat | Mau thuan | Phu dinh",
        "6 cap pham tru" to "Rieng-Chung | NN-KQ | Tat-Ngau | ND-HT...",
        "Thuc tien la gi?" to "Hoat dong vat chat co muc dich XH",
        "3 hinh thuc thuc tien" to "SX vat chat | CT-XH | Thuc nghiem KH",
        "LLSX gom gi?" to "Nguoi lao dong + Tu lieu san xuat",
        "QHSX gom 3 mat" to "So huu TLSX | Quan ly | Phan phoi SP",
        "CSHT & KTTT" to "CSHT quyet dinh KTTT; KTTT tac dong lai"
    )

    // 12 Windows PC Macros
    val macros = listOf(
        PcMacro("lock", "🔒", "Khoa man hinh PC", "LockWorkStation ngay lap tuc"),
        PcMacro("screen_off", "🖥️", "Tat man hinh (nen)", "PC van tai/render ngam"),
        PcMacro("minimize_all", "🗂️", "Ve Desktop (Win+D)", "Thu gon toan bo cua so"),
        PcMacro("mute", "🔇", "Tat / Bat tieng PC", "Mute/Unmute loa Windows"),
        PcMacro("vol_up", "🔊", "Tang am luong PC", "Tang loa +4%"),
        PcMacro("vol_down", "🔉", "Giam am luong PC", "Giam loa -4%"),
        PcMacro("mic_mute", "🎙️", "Tat / Bat Mic", "Ctrl+Shift+M (Teams/Meet)"),
        PcMacro("screenshot", "📸", "Chup man hinh PC", "Luu PNG vao Pictures"),
        PcMacro("media_toggle", "⏯️", "Play / Pause PC", "Dung/Phat video Windows"),
        PcMacro("alt_tab", "🪟", "Chuyen cua so", "Alt + Tab tren PC"),
        PcMacro("sleep_30", "🌙", "Hen tat PC 30p", "shutdown /s /t 1800"),
        PcMacro("cancel_shutdown", "🛑", "Huy hen tat PC", "shutdown /a")
    )
    var macroIdx = 0
    var macroLastStatus = ""

    // AI & Live Feeds (works via PC OR standalone 4G!)
    var feedType = "crypto" // crypto | weather | hn | pc
    var feedSource = "Binance 4G Live"
    var feedPages = mutableListOf(FeedPage("Bam || de tai Tin/Crypto", "Chay duoc ca 4G khong can PC"))
    var feedPageIdx = 0

    // Scoreboard & Gym
    var scoreIsGym = false
    var teamA = "DOI A"
    var teamB = "DOI B"
    var scoreA = 0
    var scoreB = 0
    private val scoreHistory = mutableListOf<String>()
    var gymSet = 0
    var gymTarget = 4
    var gymRestDefault = 60
    var gymRestRemaining = 60
    var gymResting = false

    // Pomodoro
    var pomoFocusMin = 25
    var pomoBreakMin = 5
    var pomoIsFocus = true
    var pomoRunning = false
    var pomoRemainingSec = 25 * 60
    var pomoSession = 1

    // Event Logs
    val logs = mutableListOf<String>()

    // Listeners (UI + MediaSession service)
    private val listeners = mutableSetOf<() -> Unit>()
    var onWatchNotificationRequest: ((String, String) -> Unit)? = null

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences("watch5_hub_prefs", Context.MODE_PRIVATE)
        pcUrl = prefs?.getString("pc_url", "http://10.11.4.179:3456") ?: "http://10.11.4.179:3456"
        geminiApiKey = prefs?.getString("gemini_key", "") ?: ""
        geminiModel = prefs?.getString("gemini_model", "gemini-helium")?.ifBlank { "gemini-helium" } ?: "gemini-helium"
        asciiSafe = prefs?.getBoolean("ascii_safe", true) ?: true
        comboMenuEnabled = prefs?.getBoolean("combo_menu", true) ?: true
        fcPrevFlips = prefs?.getBoolean("fc_prev_flips", false) ?: false
        loadRpg()
        loadDeck(fcDeckKey)
    }

    fun addListener(l: () -> Unit) {
        listeners.add(l)
    }

    fun removeListener(l: () -> Unit) {
        listeners.remove(l)
    }

    fun notifyChanged() {
        listeners.forEach { it.invoke() }
    }

    fun addLog(msg: String) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        synchronized(logs) {
            logs.add(0, "[$ts] $msg")
            if (logs.size > 50) logs.removeAt(logs.lastIndex)
        }
        notifyChanged()
    }

    fun saveGeminiKey(key: String) {
        geminiApiKey = key.trim()
        prefs?.edit()?.putString("gemini_key", geminiApiKey)?.apply()
        addLog("Da luu Gemini API Key (chay 4G doc lap)")
        notifyChanged()
    }

    fun saveGeminiModel(model: String) {
        geminiModel = model.trim().ifBlank { "gemini-helium" }
        prefs?.edit()?.putString("gemini_model", geminiModel)?.apply()
        addLog("Da doi Gemini model -> $geminiModel")
        notifyChanged()
    }

    fun updateFcPrevFlips(enabled: Boolean) {
        fcPrevFlips = enabled
        prefs?.edit()?.putBoolean("fc_prev_flips", enabled)?.apply()
        notifyChanged()
    }

    fun updateGps(speedMps: Float, deltaMeters: Float) {
        gpsHasFix = true
        val kmh = (speedMps * 3.6f).roundToInt().coerceAtLeast(0)
        gpsSpeedKmh = if (kmh < 2) 0 else kmh
        if (gpsSpeedKmh > gpsMaxKmh) gpsMaxKmh = gpsSpeedKmh
        if (deltaMeters in 2f..250f && gpsSpeedKmh >= 2) {
            gpsTripKm += deltaMeters / 1000.0
        }
        if (mode == WatchMode.GPS_SPEED) notifyChanged()
    }

    fun resetGpsTrip() {
        gpsSpeedKmh = 0
        gpsMaxKmh = 0
        gpsTripKm = 0.0
        addLog("Da dat lai chuyen di GPS")
        notifyChanged()
    }

    fun askGemini4G(prompt: String) {
        if (prompt.isBlank()) return
        val key = geminiApiKey
        if (key.isBlank()) {
            feedSource = "Chua co Key"
            feedPages = mutableListOf(FeedPage("Chua nhap Gemini Key", "Bam nut Gemini Key trong app"))
            feedPageIdx = 0
            notifyChanged()
            return
        }
        feedSource = "Gemini ($geminiModel)"
        feedPages = mutableListOf(FeedPage("Dang hoi $geminiModel...", prompt.take(44)))
        feedPageIdx = 0
        notifyChanged()
        scope.launch {
            try {
                val modelId = geminiModel.ifBlank { "gemini-helium" }
                val url = "https://generativelanguage.googleapis.com/v1beta/models/${URLEncoder.encode(modelId, "UTF-8")}:generateContent?key=${URLEncoder.encode(key, "UTF-8")}"
                val payload = JSONObject().put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(
                                JSONObject().put(
                                    "text",
                                    "Tra loi cuc ky ngan gon (toi da 45 tu, khong markdown) de doc tren dong ho thong minh. Cau hoi: $prompt"
                                )
                            )
                        )
                    )
                )
                val res = httpPostJson(url, payload)
                val answer = res?.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    ?: res?.optJSONObject("error")?.optString("message")
                    ?: "Khong co phan hoi"
                feedPages = paginateText(answer, "Gemini").toMutableList()
                feedPageIdx = 0
                addLog("Gemini 4G tra ve ${feedPages.size} trang")
            } catch (e: Exception) {
                feedPages = mutableListOf(FeedPage("Loi Gemini 4G", (e.message ?: "Kiem tra mang").take(46)))
                feedPageIdx = 0
            }
            notifyChanged()
        }
    }

    private fun paginateText(text: String, header: String, lineMax: Int = 38): List<FeedPage> {
        val clean = text.replace(Regex("[*#`_\r]"), "").replace(Regex("\\s+"), " ").trim()
        if (clean.isBlank()) return listOf(FeedPage(header, "Khong co noi dung"))
        val words = clean.split(" ")
        val lines = mutableListOf<String>()
        var curr = ""
        for (w in words) {
            val cand = if (curr.isEmpty()) w else "$curr $w"
            if (cand.length <= lineMax) curr = cand
            else {
                if (curr.isNotEmpty()) lines.add(curr)
                curr = w.take(lineMax)
            }
        }
        if (curr.isNotEmpty()) lines.add(curr)
        val total = (lines.size + 1) / 2
        val pages = mutableListOf<FeedPage>()
        var i = 0
        while (i < lines.size) {
            val pNum = i / 2 + 1
            pages.add(FeedPage("[$pNum/$total] ${lines[i]}", lines.getOrNull(i + 1) ?: "($header - Het)"))
            i += 2
        }
        return pages
    }

    fun saveSettings(url: String, ascii: Boolean, combo: Boolean) {
        pcUrl = url.trim().trimEnd('/')
        asciiSafe = ascii
        comboMenuEnabled = combo
        prefs?.edit()
            ?.putString("pc_url", pcUrl)
            ?.putBoolean("ascii_safe", asciiSafe)
            ?.putBoolean("combo_menu", comboMenuEnabled)
            ?.apply()
        addLog("Da luu cau hinh PC: $pcUrl")
        notifyChanged()
    }

    fun toWatchText(s: String): String {
        if (!asciiSafe) return s
        val norm = Normalizer.normalize(s, Normalizer.Form.NFD)
        return norm.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace("đ", "d").replace("Đ", "D")
    }

    // ------------------------------------------------------------------
    // 3-Button Router (<< prev | || center | >> next)
    // ------------------------------------------------------------------
    fun handleButton(btn: String, source: String = "watch") {
        val now = System.currentTimeMillis()
        // Detect Wrist Mini-OS Combo: << then >> within 950ms
        if (activeApproval == null && !wristMenuOpen && comboMenuEnabled &&
            btn == "next" && lastBtn == "prev" && (now - lastBtnAt) < 950L
        ) {
            lastBtn = null
            openWristMenu()
            return
        }
        lastBtn = btn
        lastBtnAt = now

        addLog("Nut [${btn.uppercase()}] ($source) -> ${if (activeApproval != null) "APPROVAL" else if (wristMenuOpen) "MENU" else mode.name}")

        // 1. High-Priority Wrist Approval
        activeApproval?.let { req ->
            when (btn) {
                "prev" -> sendApprovalAnswer(req.id, "left")
                "next" -> sendApprovalAnswer(req.id, "right")
                "center" -> {
                    if (req.detail.isNotBlank() && !req.showingDetail) {
                        req.showingDetail = true
                        notifyChanged()
                    } else {
                        sendApprovalAnswer(req.id, "center")
                    }
                }
            }
            return
        }

        // 2. Mini-OS 3-Button Wrist Launcher
        if (wristMenuOpen) {
            val all = WatchMode.values()
            when (btn) {
                "prev" -> wristMenuIdx = (wristMenuIdx - 1 + all.size) % all.size
                "next" -> wristMenuIdx = (wristMenuIdx + 1) % all.size
                "center" -> {
                    mode = all[wristMenuIdx]
                    wristMenuOpen = false
                    addLog("Mini-OS mo: ${mode.label}")
                }
            }
            notifyChanged()
            return
        }

        // 3. Active Wrist App
        when (mode) {
            WatchMode.RPG -> handleRpg(btn)
            WatchMode.FLASHCARD -> handleFlashcard(btn)
            WatchMode.GPS_SPEED -> handleGps(btn)
            WatchMode.PC_HUD -> handlePcRemote(btn)
            WatchMode.MACRO -> handleMacro(btn)
            WatchMode.AI_FEED -> handleFeed(btn)
            WatchMode.SCORE -> handleScore(btn)
            WatchMode.POMODORO -> handlePomodoro(btn)
        }
    }

    private fun handleGps(btn: String) {
        when (btn) {
            "prev" -> resetGpsTrip()
            "center" -> {
                gpsActive = !gpsActive
                addLog(if (gpsActive) "Bat do toc do GPS" else "Tam dung GPS")
                notifyChanged()
            }
            "next" -> {
                onWatchNotificationRequest?.invoke(
                    "GPS Trip: ${String.format(Locale.US, "%.2f", gpsTripKm)} km",
                    "Toc do: $gpsSpeedKmh km/h | Max: $gpsMaxKmh km/h"
                )
            }
        }
    }

    fun openWristMenu() {
        wristMenuIdx = WatchMode.values().indexOf(mode).coerceAtLeast(0)
        wristMenuOpen = true
        addLog("Mo Mini-OS Menu tren dong ho")
        notifyChanged()
    }

    fun selectMode(newMode: WatchMode) {
        mode = newMode
        wristMenuOpen = false
        pcLastAction = ""
        notifyChanged()
    }

    fun getDisplay(): WatchDisplay {
        activeApproval?.let { req ->
            return if (req.showingDetail && req.detail.isNotBlank()) {
                WatchDisplay(
                    toWatchText(req.detail).take(54),
                    toWatchText("<<${req.left} ||${req.center} >>${req.right}").take(54),
                    "AI CHI TIET",
                    isApproval = true
                )
            } else {
                WatchDisplay(
                    toWatchText("DUYET: ${req.question}").take(54),
                    toWatchText("<<${req.left} ||${req.center} >>${req.right}").take(54),
                    "AI DUYET",
                    isApproval = true
                )
            }
        }

        if (wristMenuOpen) {
            val all = WatchMode.values()
            val app = all[wristMenuIdx]
            return WatchDisplay(
                toWatchText("MENU [${wristMenuIdx + 1}/${all.size}] ${app.label}"),
                "<<Truoc ||MoApp >>Sau",
                "MINI-OS",
                isMenu = true
            )
        }

        return when (mode) {
            WatchMode.RPG -> when (rpgPhase) {
                "shop" -> WatchDisplay(
                    toWatchText("THANG T$rpgFloor! ${rpgGold}G | HP $rpgHp"),
                    "<<+ATK(25) ||Tiep >>+Mau(20)",
                    "RPG SHOP"
                )
                "dead" -> WatchDisplay(
                    "GAME OVER - Tang $rpgFloor",
                    "Bam || de choi lai",
                    "RPG OVER"
                )
                else -> WatchDisplay(
                    toWatchText("T$rpgFloor $rpgEnemyName:$rpgEnemyHp | HP:$rpgHp"),
                    "<<Danh ||Thu >>Hoi($rpgPotions)",
                    "RPG 3 NUT"
                )
            }

            WatchMode.FLASHCARD -> {
                if (fcQueue.isEmpty()) {
                    WatchDisplay("XONG $fcTotal/$fcTotal THE!", "Bam || de hoc lai", "FLASHCARD")
                } else {
                    val (front, back) = fcQueue[0]
                    val idx = "[${fcMastered + 1}/$fcTotal]"
                    if (!fcFlipped) {
                        WatchDisplay(toWatchText("$idx $front").take(54), "<<Chua ||Lat >>Thuoc", "FLASHCARD")
                    } else {
                        WatchDisplay(toWatchText("=> $back").take(54), toWatchText("$front | >>Thuoc").take(54), "DAP AN")
                    }
                }
            }

            WatchMode.GPS_SPEED -> {
                val tripStr = String.format(Locale.US, "%.2f", gpsTripKm)
                val line1 = if (!gpsActive) {
                    "GPS TAM DUNG | ${tripStr}km"
                } else if (!gpsHasFix) {
                    "Dang bat tin hieu GPS..."
                } else {
                    "$gpsSpeedKmh km/h | Trip ${tripStr}km"
                }
                WatchDisplay(line1, "Max $gpsMaxKmh | <<Reset ||Bat/Tat", "GPS SPEED")
            }

            WatchMode.PC_HUD -> {
                if (!customHudTitle.isNullOrBlank()) {
                    WatchDisplay(toWatchText(customHudTitle!!).take(54), toWatchText(customHudArtist ?: "PC Alert").take(54), "PC ALERT")
                } else if (!pcConnected) {
                    WatchDisplay("PC: Offline (4G Mode)", "Cau hinh Tailscale/LAN", "PC HUD")
                } else {
                    val hint = when (pcRemoteProfile) {
                        "scroll" -> "<<PgUp ||Space >>PgDn"
                        "media" -> "<<Vol- ||Play >>Vol+"
                        else -> "<<LuiSlide ||Den >>Next"
                    }
                    WatchDisplay(
                        toWatchText("CPU $pcCpu% | RAM $pcRamPct% | $pcBatteryText").take(54),
                        toWatchText(pcLastAction.ifBlank { hint }).take(54),
                        "PC HUD"
                    )
                }
            }

            WatchMode.MACRO -> {
                val m = macros[macroIdx]
                WatchDisplay(
                    toWatchText("[${macroIdx + 1}/${macros.size}] ${m.title}").take(54),
                    toWatchText(if (macroLastStatus.isNotBlank()) "OK: $macroLastStatus" else "<<Chon ||CHAY >>Chon").take(54),
                    "MACRO PC"
                )
            }

            WatchMode.AI_FEED -> {
                val p = feedPages.getOrNull(feedPageIdx) ?: FeedPage("AI & Feed", "Bam || de tai")
                WatchDisplay(toWatchText(p.title).take(54), toWatchText(p.artist).take(54), "AI / FEED")
            }

            WatchMode.SCORE -> {
                if (!scoreIsGym) {
                    WatchDisplay(
                        toWatchText("$teamA  $scoreA - $scoreB  $teamB"),
                        toWatchText("<<+1 $teamA ||Undo >>+1 $teamB").take(54),
                        "TY SO"
                    )
                } else {
                    val rest = if (gymResting) "NGHI ${formatMMSS(gymRestRemaining)}" else "SAN SANG"
                    WatchDisplay("Hiep $gymSet/$gymTarget | $rest", "<<-1Hiep ||Nghi >>+1Hiep", "GYM TRACK")
                }
            }

            WatchMode.POMODORO -> {
                val label = if (pomoIsFocus) "TAP TRUNG" else "NGHI NGOI"
                val st = if (pomoRunning) "||" else ">"
                WatchDisplay("$label ${formatMMSS(pomoRemainingSec)} [#$pomoSession]", "<<Reset ${st}Chay/Dung >>Doi", "POMODORO")
            }
        }
    }

    // ------------------------------------------------------------------
    // 1. RPG Engine
    // ------------------------------------------------------------------
    private fun loadRpg() {
        val p = prefs ?: return
        rpgFloor = p.getInt("rpg_floor", 1)
        rpgHp = p.getInt("rpg_hp", 100)
        rpgMaxHp = p.getInt("rpg_max_hp", 100)
        rpgAtk = p.getInt("rpg_atk", 14)
        rpgPotions = p.getInt("rpg_potions", 3)
        rpgGold = p.getInt("rpg_gold", 0)
        rpgPhase = p.getString("rpg_phase", "combat") ?: "combat"
        spawnEnemy(rpgFloor, keepCurrentHp = p.contains("rpg_enemy_hp"), savedHp = p.getInt("rpg_enemy_hp", 32))
    }

    private fun saveRpg() {
        prefs?.edit()
            ?.putInt("rpg_floor", rpgFloor)
            ?.putInt("rpg_hp", rpgHp)
            ?.putInt("rpg_max_hp", rpgMaxHp)
            ?.putInt("rpg_atk", rpgAtk)
            ?.putInt("rpg_potions", rpgPotions)
            ?.putInt("rpg_gold", rpgGold)
            ?.putString("rpg_phase", rpgPhase)
            ?.putInt("rpg_enemy_hp", rpgEnemyHp)
            ?.apply()
    }

    fun resetRpg() {
        rpgFloor = 1; rpgHp = 100; rpgMaxHp = 100; rpgAtk = 14; rpgPotions = 3; rpgGold = 0
        rpgPhase = "combat"
        spawnEnemy(1)
        rpgLastLog = "Bat dau hanh trinh moi tai Tang 1!"
        saveRpg()
        notifyChanged()
    }

    private fun spawnEnemy(floor: Int, keepCurrentHp: Boolean = false, savedHp: Int = 32) {
        val isBoss = floor % 5 == 0
        val names = listOf("Slime Da", "Goblin Trom", "Soi Bong Dem", "Bo Xuong")
        val baseHps = listOf(32, 44, 56, 70)
        val baseAtks = listOf(7, 10, 12, 15)
        val baseGolds = listOf(12, 18, 24, 32)
        val idx = (floor - 1) % 4
        val scale = 1.0 + (floor - 1) * 0.16
        rpgEnemyName = if (isBoss) "BOSS T$floor" else names[idx]
        rpgEnemyMaxHp = ((if (isBoss) 115 else baseHps[idx]) * scale).roundToInt()
        rpgEnemyHp = if (keepCurrentHp) savedHp.coerceIn(1, rpgEnemyMaxHp) else rpgEnemyMaxHp
        rpgEnemyAtk = ((if (isBoss) 20 else baseAtks[idx]) * (1.0 + (floor - 1) * 0.12)).roundToInt()
        rpgEnemyGold = ((if (isBoss) 80 else baseGolds[idx]) * scale).roundToInt()
    }

    private fun handleRpg(btn: String) {
        if (rpgPhase == "dead") {
            if (btn == "center" || btn == "next") resetRpg()
            return
        }
        if (rpgPhase == "shop") {
            when (btn) {
                "prev" -> if (rpgGold >= 25) { rpgGold -= 25; rpgAtk += 4; rpgLastLog = "Ren kiem +4 ATK (-25G)" } else rpgLastLog = "Thieu vang (25G)"
                "next" -> if (rpgGold >= 20) { rpgGold -= 20; rpgPotions += 1; rpgLastLog = "Mua +1 Binh mau (-20G)" } else rpgLastLog = "Thieu vang (20G)"
                "center" -> { rpgFloor += 1; spawnEnemy(rpgFloor); rpgPhase = "combat"; rpgLastLog = "Len Tang $rpgFloor: gap $rpgEnemyName" }
            }
            saveRpg(); notifyChanged(); return
        }

        var enemyDmg = max(1, rpgEnemyAtk + Random.nextInt(-2, 3))
        val actionMsg = when (btn) {
            "prev" -> {
                val crit = Random.nextFloat() < 0.25f
                val dmg = ((rpgAtk + Random.nextInt(-1, 4)) * (if (crit) 1.6 else 1.0)).roundToInt()
                rpgEnemyHp = max(0, rpgEnemyHp - dmg)
                if (crit) "CHI MANG -$dmg!" else "Danh -$dmg"
            }
            "center" -> {
                val counter = max(4, (rpgAtk * 0.55).roundToInt())
                rpgEnemyHp = max(0, rpgEnemyHp - counter)
                enemyDmg = max(1, (enemyDmg * 0.35).roundToInt())
                "Thu phan -$counter"
            }
            else -> {
                if (rpgPotions > 0) {
                    rpgPotions -= 1
                    val heal = (rpgMaxHp * 0.45).roundToInt()
                    rpgHp = min(rpgMaxHp, rpgHp + heal)
                    enemyDmg = (enemyDmg * 0.6).roundToInt()
                    "Hoi +$heal HP"
                } else "Het binh mau!"
            }
        }

        if (rpgEnemyHp <= 0) {
            rpgGold += rpgEnemyGold
            rpgHp = min(rpgMaxHp, rpgHp + 12)
            rpgPhase = "shop"
            rpgLastLog = "Ha $rpgEnemyName! +${rpgEnemyGold}G"
        } else {
            rpgHp = max(0, rpgHp - enemyDmg)
            if (rpgHp <= 0) {
                rpgPhase = "dead"
                rpgLastLog = "Guc o Tang $rpgFloor! Bam || choi lai"
            } else {
                rpgLastLog = "$actionMsg | Quai danh -$enemyDmg"
            }
        }
        saveRpg()
        notifyChanged()
    }

    // ------------------------------------------------------------------
    // 2. Flashcard Engine
    // ------------------------------------------------------------------
    fun getCustomDeckRaw(): String {
        return prefs?.getString("fc_custom", "Ephemeral | Ngan ngui, phu du\nIdempotent | Goi nhieu lan ket qua nhu mot")
            ?: "Ephemeral | Ngan ngui, phu du"
    }

    fun saveCustomDeck(raw: String) {
        prefs?.edit()?.putString("fc_custom", raw)?.apply()
        loadDeck("custom")
    }

    fun loadDeck(key: String) {
        fcDeckKey = key
        fcQueue.clear()
        val list = when (key) {
            "triet" -> builtInTriet
            "custom" -> getCustomDeckRaw().lines()
                .map { it.trim() }
                .filter { it.contains("|") }
                .map {
                    val i = it.indexOf("|")
                    it.substring(0, i).trim() to it.substring(i + 1).trim()
                }
                .filter { it.first.isNotEmpty() && it.second.isNotEmpty() }
                .ifEmpty { listOf("Chua co the" to "Nhap the dang Mat truoc | Mat sau") }
            else -> builtInIelts
        }
        fcQueue.addAll(list)
        fcMastered = 0
        fcTotal = fcQueue.size
        fcFlipped = false
        notifyChanged()
    }

    private fun handleFlashcard(btn: String) {
        if (fcQueue.isEmpty()) {
            if (btn == "center" || btn == "next" || btn == "prev") loadDeck(fcDeckKey)
            return
        }
        if (btn == "center" || (btn == "prev" && fcPrevFlips)) {
            fcFlipped = !fcFlipped
        } else if (btn == "next") {
            fcQueue.removeAt(0); fcMastered += 1; fcFlipped = false
        } else if (btn == "prev") {
            fcQueue.add(fcQueue.removeAt(0)); fcFlipped = false
        }
        notifyChanged()
    }

    // ------------------------------------------------------------------
    // 3 & 4. PC Remote & 12 Windows Macros
    // ------------------------------------------------------------------
    private fun handlePcRemote(btn: String) {
        scope.launch {
            val res = httpPostJson("$pcUrl/api/remote", JSONObject().put("action", btn).put("profile", pcRemoteProfile))
            if (res?.optBoolean("ok") == true) {
                pcLastAction = res.optString("label", btn)
                addLog("PC Remote: $pcLastAction")
            } else {
                pcLastAction = "PC Offline"
                addLog("Khong gui duoc lenh PC (kiem tra LAN/Tailscale)")
            }
            notifyChanged()
        }
    }

    fun executeMacro(idx: Int) {
        macroIdx = idx.coerceIn(0, macros.lastIndex)
        val m = macros[macroIdx]
        macroLastStatus = "Dang chay..."
        notifyChanged()
        scope.launch {
            val res = httpPostJson("$pcUrl/api/macro", JSONObject().put("macro", m.id))
            macroLastStatus = if (res?.optBoolean("ok") == true) {
                res.optString("detail", "OK")
            } else {
                "PC Offline"
            }
            addLog("Macro [${m.id}] -> $macroLastStatus")
            notifyChanged()
        }
    }

    private fun handleMacro(btn: String) {
        when (btn) {
            "prev" -> { macroIdx = (macroIdx - 1 + macros.size) % macros.size; macroLastStatus = ""; notifyChanged() }
            "next" -> { macroIdx = (macroIdx + 1) % macros.size; macroLastStatus = ""; notifyChanged() }
            "center" -> executeMacro(macroIdx)
        }
    }

    // ------------------------------------------------------------------
    // 5. AI & Live Feeds (Works on 4G Standalone AND via PC Server!)
    // ------------------------------------------------------------------
    fun fetchFeed(type: String, city: String = "Ho Chi Minh") {
        feedType = type
        feedPages = mutableListOf(FeedPage("Dang tai $type...", "Cho 1 giay..."))
        feedPageIdx = 0
        notifyChanged()

        scope.launch {
            // Try PC server first if type == pc or PC is connected
            if (type == "pc" || pcConnected) {
                val res = httpGetJson("$pcUrl/api/feed?type=${URLEncoder.encode(type, "UTF-8")}&city=${URLEncoder.encode(city, "UTF-8")}")
                if (res?.optBoolean("ok") == true) {
                    val arr = res.optJSONArray("pages")
                    if (arr != null && arr.length() > 0) {
                        val list = mutableListOf<FeedPage>()
                        for (i in 0 until arr.length()) {
                            val o = arr.getJSONObject(i)
                            list.add(FeedPage(o.optString("title"), o.optString("artist")))
                        }
                        feedSource = res.optString("source", type)
                        feedPages = list
                        feedPageIdx = 0
                        notifyChanged()
                        return@launch
                    }
                }
            }

            // Direct 4G Standalone Fetch (no PC needed!)
            val standalone = fetchStandaloneFeed4G(type, city)
            feedSource = standalone.first
            feedPages = standalone.second.toMutableList()
            feedPageIdx = 0
            notifyChanged()
        }
    }

    private fun fetchStandaloneFeed4G(type: String, city: String): Pair<String, List<FeedPage>> {
        return try {
            when (type) {
                "crypto" -> {
                    val raw = httpGetString("https://api.binance.com/api/v3/ticker/24hr?symbols=%5B%22BTCUSDT%22,%22ETHUSDT%22,%22SOLUSDT%22%5D")
                    val arr = JSONArray(raw)
                    val list = mutableListOf<FeedPage>()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val sym = o.optString("symbol").replace("USDT", "")
                        val price = String.format(Locale.US, "%,.2f", o.optDouble("lastPrice"))
                        val chg = o.optDouble("priceChangePercent")
                        val sign = if (chg >= 0) "+" else ""
                        list.add(FeedPage("[${i + 1}/${arr.length()}] $sym: $$price", "24h: $sign${String.format(Locale.US, "%.2f", chg)}% | 4G Live"))
                    }
                    "Binance 4G" to list
                }
                "weather" -> {
                    val raw = httpGetString("https://wttr.in/${URLEncoder.encode(city, "UTF-8")}?format=j1")
                    val root = JSONObject(raw)
                    val cur = root.getJSONArray("current_condition").getJSONObject(0)
                    val today = root.getJSONArray("weather").getJSONObject(0)
                    val desc = cur.getJSONArray("weatherDesc").getJSONObject(0).optString("value", "Clear")
                    "Thoi tiet 4G" to listOf(
                        FeedPage("[1/2] $city: ${cur.optString("temp_C")}C", "$desc | Am ${cur.optString("humidity")}%"),
                        FeedPage("[2/2] Hom nay: ${today.optString("mintempC")}-${today.optString("maxtempC")}C", "Gio ${cur.optString("windspeedKmph")}km/h | UV ${cur.optString("uvIndex")}")
                    )
                }
                "hn" -> {
                    val ids = JSONArray(httpGetString("https://hacker-news.firebaseio.com/v0/topstories.json"))
                    val list = mutableListOf<FeedPage>()
                    for (i in 0 until min(5, ids.length())) {
                        val s = JSONObject(httpGetString("https://hacker-news.firebaseio.com/v0/item/${ids.getInt(i)}.json"))
                        list.add(FeedPage("[${i + 1}/5] ${s.optString("title").take(44)}", "${s.optInt("score")} pts | ${s.optInt("descendants")} cmt"))
                    }
                    "HackerNews 4G" to list
                }
                else -> "PC Offline" to listOf(FeedPage("Khong noi duoc PC", "Dung Crypto/Thoi tiet/HN tren 4G"))
            }
        } catch (e: Exception) {
            "Loi mang" to listOf(FeedPage("Loi tai $type", (e.message ?: "Kiem tra 4G").take(46)))
        }
    }

    private fun handleFeed(btn: String) {
        when (btn) {
            "prev" -> { feedPageIdx = (feedPageIdx - 1 + feedPages.size) % max(1, feedPages.size); notifyChanged() }
            "next" -> { feedPageIdx = (feedPageIdx + 1) % max(1, feedPages.size); notifyChanged() }
            "center" -> {
                val order = listOf("crypto", "weather", "hn", "pc")
                val next = order[(order.indexOf(feedType) + 1) % order.size]
                fetchFeed(next)
            }
        }
    }

    // ------------------------------------------------------------------
    // 6. Scoreboard & Gym
    // ------------------------------------------------------------------
    private fun handleScore(btn: String) {
        if (!scoreIsGym) {
            when (btn) {
                "prev" -> { scoreA += 1; scoreHistory.add("A") }
                "next" -> { scoreB += 1; scoreHistory.add("B") }
                "center" -> {
                    val last = scoreHistory.removeLastOrNull()
                    if (last == "A" && scoreA > 0) scoreA -= 1
                    if (last == "B" && scoreB > 0) scoreB -= 1
                }
            }
        } else {
            when (btn) {
                "prev" -> { gymSet = max(0, gymSet - 1); gymResting = false }
                "next" -> { gymSet += 1; gymRestRemaining = gymRestDefault; gymResting = true }
                "center" -> {
                    gymResting = !gymResting
                    if (gymResting && gymRestRemaining <= 0) gymRestRemaining = gymRestDefault
                }
            }
        }
        notifyChanged()
    }

    fun resetScore() {
        scoreA = 0; scoreB = 0; scoreHistory.clear()
        gymSet = 0; gymResting = false; gymRestRemaining = gymRestDefault
        notifyChanged()
    }

    // ------------------------------------------------------------------
    // 7. Pomodoro & 1-Second Tick
    // ------------------------------------------------------------------
    private fun handlePomodoro(btn: String) {
        when (btn) {
            "center" -> pomoRunning = !pomoRunning
            "prev" -> { pomoRunning = false; pomoRemainingSec = (if (pomoIsFocus) pomoFocusMin else pomoBreakMin) * 60 }
            "next" -> switchPomoPhase()
        }
        notifyChanged()
    }

    private fun switchPomoPhase() {
        if (pomoIsFocus) {
            pomoIsFocus = false
            pomoRemainingSec = pomoBreakMin * 60
        } else {
            pomoIsFocus = true
            pomoSession += 1
            pomoRemainingSec = pomoFocusMin * 60
        }
    }

    fun onOneSecondTick() {
        var changed = false
        if (pomoRunning) {
            pomoRemainingSec -= 1
            if (pomoRemainingSec <= 0) {
                switchPomoPhase()
                val title = if (pomoIsFocus) "Pomodoro: Bat dau Tap Trung!" else "Pomodoro: Den gio Nghi ngoi!"
                onWatchNotificationRequest?.invoke(title, "Phien #$pomoSession")
                addLog(title)
            }
            changed = true
        }
        if (gymResting) {
            gymRestRemaining -= 1
            if (gymRestRemaining <= 0) {
                gymResting = false
                gymRestRemaining = 0
                onWatchNotificationRequest?.invoke("Het gio nghi Gym!", "Vao hiep ${gymSet + 1}/$gymTarget nao!")
                addLog("Het gio nghi Gym!")
            }
            changed = true
        }
        if (changed) notifyChanged()
    }

    // ------------------------------------------------------------------
    // Wrist AI Approval Answer & SSE Event Ingestion
    // ------------------------------------------------------------------
    fun sendApprovalAnswer(id: String, choice: String) {
        activeApproval = null
        notifyChanged()
        scope.launch {
            val res = httpPostJson("$pcUrl/api/ask-watch/answer", JSONObject().put("id", id).put("choice", choice))
            addLog("Gui ket qua duyet [$choice] -> ${if (res?.optBoolean("ok") == true) "OK" else "Loi"}")
        }
    }

    fun onSseEvent(event: String, dataStr: String) {
        try {
            val obj = JSONObject(dataStr)
            when (event) {
                "init", "telemetry" -> {
                    pcConnected = true
                    val t = obj.optJSONObject("telemetry")
                    if (t != null) {
                        pcHostname = t.optString("hostname", "PC")
                        pcCpu = t.optInt("cpu", 0)
                        pcRamPct = t.optInt("ramPercent", 0)
                        pcRamText = "${t.optDouble("ramUsedGb")}/${t.optDouble("ramTotalGb")}GB"
                        pcBatteryText = if (t.isNull("batteryPercent")) "AC" else "Pin ${t.optInt("batteryPercent")}%"
                    }
                    val hud = obj.optJSONObject("customHud")
                    customHudTitle = hud?.optString("title")
                    customHudArtist = hud?.optString("artist")
                    if (obj.has("remoteProfile")) pcRemoteProfile = obj.optString("remoteProfile", pcRemoteProfile)
                    notifyChanged()
                }
                "hud" -> {
                    val hud = obj.optJSONObject("customHud")
                    customHudTitle = hud?.optString("title")
                    customHudArtist = hud?.optString("artist")
                    notifyChanged()
                }
                "push_pages" -> {
                    val arr = obj.optJSONArray("pages")
                    if (arr != null && arr.length() > 0) {
                        val list = mutableListOf<FeedPage>()
                        for (i in 0 until arr.length()) {
                            val o = arr.getJSONObject(i)
                            list.add(FeedPage(o.optString("title"), o.optString("artist")))
                        }
                        feedSource = obj.optString("source", "Muse Agent")
                        feedPages = list
                        feedPageIdx = 0
                        addLog("Nhan ${list.size} trang tu $feedSource")
                        notifyChanged()
                    }
                }
                "ask_watch" -> {
                    val req = ApprovalRequest(
                        id = obj.optString("id"),
                        question = obj.optString("question", "Xac nhan?"),
                        detail = obj.optString("detail", ""),
                        left = obj.optString("left", "Huy"),
                        center = obj.optString("center", "Xem"),
                        right = obj.optString("right", "DUYET")
                    )
                    activeApproval = req
                    addLog("AI yeu cau duyet: ${req.question}")
                    onWatchNotificationRequest?.invoke("AI Can Duyet!", "${req.question} (<< ${req.left} | >> ${req.right})")
                    notifyChanged()
                }
                "ask_resolved" -> {
                    if (activeApproval?.id == obj.optString("id")) {
                        activeApproval = null
                        notifyChanged()
                    }
                }
                "notify" -> {
                    val title = obj.optString("title", "Watch5 Alert")
                    val message = obj.optString("message", "")
                    addLog("Alert: $title - $message")
                    onWatchNotificationRequest?.invoke(title, message)
                }
            }
        } catch (_: Exception) {
            // ignore malformed frame
        }
    }

    fun formatMMSS(sec: Int): String {
        val s = max(0, sec)
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
    }

    // ------------------------------------------------------------------
    // Lightweight Stdlib HTTP Helpers
    // ------------------------------------------------------------------
    private fun httpGetString(urlStr: String): String {
        val conn = URL(urlStr).openConnection() as HttpURLConnection
        conn.connectTimeout = 5000
        conn.readTimeout = 6000
        conn.setRequestProperty("User-Agent", "Watch5HubAndroid/1.0")
        return try {
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGetJson(urlStr: String): JSONObject? {
        return try {
            JSONObject(httpGetString(urlStr))
        } catch (_: Exception) {
            null
        }
    }

    private fun httpPostJson(urlStr: String, body: JSONObject): JSONObject? {
        return try {
            val conn = URL(urlStr).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 4000
            conn.readTimeout = 6000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
            val text = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            conn.disconnect()
            if (text.isNotBlank()) JSONObject(text) else null
        } catch (_: Exception) {
            null
        }
    }
}
