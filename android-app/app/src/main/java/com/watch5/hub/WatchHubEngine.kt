package com.watch5.hub

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

enum class WatchDeviceModel(val id: String, val label: String, val res: String) {
    RW5A("rw5a", "Redmi Watch 5 Active", "320×385"),
    RW3A("rw3a", "Redmi Watch 3 Active", "240×280"),
    RW5L("rw5l", "Redmi Watch 5 Lite", "410×502"),
    RW6A("rw6a", "Redmi Watch 6 Active", "390×450"),
    OTHER("other", "Redmi / Xiaomi Watch khác", "Đa dòng");

    companion object {
        fun fromId(id: String?): WatchDeviceModel = values().firstOrNull { it.id == id } ?: RW5A
    }
}

enum class WatchMode(val label: String, val tag: String) {
    RPG("RPG 3 Nut", "RPG 3 NUT"),
    FLASHCARD("Flashcard", "FLASHCARD"),
    GPS_SPEED("GPS Toc Do", "GPS SPEED"),
    PC_HUD("PC HUD & Slide", "PC HUD"),
    MACRO("Macro Deck PC", "MACRO PC"),
    AI_FEED("AI & Tin Nhanh", "AI NTFY"),
    SCORE("Ty So & Gym", "TY SO"),
    POMODORO("Pomodoro", "POMODORO"),
    SPEED_MATH("Tinh Nhanh", "SPEED MATH"),
    COUNTER("Bo Dem", "COUNTER"),
    WEBHOOK("Webhook HA", "WEBHOOK"),
    NAVIGATION("Chi Duong", "MAPS NAV"),
    MUSIC_PASS("Nhac Dien Thoai", "NHAC DT"),
    TELEPROMPTER("Nhac Y Thuyet Trinh", "PROMPTER"),
    WATCHFACE_GAME("Game Hinh Nen", "WF GAME"),
    CALENDAR_NOTES("Lich & Ghi chu", "LICH & NOTE")
}

data class DodgeObstacle(var lane: Int, var row: Int)

data class DeviceCalendarAccount(
    val id: Long,
    val name: String,
    val accountName: String,
    val color: Int
)

data class SyncedCalendarEvent(
    val id: String,
    val calendarId: Long,
    val calendarName: String,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val allDay: Boolean,
    val location: String = "",
    val description: String = "",
    var lastAlertedKey: String = ""
)

data class HubNoteItem(
    val id: String,
    var title: String,
    var content: String,
    var category: String = "Chung",
    var pinned: Boolean = false,
    var done: Boolean = false,
    var createdAtMs: Long = System.currentTimeMillis(),
    var updatedAtMs: Long = System.currentTimeMillis(),
    var dueAtMs: Long = 0L,
    var source: String = "hub" // hub | share | folder | clipboard
)

data class AgendaDisplayItem(
    val isEvent: Boolean,
    val id: String,
    val headerDateTime: String,
    val compactDateTime: String,
    val title: String,
    val body: String,
    val badge: String,
    val done: Boolean = false,
    val pinned: Boolean = false
)

data class NavStep(
    val instruction: String,
    val road: String,
    val lat: Double,
    val lon: Double,
    val distanceM: Int,
    var preAlerted: Boolean = false,
    var turnAlerted: Boolean = false
)

data class CounterItem(val name: String, var count: Int, val target: Int)
data class WebhookItem(val name: String, val url: String, val method: String = "POST")
data class ReminderItem(
    val id: String,
    val time: String,
    val title: String,
    val message: String,
    val repeatDaily: Boolean = true,
    var enabled: Boolean = true,
    var lastFiredDate: String = ""
)

data class TimetableEntry(
    val id: String,
    val dayOfWeek: Int, // 2=T2, 3=T3, 4=T4, 5=T5, 6=T6, 7=T7, 8=CN
    val hour: Int,
    val minute: Int,
    val subject: String,
    val room: String,
    val leadMinutes: Int = 10,
    var enabled: Boolean = true,
    var lastFiredDate: String = ""
)

data class WatchDisplay(
    val title: String,
    val artist: String,
    val modeTag: String,
    val isMenu: Boolean = false,
    val isApproval: Boolean = false,
    val progressCurrentMs: Long = 1000L,
    val progressTotalMs: Long = 60_000L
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
    var pcUrl: String = "http://192.168.1.100:3456"
    var watchModel: WatchDeviceModel = WatchDeviceModel.RW5A
    var geminiApiKey: String = ""
    var geminiModel: String = "gemini-3.8-flash"
    const val DEFAULT_GEMINI_MODEL = "gemini-3.8-flash"
    private val RETIRED_GEMINI_MODELS = setOf("gemini-helium", "gemini-2.0-flash", "gemini-2.0-flash-exp", "gemini-nano-banana-3")
    var ntfyTopic: String = ""
    var ntfyPushAll: Boolean = true
    var quickAi1Label: String = "Tóm tắt & Tin nhanh"
    var quickAi1Prompt: String = "Cho tôi 1 kiến thức công nghệ hoặc khoa học thú vị hôm nay cực ngắn gọn bằng tiếng Việt"
    var quickAi2Label: String = "Mẹo & Động lực"
    var quickAi2Prompt: String = "Cho tôi 1 câu nói tạo động lực và 1 mẹo tập trung làm việc ngắn gọn hôm nay"
    var lastAiAnswer: String = ""
    var asciiSafe: Boolean = true
    var comboMenuEnabled: Boolean = true
    var menuTriggerMode: String = "both" // both | triple_center | double_center | prev_next
    var fcPrevFlips: Boolean = false

    // Battery Alert state (notify watch via ntfy when phone battery is full or low)
    var batteryAlertEnabled: Boolean = true
    var batteryHighPct: Int = 90
    var batteryLowPct: Int = 15
    var phoneBatteryPct: Int = -1
    var phoneCharging: Boolean = false
    private var batteryHighNotified: Boolean = false
    private var batteryLowNotified: Boolean = false

    // Smart Class Timetable (reminders 10m before class via ntfy + .ics import)
    val timetable = mutableListOf<TimetableEntry>()

    // Teleprompter (Mode #14: 3-button presentation cues + optional PC slide sync)
    val teleprompterCues = mutableListOf(
        "Mở đầu: Chào mọi người, hôm nay mình giới thiệu Redmi Watch Hub cho dòng Redmi Watch Active.",
        "Điểm nhấn 1: Điều khiển 2 chiều bằng 3 nút nhạc gốc, an toàn 100% cho app ngân hàng.",
        "Điểm nhấn 2: Tích hợp Gemini AI, chỉ đường Maps tiếng Việt có dấu qua ntfy và tạo mặt đồng hồ VietQR offline.",
        "Kết luận: Dự án mã nguồn mở miễn phí, tự cập nhật OTA trong app. Cảm ơn mọi người đã lắng nghe!"
    )
    var teleprompterIdx: Int = 0
    var teleprompterSyncPcSlide: Boolean = true

    // Mode #15: Interactive Watchface Game (Controlled by Media Controller << / || / >> + Watchface Tap + .bin Sync)
    var wfGameSubMode: String = "pet" // "pet" (CyberDragon Watchface) | "dodge" (3-Lane Meteor Dodge)
    var wfPetName: String = "CyberDragon"
    var wfPetLevel: Int = 1
    var wfPetXp: Int = 0
    var wfPetHunger: Int = 80
    var wfPetHappy: Int = 80
    var wfPetEnergy: Int = 85
    var wfPetCoins: Int = 20
    var wfPetLastMsg: String = "Bấm ⏮ Ăn • ⏯ Chơi • ⏭ Ngủ hoặc chạm hình nền!"
    var wfPetActionAnim: String = "idle" // idle | eat | play | sleep | pet | evolve
    var wfPetActionAtMs: Long = 0L
    private var wfPetDecayCounter: Int = 0

    // 3-Lane Meteor Dodge Watchface Arcade
    var wfDodgeRunning: Boolean = false
    var wfDodgeGameOver: Boolean = false
    var wfDodgeLane: Int = 1 // 0=Left, 1=Center, 2=Right
    var wfDodgeScore: Int = 0
    var wfDodgeBest: Int = 0
    var wfDodgeBlasts: Int = 3
    var wfDodgeBlastAtMs: Long = 0L
    val wfDodgeObstacles = mutableListOf<DodgeObstacle>()
    var wfDodgeLastMsg: String = "Bấm ⏯ để bắt đầu né thiên thạch trên hình nền!"

    // Mode #16: Synced Phone Calendar & Customizable Notes (full date & time everywhere)
    var calSyncEnabled: Boolean = true
    var calDaysAhead: Int = 7
    var calRemindLeadMin: Int = 15
    val calSelectedIds = mutableSetOf<Long>() // empty = all calendars
    var calNotesFilter: String = "all" // all | calendar | notes | pinned
    var calShowEndTime: Boolean = true
    var calShowYear: Boolean = false
    var calAutoPushSharedNote: Boolean = true
    var calNotesFolderUri: String = ""
    var calLastSyncMs: Long = 0L
    val syncedCalendarEvents = mutableListOf<SyncedCalendarEvent>()
    val hubNotes = mutableListOf<HubNoteItem>()
    var calNotesIdx: Int = 0
    private val alertedCalendarKeys = mutableSetOf<String>()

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
    private val centerTapTimes = ArrayDeque<Long>()
    var musicLastAction: String = "Điều khiển Spotify / YT Music / Zing MP3"
    var musicTitle: String = ""
    var musicArtist: String = ""
    var musicPlaying: Boolean = false
    var onMusicPassthroughRequest: ((String) -> Unit)? = null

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

    // Speed Math 3-button mini-game
    var mathExpr = "12 + 15 = ?"
    var mathChoices = listOf(25, 27, 29)
    var mathCorrectIdx = 1
    var mathStreak = 0
    var mathBestStreak = 0
    var mathLastResult = "Chon dap an << | || | >>"

    // Multi-slot Persistent Counters
    val counters = mutableListOf(
        CounterItem("Uống nước", 0, 8),
        CounterItem("Lượt học", 0, 5),
        CounterItem("Chống đẩy", 0, 30),
        CounterItem("Tùy chỉnh", 0, 10)
    )
    var counterIdx = 0

    // Custom Webhooks / Home Assistant
    val webhooks = mutableListOf<WebhookItem>()
    var webhookIdx = 0
    var webhookLastStatus = ""

    // Scheduled Reminders (fires via ntfy -> Mi Fitness -> Watch)
    val reminders = mutableListOf<ReminderItem>()
    private var tickCounter = 0

    // Turn-by-Turn Maps Navigation (OSRM + Nominatim + GPS -> ntfy Vietnamese alerts!)
    var navActive = false
    var navDestination = ""
    var navStatus = "Nhập điểm đến để bắt đầu chỉ đường qua thông báo"
    var navTotalKm = 0.0
    var navEtaMin = 0
    val navSteps = mutableListOf<NavStep>()
    var navStepIdx = 0
    var navDistToNextM = 0
    var lastLat = 0.0
    var lastLon = 0.0
    var hasLocationFix = false
    private var navLastUpdateMs = 0L
    private var navJob: Job? = null

    // Live Google Maps Turn-by-Turn Sync (via NotificationListenerService — zero Accessibility, banking-safe!)
    var gmapsLiveSyncEnabled: Boolean = true
    var gmapsLiveActive: Boolean = false
    var gmapsLivePrimary: String = ""
    var gmapsLiveDetail: String = ""
    var gmapsLiveEta: String = ""
    var gmapsLiveUpdatedAtMs: Long = 0L
    private var gmapsLastAlertText: String = ""
    private var gmapsLastAlertAtMs: Long = 0L

    // Event Logs
    val logs = mutableListOf<String>()

    // Listeners (UI + MediaSession service) — thread-safe for concurrent IO/Main access
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    var onWatchNotificationRequest: ((String, String) -> Unit)? = null

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences("watch5_hub_prefs", Context.MODE_PRIVATE)
        pcUrl = prefs?.getString("pc_url", "http://192.168.1.100:3456") ?: "http://192.168.1.100:3456"
        watchModel = WatchDeviceModel.fromId(prefs?.getString("watch_model", "rw5a"))
        geminiApiKey = prefs?.getString("gemini_key", "") ?: ""
        val savedModel = prefs?.getString("gemini_model", DEFAULT_GEMINI_MODEL)?.trim().orEmpty()
        geminiModel = if (savedModel.isBlank() || savedModel.lowercase(Locale.US) in RETIRED_GEMINI_MODELS) {
            DEFAULT_GEMINI_MODEL
        } else {
            savedModel
        }
        ntfyTopic = prefs?.getString("ntfy_topic", "") ?: ""
        ntfyPushAll = prefs?.getBoolean("ntfy_push_all", true) ?: true
        quickAi1Label = prefs?.getString("quick_ai_1_label", quickAi1Label)?.ifBlank { quickAi1Label } ?: quickAi1Label
        quickAi1Prompt = prefs?.getString("quick_ai_1_prompt", quickAi1Prompt)?.ifBlank { quickAi1Prompt } ?: quickAi1Prompt
        quickAi2Label = prefs?.getString("quick_ai_2_label", quickAi2Label)?.ifBlank { quickAi2Label } ?: quickAi2Label
        quickAi2Prompt = prefs?.getString("quick_ai_2_prompt", quickAi2Prompt)?.ifBlank { quickAi2Prompt } ?: quickAi2Prompt
        mathBestStreak = prefs?.getInt("math_best_streak", 0) ?: 0
        asciiSafe = prefs?.getBoolean("ascii_safe", true) ?: true
        comboMenuEnabled = prefs?.getBoolean("combo_menu", true) ?: true
        menuTriggerMode = prefs?.getString("menu_trigger_mode", "both")?.ifBlank { "both" } ?: "both"
        fcPrevFlips = prefs?.getBoolean("fc_prev_flips", false) ?: false
        gmapsLiveSyncEnabled = prefs?.getBoolean("gmaps_live_sync", true) ?: true
        loadRpg()
        loadDeck(fcDeckKey)
        loadCounters()
        loadWebhooks()
        loadReminders()
        loadBatteryAlertPrefs()
        loadTimetable()
        loadTeleprompter()
        loadWatchfaceGame()
        loadCalendarNotes()
        nextMathQuestion()
    }

    internal fun resetForTest() {
        prefs = null
        listeners.clear()
        onWatchNotificationRequest = null
        onMusicPassthroughRequest = null
        synchronized(logs) { logs.clear() }
        mode = WatchMode.RPG
        wristMenuOpen = false
        wristMenuIdx = 0
        activeApproval = null
        lastBtn = null
        lastBtnAt = 0L
        centerTapTimes.clear()
        asciiSafe = true
        comboMenuEnabled = true
        menuTriggerMode = "both"
        fcPrevFlips = false
        geminiApiKey = ""
        geminiModel = DEFAULT_GEMINI_MODEL
        ntfyTopic = ""
        ntfyPushAll = false
        pcConnected = false
        resetRpg()
        loadDeck("ielts")
        resetScore()
        scoreIsGym = false
        pomoFocusMin = 25; pomoBreakMin = 5; pomoIsFocus = true; pomoRunning = false
        pomoRemainingSec = 25 * 60; pomoSession = 1
        mathStreak = 0; mathBestStreak = 0
        nextMathQuestion()
        counters.clear()
        counters.addAll(listOf(CounterItem("Uống nước", 0, 8), CounterItem("Lượt học", 0, 5)))
        counterIdx = 0
        webhooks.clear()
        webhookIdx = 0
        reminders.clear()
        timetable.clear()
        teleprompterCues.clear()
        teleprompterCues.addAll(listOf("Ý 1", "Ý 2", "Ý 3"))
        teleprompterIdx = 0
        teleprompterSyncPcSlide = false
        batteryAlertEnabled = true; batteryHighPct = 90; batteryLowPct = 15
        batteryHighNotified = false; batteryLowNotified = false
        phoneBatteryPct = -1; phoneCharging = false
        navActive = false; navSteps.clear(); navStepIdx = 0; navLastUpdateMs = 0L
        gmapsLiveSyncEnabled = true; gmapsLiveActive = false
        gmapsLivePrimary = ""; gmapsLiveDetail = ""; gmapsLiveEta = ""
        gmapsLiveUpdatedAtMs = 0L; gmapsLastAlertText = ""; gmapsLastAlertAtMs = 0L
        gpsActive = false; gpsHasFix = false; gpsSpeedKmh = 0; gpsMaxKmh = 0; gpsTripKm = 0.0
        resetWatchfaceGame(keepBest = false)
        calSyncEnabled = true; calDaysAhead = 7; calRemindLeadMin = 15
        calSelectedIds.clear(); calNotesFilter = "all"
        calShowEndTime = true; calShowYear = false; calAutoPushSharedNote = true
        calNotesFolderUri = ""; calLastSyncMs = 0L
        syncedCalendarEvents.clear(); hubNotes.clear(); calNotesIdx = 0
        alertedCalendarKeys.clear()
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

    fun saveWatchModel(m: WatchDeviceModel) {
        watchModel = m
        prefs?.edit()?.putString("watch_model", m.id)?.apply()
        addLog("Da chon dong dong ho: ${m.label} (${m.res})")
        notifyChanged()
    }

    fun saveGeminiKey(key: String) {
        geminiApiKey = key.trim()
        prefs?.edit()?.putString("gemini_key", geminiApiKey)?.apply()
        addLog("Da luu Gemini API Key (chay 4G doc lap)")
        notifyChanged()
    }

    fun saveGeminiModel(model: String) {
        geminiModel = model.trim().ifBlank { DEFAULT_GEMINI_MODEL }
        prefs?.edit()?.putString("gemini_model", geminiModel)?.apply()
        addLog("Da doi Gemini model -> $geminiModel")
        notifyChanged()
    }

    fun saveNtfySettings(topic: String, pushAll: Boolean) {
        ntfyTopic = topic.trim()
        ntfyPushAll = pushAll
        prefs?.edit()
            ?.putString("ntfy_topic", ntfyTopic)
            ?.putBoolean("ntfy_push_all", ntfyPushAll)
            ?.apply()
        addLog("Da luu ntfy topic=${ntfyTopic.ifBlank { "(trong)" }} pushAll=$ntfyPushAll")
        notifyChanged()
    }

    fun saveQuickAiButtons(l1: String, p1: String, l2: String, p2: String) {
        quickAi1Label = l1.trim().ifBlank { "AI Nhanh 1" }
        quickAi1Prompt = p1.trim().ifBlank { quickAi1Prompt }
        quickAi2Label = l2.trim().ifBlank { "AI Nhanh 2" }
        quickAi2Prompt = p2.trim().ifBlank { quickAi2Prompt }
        prefs?.edit()
            ?.putString("quick_ai_1_label", quickAi1Label)
            ?.putString("quick_ai_1_prompt", quickAi1Prompt)
            ?.putString("quick_ai_2_label", quickAi2Label)
            ?.putString("quick_ai_2_prompt", quickAi2Prompt)
            ?.apply()
        addLog("Da cap nhat 2 nut hoi nhanh AI")
        notifyChanged()
    }

    fun askQuickAi(slot: Int) {
        val label = if (slot == 1) quickAi1Label else quickAi2Label
        val prompt = if (slot == 1) quickAi1Prompt else quickAi2Prompt
        addLog("Bam nut AI #$slot: $label")
        askGemini4G(prompt, customTitle = label)
    }

    fun pushWatchAlert(title: String, message: String, priority: String = "default", tags: String = "bell") {
        val topic = ntfyTopic.trim()
        if (ntfyPushAll && topic.isNotBlank()) {
            scope.launch {
                val ok = sendNtfyDirect(topic, title, message, priority, tags)
                if (!ok) {
                    onWatchNotificationRequest?.invoke(title, message)
                }
            }
        } else {
            onWatchNotificationRequest?.invoke(title, message)
        }
    }

    private fun sendNtfyDirect(topic: String, title: String, message: String, priority: String, tags: String): Boolean {
        return try {
            // JSON publish to https://ntfy.sh preserves 100% full Vietnamese diacritics in BOTH title & message
            val prioNum = when (priority.lowercase(Locale.US)) {
                "min" -> 1
                "low" -> 2
                "high" -> 4
                "urgent", "max" -> 5
                else -> 3
            }
            val body = JSONObject()
                .put("topic", topic)
                .put("title", title.take(90).ifBlank { "Redmi Watch Hub" })
                .put("message", message.take(500).ifBlank { title })
                .put("priority", prioNum)
                .put("tags", JSONArray(tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }))

            val conn = (URL("https://ntfy.sh").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 6000
                readTimeout = 8000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
            val code = conn.responseCode
            conn.disconnect()
            val ok = code in 200..299
            addLog("ntfy [$topic] HTTP $code: ${title.take(30)}")
            ok
        } catch (e: Exception) {
            addLog("Loi gui ntfy: ${e.message}")
            false
        }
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

    fun askGemini4G(prompt: String, customTitle: String = "") {
        if (prompt.isBlank()) return
        val key = geminiApiKey
        if (key.isBlank()) {
            feedSource = "Chua co Key"
            feedPages = mutableListOf(FeedPage("Chua nhap Gemini Key", "Vao Cai dat nhap API Key"))
            feedPageIdx = 0
            pushWatchAlert("Chưa nhập Gemini Key", "Mở Redmi Watch Hub -> Cài đặt để nhập Gemini API Key.", "default", "warning")
            notifyChanged()
            return
        }
        val titleTag = customTitle.ifBlank { prompt.take(40) }
        feedSource = "AI ($geminiModel)"
        feedPages = mutableListOf(FeedPage("Dang hoi $geminiModel...", titleTag))
        feedPageIdx = 0
        notifyChanged()
        scope.launch {
            try {
                val primary = geminiModel.ifBlank { DEFAULT_GEMINI_MODEL }
                val candidates = linkedSetOf(primary, "gemini-3.8-flash", "gemini-3.6-flash", "gemini-3.5-flash-lite")
                val payload = JSONObject().put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(
                                JSONObject().put(
                                    "text",
                                    "Trả lời rõ ràng, súc tích bằng tiếng Việt có dấu (khoảng 50-85 từ, không dùng ký tự markdown) để đọc trực tiếp trên màn hình thông báo đồng hồ thông minh. Câu hỏi: $prompt"
                                )
                            )
                        )
                    )
                )

                var usedModel = primary
                var answer: String? = null
                var lastErr = "Hết thời gian chờ hoặc mất mạng"

                for (m in candidates) {
                    val url = "https://generativelanguage.googleapis.com/v1beta/models/${URLEncoder.encode(m, "UTF-8")}:generateContent?key=${URLEncoder.encode(key, "UTF-8")}"
                    val res = httpPostJson(url, payload, readTimeoutMs = 25_000)
                    val txt = res?.optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                        ?.optJSONObject(0)
                        ?.optString("text")
                    if (!txt.isNullOrBlank()) {
                        usedModel = m
                        answer = txt.replace(Regex("[*#`_]"), "").trim()
                        break
                    }
                    val apiErr = res?.optJSONObject("error")?.optString("message")
                    if (!apiErr.isNullOrBlank()) {
                        lastErr = "[$m] $apiErr"
                        addLog("Gemini $lastErr")
                        // Retry next fallback if model not found OR overloaded/high demand (404/429/503)
                        val code = res.optJSONObject("error")?.optInt("code", 0) ?: 0
                        if (code !in listOf(404, 429, 503) &&
                            !apiErr.contains("not found", true) &&
                            !apiErr.contains("supported", true) &&
                            !apiErr.contains("high demand", true) &&
                            !apiErr.contains("overloaded", true)
                        ) {
                            break
                        }
                    } else {
                        lastErr = "[$m] Không nhận được phản hồi (timeout/mạng)"
                        break
                    }
                }

                val finalText = answer ?: "Lỗi AI: $lastErr"
                lastAiAnswer = finalText
                feedSource = "AI ($usedModel)"
                feedPages = paginateText(finalText, "AI").toMutableList()
                feedPageIdx = 0
                addLog("AI ($usedModel) -> ${if (answer != null) "OK" else "FAIL"} -> ntfy")
                pushWatchAlert("AI: $titleTag", finalText, priority = "high", tags = if (answer != null) "sparkles" else "warning")
            } catch (e: Exception) {
                val err = e.message ?: "Kiểm tra mạng 4G"
                feedPages = mutableListOf(FeedPage("Loi Gemini 4G", err.take(46)))
                feedPageIdx = 0
                pushWatchAlert("Lỗi Gemini AI", err, priority = "default", tags = "warning")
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
    fun saveMenuTriggerMode(newMode: String) {
        menuTriggerMode = when (newMode) {
            "triple_center", "double_center", "prev_next", "both" -> newMode
            else -> "both"
        }
        comboMenuEnabled = menuTriggerMode == "both" || menuTriggerMode == "prev_next"
        prefs?.edit()
            ?.putString("menu_trigger_mode", menuTriggerMode)
            ?.putBoolean("combo_menu", comboMenuEnabled)
            ?.apply()
        addLog("Da doi cach mo Menu -> $menuTriggerMode")
        notifyChanged()
    }

    fun menuTriggerLabel(modeKey: String = menuTriggerMode): String = when (modeKey) {
        "double_center" -> "Bấm đúp 2 lần ⏯ (nhanh trong 1.2s)"
        "triple_center" -> "Bấm 3 lần ⏯ (thoải mái trong 4s)"
        "prev_next" -> "Tổ hợp ⏮ → ⏭ (trong 1.8s)"
        else -> "Cả 2: Bấm 3 lần ⏯ (4s) hoặc ⏮ → ⏭ (Khuyên dùng)"
    }

    fun handleButton(btn: String, source: String = "watch") {
        val now = System.currentTimeMillis()
        // 1) Center-tap Menu trigger (much wider 4.0s window for Bluetooth AVRCP reliability!)
        if (btn == "center" && activeApproval == null && !wristMenuOpen) {
            val useDouble = menuTriggerMode == "double_center" &&
                mode != WatchMode.MUSIC_PASS && mode != WatchMode.WATCHFACE_GAME
            val useCenterTrigger = menuTriggerMode == "both" ||
                menuTriggerMode == "triple_center" ||
                menuTriggerMode == "double_center"
            if (useCenterTrigger) {
                val windowMs = if (useDouble) 1200L else 4000L
                val needed = when {
                    useDouble -> 2
                    mode == WatchMode.MUSIC_PASS -> 4
                    else -> 3
                }
                centerTapTimes.addLast(now)
                while (centerTapTimes.isNotEmpty() && now - centerTapTimes.first() > windowMs) {
                    centerTapTimes.removeFirst()
                }
                if (centerTapTimes.size >= needed) {
                    centerTapTimes.clear()
                    lastBtn = null
                    openWristMenu()
                    return
                }
            }
        } else {
            centerTapTimes.clear()
        }

        // 2) Optional Wrist Mini-OS Combo: << then >> within 1.8s (widened for Bluetooth latency!)
        val allowPrevNext = comboMenuEnabled &&
            (menuTriggerMode == "both" || menuTriggerMode == "prev_next") &&
            mode != WatchMode.MUSIC_PASS &&
            mode != WatchMode.WATCHFACE_GAME &&
            mode != WatchMode.SPEED_MATH
        if (activeApproval == null && !wristMenuOpen && allowPrevNext &&
            btn == "next" && lastBtn == "prev" && (now - lastBtnAt) < 1800L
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
            WatchMode.SPEED_MATH -> handleSpeedMath(btn)
            WatchMode.COUNTER -> handleCounter(btn)
            WatchMode.WEBHOOK -> handleWebhook(btn)
            WatchMode.NAVIGATION -> handleNavigation(btn)
            WatchMode.MUSIC_PASS -> handleMusicPassthrough(btn)
            WatchMode.TELEPROMPTER -> handleTeleprompter(btn)
            WatchMode.WATCHFACE_GAME -> handleWatchfaceGame(btn)
            WatchMode.CALENDAR_NOTES -> handleCalendarNotes(btn)
        }
    }

    private fun handleMusicPassthrough(btn: String) {
        musicLastAction = when (btn) {
            "prev" -> "Bài trước (⏮)"
            "next" -> "Bài tiếp theo (⏭)"
            else -> "Phát / Tạm dừng (⏯)"
        }
        onMusicPassthroughRequest?.invoke(btn)
        addLog("Nhac dien thoai -> $musicLastAction")
        notifyChanged()
    }

    fun onMusicMetadataUpdate(title: String, artist: String, playing: Boolean) {
        val changed = title != musicTitle || artist != musicArtist
        musicTitle = title
        musicArtist = artist
        musicPlaying = playing
        if (changed && title.isNotBlank()) {
            pushWatchAlert("🎵 Đang phát: $title", artist, "default", "musical_note")
            addLog("Nhac doi bai: $title — $artist")
        }
        notifyChanged()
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
                pushWatchAlert(
                    "GPS Trip: ${String.format(Locale.US, "%.2f", gpsTripKm)} km",
                    "Tốc độ hiện tại: $gpsSpeedKmh km/h • Tối đa: $gpsMaxKmh km/h",
                    "default",
                    "racing_car"
                )
            }
        }
    }

    fun openWristMenu() {
        wristMenuIdx = WatchMode.values().indexOf(mode).coerceAtLeast(0)
        wristMenuOpen = true
        val cur = WatchMode.values()[wristMenuIdx]
        addLog("Mo Mini-OS Menu tren dong ho")
        pushWatchAlert("🧭 Mini-OS Menu", "Đang trỏ: ${cur.label}\n⏮ Trước | ⏯ Mở chế độ này | ⏭ Sau", "default", "compass")
        notifyChanged()
    }

    fun selectMode(newMode: WatchMode, announce: Boolean = true) {
        val changed = mode != newMode
        mode = newMode
        wristMenuOpen = false
        pcLastAction = ""
        if (announce && changed) {
            announceModeViaNtfy(newMode)
        }
        notifyChanged()
    }

    private fun announceModeViaNtfy(m: WatchMode) {
        val (title, msg) = when (m) {
            WatchMode.PC_HUD -> {
                val stats = if (pcConnected) {
                    "CPU $pcCpu% • RAM $pcRamText • $pcBatteryText"
                } else {
                    "PC đang Offline (chạy độc lập 4G)"
                }
                val ctrl = when (pcRemoteProfile) {
                    "scroll" -> "⏮ Cuộn lên | ⏯ Space | ⏭ Cuộn xuống"
                    "media" -> "⏮ Giảm loa | ⏯ Play/Pause | ⏭ Tăng loa"
                    else -> "⏮ Lùi Slide | ⏯ Màn đen | ⏭ Tiếp Slide"
                }
                "💻 Chế độ: PC HUD & Slide" to "$stats\n$ctrl"
            }
            WatchMode.MACRO -> {
                val cur = macros.getOrNull(macroIdx)
                "🎛️ Chế độ: Macro PC" to "Đang chọn [${macroIdx + 1}/${macros.size}]: ${cur?.title ?: ""}\n⏮ Trước | ⏯ Chạy ngay | ⏭ Tiếp"
            }
            WatchMode.AI_FEED ->
                "✨ Chế độ: AI & Tin nhanh" to "⏮ AI #1: $quickAi1Label\n⏯ AI #2: $quickAi2Label\n⏭ Tải Crypto / Thời tiết / Tin HN"
            WatchMode.NAVIGATION ->
                "🧭 Chế độ: Chỉ đường Maps" to "$navStatus\n⏮ Bước trước | ⏯ Báo lại rẽ | ⏭ Bước tiếp"
            WatchMode.RPG ->
                "⚔️ Chế độ: RPG Tầng $rpgFloor" to "Quái: $rpgEnemyName ($rpgEnemyHp HP) • Máu bạn: $rpgHp HP\n⏮ Đánh | ⏯ Thủ | ⏭ Hồi ($rpgPotions)"
            WatchMode.FLASHCARD -> {
                val cur = fcQueue.firstOrNull()?.first ?: "Đã xong"
                "🃏 Chế độ: Flashcard ($fcMastered/$fcTotal)" to "Thẻ hiện tại: $cur\n⏮ Chưa thuộc | ⏯ Lật nghĩa | ⏭ Đã thuộc"
            }
            WatchMode.GPS_SPEED ->
                "🏍️ Chế độ: Tốc độ GPS" to "Tốc độ: $gpsSpeedKmh km/h • Quãng đường: ${String.format(Locale.US, "%.2f", gpsTripKm)} km\n⏮ Reset | ⏯ Bật/Tắt | ⏭ Báo Trip"
            WatchMode.SCORE ->
                "🏆 Chế độ: Tỷ số & Gym" to (if (scoreIsGym) "Hiệp $gymSet/$gymTarget • Nghỉ ${formatMMSS(gymRestRemaining)}" else "$teamA $scoreA - $scoreB $teamB")
            WatchMode.POMODORO ->
                "⏱️ Chế độ: Pomodoro" to "${if (pomoIsFocus) "Tập trung" else "Nghỉ ngơi"} ${formatMMSS(pomoRemainingSec)} (#$pomoSession)\n⏮ Reset | ⏯ Chạy/Dừng | ⏭ Đổi phiên"
            WatchMode.SPEED_MATH ->
                "🧮 Chế độ: Tính nhẩm nhanh" to "$mathExpr (Chuỗi: $mathStreak)\n⏮ ${mathChoices[0]} | ⏯ ${mathChoices[1]} | ⏭ ${mathChoices[2]}"
            WatchMode.COUNTER -> {
                val c = counters.getOrNull(counterIdx)
                "🔢 Chế độ: Bộ đếm đa năng" to "${c?.name ?: "Đếm"}: ${c?.count ?: 0}/${c?.target ?: 10}\n⏮ -1 | ⏯ +1 | ⏭ Đổi mục"
            }
            WatchMode.WEBHOOK -> {
                val w = webhooks.getOrNull(webhookIdx)
                "⚡ Chế độ: Webhook & Nhà thông minh" to "Đang chọn: ${w?.name ?: "Chưa có"}\n⏮ Trước | ⏯ Kích hoạt | ⏭ Tiếp"
            }
            WatchMode.MUSIC_PASS ->
                "🎵 Chế độ: Nhạc điện thoại (Gốc)" to "Điều khiển trực tiếp Spotify / YouTube Music / Zing MP3.\n⏮ Bài trước | ⏯ Phát/Dừng | ⏭ Bài tiếp\n(Bấm 5 lần ⏯ để quay về Menu)"
            WatchMode.TELEPROMPTER -> {
                val cue = teleprompterCues.getOrNull(teleprompterIdx) ?: "Chưa có kịch bản"
                "🎤 Chế độ: Nhắc ý Thuyết trình (${teleprompterIdx + 1}/${teleprompterCues.size.coerceAtLeast(1)})" to "$cue\n⏮ Ý trước | ⏯ Đọc đầy đủ qua ntfy | ⏭ Ý tiếp${if (teleprompterSyncPcSlide) " (+Slide PC)" else ""}"
            }
            WatchMode.WATCHFACE_GAME -> {
                if (wfGameSubMode == "dodge") {
                    "🚀 Game Hình Nền: Né Thiên Thạch" to "Điểm: $wfDodgeScore (Kỷ lục: $wfDodgeBest)\n⏮ Sang Trái | ⏯ Bắn Laser ($wfDodgeBlasts) | ⏭ Sang Phải"
                } else {
                    "🐉 Game Hình Nền: ${getPetStageName()} (LV$wfPetLevel)" to "Đói $wfPetHunger% • Vui $wfPetHappy% • Năng lượng $wfPetEnergy%\n⏮ Cho ăn | ⏯ Chơi/Luyện | ⏭ Ngủ hồi sức"
                }
            }
            WatchMode.CALENDAR_NOTES -> {
                val items = getCombinedAgendaItems()
                val cur = items.getOrNull(calNotesIdx.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
                if (cur != null) {
                    "📅 Lịch & Ghi chú (${items.size} mục)" to "${cur.headerDateTime}\n${cur.title}\n⏮ Trước | ⏯ Đọc đầy đủ qua ntfy | ⏭ Sau"
                } else {
                    "📅 Lịch & Ghi chú" to "Chưa có sự kiện hoặc ghi chú nào. Mở app bấm Đồng bộ Lịch máy hoặc + Thêm ghi chú."
                }
            }
        }
        pushWatchAlert(title, msg, "default", "watch")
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
                val p = feedPages.getOrNull(feedPageIdx) ?: FeedPage("AI Nhanh -> ntfy", "<<AI#1 ||AI#2 >>Tin")
                WatchDisplay(
                    toWatchText(p.title).take(54),
                    toWatchText("<<AI1 ||AI2 >>Tin").take(54),
                    "AI NTFY"
                )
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

            WatchMode.SPEED_MATH -> {
                WatchDisplay(
                    toWatchText("$mathExpr [x$mathStreak]"),
                    "<<${mathChoices[0]}  ||${mathChoices[1]}  >>${mathChoices[2]}",
                    "SPEED MATH"
                )
            }

            WatchMode.COUNTER -> {
                val c = counters.getOrNull(counterIdx) ?: CounterItem("Dem", 0, 10)
                WatchDisplay(
                    toWatchText("${c.name}: ${c.count}/${c.target}").take(54),
                    "<<-1  ||+1  >>Doi muc",
                    "COUNTER"
                )
            }

            WatchMode.WEBHOOK -> {
                val w = webhooks.getOrNull(webhookIdx)
                if (w == null) {
                    WatchDisplay("Chua co Webhook", "Them URL trong app", "WEBHOOK")
                } else {
                    WatchDisplay(
                        toWatchText("[${webhookIdx + 1}/${webhooks.size}] ${w.name}").take(54),
                        toWatchText(webhookLastStatus.ifBlank { "<<Truoc ||KICH HOAT >>Sau" }).take(54),
                        "WEBHOOK"
                    )
                }
            }

            WatchMode.NAVIGATION -> {
                if (gmapsLiveActive && gmapsLivePrimary.isNotBlank()) {
                    WatchDisplay(
                        toWatchText(gmapsLivePrimary).take(54),
                        toWatchText(gmapsLiveEta.ifBlank { "Google Maps Live | ||BaoNtfy" }).take(54),
                        "GMAPS LIVE"
                    )
                } else {
                    val st = navSteps.getOrNull(navStepIdx)
                    if (!navActive || st == null) {
                        WatchDisplay(toWatchText(navStatus).take(54), "Mo Google Maps hoac nhap diem den", "CHI DUONG")
                    } else {
                        val distStr = if (navDistToNextM >= 1000) String.format(Locale.US, "%.1fkm", navDistToNextM / 1000.0) else "${navDistToNextM}m"
                        WatchDisplay(
                            toWatchText("[$distStr] ${st.instruction}").take(54),
                            "<<Truoc ||BaoNtfy >>Tiep",
                            "MAPS NAV"
                        )
                    }
                }
            }

            WatchMode.MUSIC_PASS -> {
                val status = if (musicPlaying) "▶ Đang phát" else "⏸ Tạm dừng"
                val title = if (musicTitle.isNotBlank()) musicTitle else "Chưa có nhạc đang phát"
                val sub = if (musicArtist.isNotBlank()) "$status • $musicArtist" else status
                WatchDisplay(
                    toWatchText(title).take(54),
                    toWatchText("$sub | ⏮ Truoc ||⏯ PlayPause ||⏭ Tiep").take(54),
                    "NHAC DT"
                )
            }

            WatchMode.TELEPROMPTER -> {
                val total = teleprompterCues.size.coerceAtLeast(1)
                val cue = teleprompterCues.getOrNull(teleprompterIdx) ?: "Chua co dan y thuyet trinh"
                WatchDisplay(
                    toWatchText("[${teleprompterIdx + 1}/$total] $cue").take(54),
                    toWatchText(if (teleprompterSyncPcSlide) "<<Truoc ||DocNtfy >>Tiep+Slide" else "<<Truoc ||DocNtfy >>Tiep").take(54),
                    "PROMPTER"
                )
            }

            WatchMode.WATCHFACE_GAME -> getWatchfaceGameDisplay()

            WatchMode.CALENDAR_NOTES -> getCalendarNotesDisplay()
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
            if (fcFlipped) {
                val (front, back) = fcQueue[0]
                pushWatchAlert("🃏 $front", "Nghĩa: $back", "default", "bookmark")
            }
        } else if (btn == "next") {
            fcQueue.removeAt(0); fcMastered += 1; fcFlipped = false
            if (fcQueue.isEmpty()) {
                pushWatchAlert("🎉 Hoàn thành bộ thẻ!", "Bạn đã thuộc $fcMastered/$fcTotal thẻ!", "high", "tada")
            }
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
                pushWatchAlert(
                    "💻 PC Remote: $pcLastAction",
                    "CPU $pcCpu% • RAM $pcRamText • $pcBatteryText (Chế độ: $pcRemoteProfile)",
                    "default",
                    "computer"
                )
            } else {
                pcLastAction = "PC Offline"
                addLog("Khong gui duoc lenh PC (kiem tra LAN/Tailscale)")
                pushWatchAlert("💻 PC đang Offline", "Không gửi được lệnh ($btn). Kiểm tra LAN hoặc Tailscale.", "low", "warning")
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
            val ok = res?.optBoolean("ok") == true
            macroLastStatus = if (ok) {
                res?.optString("detail", "OK") ?: "OK"
            } else {
                "PC Offline"
            }
            addLog("Macro [${m.id}] -> $macroLastStatus")
            pushWatchAlert(
                "Macro PC: ${m.title}",
                if (ok) "Đã thực thi thành công trên Windows ($macroLastStatus)" else "Không kết nối được PC Server ($pcUrl)",
                if (ok) "default" else "low",
                "computer"
            )
            notifyChanged()
        }
    }

    private fun handleMacro(btn: String) {
        when (btn) {
            "prev" -> {
                macroIdx = (macroIdx - 1 + macros.size) % macros.size
                macroLastStatus = ""
                val m = macros[macroIdx]
                pushWatchAlert("🎛️ Macro [${macroIdx + 1}/${macros.size}]", "${m.title} — ${m.desc} (Bấm ⏯ để chạy)", "low", "control_knobs")
                notifyChanged()
            }
            "next" -> {
                macroIdx = (macroIdx + 1) % macros.size
                macroLastStatus = ""
                val m = macros[macroIdx]
                pushWatchAlert("🎛️ Macro [${macroIdx + 1}/${macros.size}]", "${m.title} — ${m.desc} (Bấm ⏯ để chạy)", "low", "control_knobs")
                notifyChanged()
            }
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
            val summary = feedPages.joinToString("\n") { "${it.title} — ${it.artist}" }.take(460)
            pushWatchAlert("Tin nhanh: $feedSource", summary, "default", "newspaper")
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
            "prev" -> askQuickAi(1)
            "center" -> askQuickAi(2)
            "next" -> {
                val order = listOf("crypto", "weather", "hn")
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
                val title = if (pomoIsFocus) "Pomodoro: Bắt đầu Tập Trung!" else "Pomodoro: Đến giờ Nghỉ ngơi!"
                pushWatchAlert(title, "Phiên #$pomoSession — tiếp tục giữ nhịp nhé!", "high", "hourglass")
                addLog(title)
            }
            changed = true
        }
        if (gymResting) {
            gymRestRemaining -= 1
            if (gymRestRemaining <= 0) {
                gymResting = false
                gymRestRemaining = 0
                pushWatchAlert("Hết giờ nghỉ Gym!", "Vào hiệp ${gymSet + 1}/$gymTarget ngay thôi!", "high", "muscle")
                addLog("Het gio nghi Gym!")
            }
            changed = true
        }
        if (tickWatchfaceGameOneSecond()) {
            changed = true
        }
        tickCounter = (tickCounter + 1) % 15
        if (tickCounter == 0) {
            checkLocalReminders()
            checkTimetableDue()
            checkCalendarReminders()
        }
        if (changed) notifyChanged()
    }

    // ------------------------------------------------------------------
    // 8. Speed Math 3-Button Mini-Game
    // ------------------------------------------------------------------
    fun nextMathQuestion() {
        val level = (mathStreak / 4).coerceAtMost(3)
        val op = when (level) {
            0 -> Random.nextInt(0, 2) // +, -
            else -> Random.nextInt(0, 3) // +, -, x
        }
        val a: Int
        val b: Int
        val ans: Int
        val sym: String
        when (op) {
            0 -> { a = Random.nextInt(6, 25 + level * 15); b = Random.nextInt(5, 25 + level * 15); ans = a + b; sym = "+" }
            1 -> { a = Random.nextInt(15, 45 + level * 20); b = Random.nextInt(4, a); ans = a - b; sym = "-" }
            else -> { a = Random.nextInt(3, 12 + level * 3); b = Random.nextInt(3, 11); ans = a * b; sym = "x" }
        }
        val deltas = listOf(-6, -5, -4, -3, -2, -1, 1, 2, 3, 4, 5, 6, 7, 10)
            .map { ans + it }
            .filter { it >= 0 && it != ans }
            .distinct()
            .shuffled()
        val wrong1 = deltas.getOrElse(0) { ans + 2 }
        val wrong2 = deltas.getOrElse(1) { ans + 5 }
        val opts = listOf(ans, wrong1, wrong2).shuffled()
        mathExpr = "$a $sym $b = ?"
        mathChoices = opts
        mathCorrectIdx = opts.indexOf(ans)
    }

    private fun handleSpeedMath(btn: String) {
        val pick = when (btn) {
            "prev" -> 0
            "center" -> 1
            else -> 2
        }
        val resultLine: String
        if (pick == mathCorrectIdx) {
            mathStreak += 1
            if (mathStreak > mathBestStreak) {
                mathBestStreak = mathStreak
                prefs?.edit()?.putInt("math_best_streak", mathBestStreak)?.apply()
            }
            mathLastResult = "Chính xác! Chuỗi $mathStreak (Kỷ lục: $mathBestStreak)"
            resultLine = "✅ Đúng! Chuỗi $mathStreak (Kỷ lục $mathBestStreak)"
        } else {
            val rightAns = mathChoices[mathCorrectIdx]
            mathLastResult = "Sai rồi! Đáp án đúng là $rightAns (Chuỗi đạt $mathStreak)"
            resultLine = "❌ Sai! Đáp án đúng: $rightAns"
            mathStreak = 0
        }
        nextMathQuestion()
        pushWatchAlert("🧮 $mathExpr", "$resultLine\n⏮ ${mathChoices[0]}  •  ⏯ ${mathChoices[1]}  •  ⏭ ${mathChoices[2]}", "high", "abacus")
        notifyChanged()
    }

    // ------------------------------------------------------------------
    // 9. Persistent Multi-Slot Counters
    // ------------------------------------------------------------------
    private fun loadCounters() {
        val raw = prefs?.getString("counters_json", null) ?: return
        try {
            val arr = JSONArray(raw)
            if (arr.length() > 0) {
                counters.clear()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    counters.add(CounterItem(o.optString("name", "Đếm"), o.optInt("count", 0), o.optInt("target", 10)))
                }
            }
        } catch (_: Exception) {}
    }

    private fun saveCounters() {
        val arr = JSONArray()
        counters.forEach {
            arr.put(JSONObject().put("name", it.name).put("count", it.count).put("target", it.target))
        }
        prefs?.edit()?.putString("counters_json", arr.toString())?.apply()
    }

    fun stepCounter(delta: Int) {
        val c = counters.getOrNull(counterIdx) ?: return
        c.count = max(0, c.count + delta)
        saveCounters()
        if (delta > 0 && c.count == c.target) {
            pushWatchAlert("Đạt mục tiêu: ${c.name}!", "Bạn đã hoàn thành ${c.count}/${c.target}!", "high", "tada")
        }
        notifyChanged()
    }

    fun resetActiveCounter() {
        counters.getOrNull(counterIdx)?.count = 0
        saveCounters()
        notifyChanged()
    }

    private fun handleCounter(btn: String) {
        when (btn) {
            "prev" -> stepCounter(-1)
            "center" -> stepCounter(1)
            "next" -> {
                counterIdx = (counterIdx + 1) % max(1, counters.size)
                notifyChanged()
            }
        }
    }

    // ------------------------------------------------------------------
    // 10. Custom Webhooks / Home Assistant Triggers
    // ------------------------------------------------------------------
    private fun loadWebhooks() {
        val raw = prefs?.getString("webhooks_json", null)
        webhooks.clear()
        if (raw != null) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    webhooks.add(WebhookItem(o.optString("name"), o.optString("url"), o.optString("method", "POST")))
                }
                return
            } catch (_: Exception) {}
        }
        webhooks.add(WebhookItem("Test thông báo PC", "$pcUrl/api/notify", "POST"))
    }

    private fun saveWebhooks() {
        val arr = JSONArray()
        webhooks.forEach {
            arr.put(JSONObject().put("name", it.name).put("url", it.url).put("method", it.method))
        }
        prefs?.edit()?.putString("webhooks_json", arr.toString())?.apply()
    }

    fun addWebhook(name: String, url: String, method: String = "POST") {
        if (url.isBlank()) return
        webhooks.add(WebhookItem(name.trim().ifBlank { "Webhook" }, url.trim(), method.uppercase(Locale.US)))
        webhookIdx = webhooks.lastIndex
        saveWebhooks()
        notifyChanged()
    }

    fun deleteWebhook(idx: Int) {
        if (idx !in webhooks.indices) return
        webhooks.removeAt(idx)
        webhookIdx = webhookIdx.coerceIn(0, max(0, webhooks.lastIndex))
        saveWebhooks()
        notifyChanged()
    }

    fun triggerWebhook(idx: Int = webhookIdx) {
        val w = webhooks.getOrNull(idx) ?: return
        webhookIdx = idx
        webhookLastStatus = "Đang gọi..."
        notifyChanged()
        scope.launch {
            try {
                val conn = (URL(w.url).openConnection() as HttpURLConnection).apply {
                    requestMethod = w.method
                    connectTimeout = 6000
                    readTimeout = 8000
                    if (w.method == "POST") {
                        doOutput = true
                        setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    }
                }
                if (w.method == "POST") {
                    val body = JSONObject().put("title", "Webhook: ${w.name}").put("message", "Kích hoạt từ Redmi Watch 5 Active!")
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
                }
                val code = conn.responseCode
                conn.disconnect()
                webhookLastStatus = "HTTP $code"
                pushWatchAlert("Webhook: ${w.name}", "Đã kích hoạt (${w.method}) — phản hồi HTTP $code", "default", "zap")
            } catch (e: Exception) {
                webhookLastStatus = "Lỗi"
                pushWatchAlert("Lỗi Webhook: ${w.name}", e.message ?: "Không kết nối được URL", "default", "warning")
            }
            notifyChanged()
        }
    }

    private fun handleWebhook(btn: String) {
        if (webhooks.isEmpty()) return
        when (btn) {
            "prev" -> { webhookIdx = (webhookIdx - 1 + webhooks.size) % webhooks.size; webhookLastStatus = ""; notifyChanged() }
            "next" -> { webhookIdx = (webhookIdx + 1) % webhooks.size; webhookLastStatus = ""; notifyChanged() }
            "center" -> triggerWebhook(webhookIdx)
        }
    }

    // ------------------------------------------------------------------
    // 11. Offline Scheduled Reminders (Fires via ntfy -> Mi Fitness -> Watch)
    // ------------------------------------------------------------------
    private fun loadReminders() {
        val raw = prefs?.getString("reminders_json", null) ?: return
        try {
            val arr = JSONArray(raw)
            reminders.clear()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                reminders.add(
                    ReminderItem(
                        id = o.optString("id"),
                        time = o.optString("time"),
                        title = o.optString("title"),
                        message = o.optString("message"),
                        repeatDaily = o.optBoolean("repeatDaily", true),
                        enabled = o.optBoolean("enabled", true),
                        lastFiredDate = o.optString("lastFiredDate", "")
                    )
                )
            }
        } catch (_: Exception) {}
    }

    private fun saveReminders() {
        val arr = JSONArray()
        reminders.forEach { r ->
            arr.put(
                JSONObject()
                    .put("id", r.id)
                    .put("time", r.time)
                    .put("title", r.title)
                    .put("message", r.message)
                    .put("repeatDaily", r.repeatDaily)
                    .put("enabled", r.enabled)
                    .put("lastFiredDate", r.lastFiredDate)
            )
        }
        prefs?.edit()?.putString("reminders_json", arr.toString())?.apply()
    }

    fun addReminder(time: String, title: String, message: String, repeatDaily: Boolean = true): Boolean {
        val cleanTime = time.trim()
        if (!Regex("^\\d{1,2}:\\d{2}$").matches(cleanTime)) return false
        val parts = cleanTime.split(":")
        val h = parts[0].toIntOrNull() ?: return false
        val m = parts[1].toIntOrNull() ?: return false
        if (h !in 0..23 || m !in 0..59) return false
        val norm = String.format(Locale.US, "%02d:%02d", h, m)
        reminders.add(
            ReminderItem(
                id = "${System.currentTimeMillis()}_${Random.nextInt(100, 999)}",
                time = norm,
                title = title.trim().ifBlank { "Nhắc nhở" },
                message = message.trim(),
                repeatDaily = repeatDaily
            )
        )
        reminders.sortBy { it.time }
        saveReminders()
        notifyChanged()
        return true
    }

    fun toggleReminder(id: String) {
        val r = reminders.find { it.id == id } ?: return
        r.enabled = !r.enabled
        saveReminders()
        notifyChanged()
    }

    fun deleteReminder(id: String) {
        reminders.removeAll { it.id == id }
        saveReminders()
        notifyChanged()
    }

    private fun checkLocalReminders() {
        val snapshot = reminders.toList()
        if (snapshot.isEmpty()) return
        val now = Date()
        val hhmm = SimpleDateFormat("HH:mm", Locale.US).format(now)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(now)
        var dirty = false
        for (r in snapshot) {
            if (!r.enabled) continue
            if (r.time == hhmm && r.lastFiredDate != today) {
                r.lastFiredDate = today
                if (!r.repeatDaily) r.enabled = false
                dirty = true
                pushWatchAlert("⏰ ${r.time} — ${r.title}", r.message.ifBlank { r.title }, "high", "alarm_clock")
                addLog("Da phat lich nhac: ${r.time} ${r.title}")
            }
        }
        if (dirty) {
            saveReminders()
            notifyChanged()
        }
    }

    // ------------------------------------------------------------------
    // 12. Turn-by-Turn Maps Navigation (OSRM + Nominatim + GPS -> ntfy!)
    // ------------------------------------------------------------------
    fun updateLocation(lat: Double, lon: Double, speedMps: Float, deltaMeters: Float) {
        lastLat = lat
        lastLon = lon
        hasLocationFix = true
        if (gpsActive) {
            updateGps(speedMps, deltaMeters)
        }
        if (navActive && navSteps.isNotEmpty() && navStepIdx in navSteps.indices) {
            val step = navSteps[navStepIdx]
            val dist = haversineMeters(lat, lon, step.lat, step.lon).roundToInt()
            navDistToNextM = dist

            val isLast = navStepIdx == navSteps.lastIndex
            if (isLast && dist <= 40) {
                pushWatchAlert("🏁 Đã đến nơi!", "Bạn đã đến $navDestination", "high", "checkered_flag")
                navActive = false
                navStatus = "Đã đến $navDestination!"
                notifyChanged()
                return
            }

            if (!step.preAlerted && dist in 46..165) {
                step.preAlerted = true
                pushWatchAlert("⏳ Sắp rẽ (còn ~${dist}m)", step.instruction, "high", "arrow_right")
                addLog("Nav pre-alert (${dist}m): ${step.instruction}")
            } else if (!step.turnAlerted && dist <= 45) {
                step.turnAlerted = true
                pushWatchAlert("➡️ Rẽ ngay!", step.instruction, "urgent", "rotating_light")
                addLog("Nav turn-now: ${step.instruction}")
                if (navStepIdx < navSteps.lastIndex) {
                    navStepIdx += 1
                    val nextSt = navSteps[navStepIdx]
                    navDistToNextM = haversineMeters(lat, lon, nextSt.lat, nextSt.lon).roundToInt()
                }
            }
            notifyChanged()

            // Cập nhật chỉ đường định kỳ (tag cố định -> ntfy cập nhật thay vì spam)
            val now = System.currentTimeMillis()
            if (now - navLastUpdateMs >= 15_000 && dist > 165) {
                navLastUpdateMs = now
                pushWatchAlert("🧭 $navStatus", "Còn ${dist}m, ${step.instruction} ($navDestination)", "default", "nav_update")
            }
        }
    }

    fun startNavigation(destinationQuery: String, context: Context? = null) {
        val dest = destinationQuery.trim()
        if (dest.isBlank()) return
        navDestination = dest
        navStatus = "Đang định vị GPS & tìm đường tới $dest..."
        navSteps.clear()
        navStepIdx = 0
        navLastUpdateMs = 0L
        navActive = true
        notifyChanged()

        navJob?.cancel()
        navJob = scope.launch {
            try {
                // 1. Grab instant location fix (Fused / Wi-Fi Network / GPS / Passive) — works even indoors!
                if (!hasLocationFix && context != null) {
                    trySeedLocation(context)
                }
                // Wait up to 6s for live service location fix if still acquiring
                var waited = 0
                while (!hasLocationFix && waited < 6000) {
                    kotlinx.coroutines.delay(300L)
                    waited += 300
                    if (!hasLocationFix && context != null && waited % 1200 == 0) {
                        trySeedLocation(context)
                    }
                }
                if (!hasLocationFix) {
                    val locOff = context != null && try {
                        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
                        lm != null && !lm.isLocationEnabled
                    } catch (_: Exception) { false }

                    navStatus = if (locOff) {
                        "Công tắc Vị trí (GPS) trên điện thoại đang TẮT! Kéo thanh trạng thái bật Vị trí lên."
                    } else {
                        "Chưa lấy được vị trí hiện tại. Hãy bật Vị trí (GPS) + độ chính xác cao rồi thử lại."
                    }
                    navActive = false
                    pushWatchAlert("Chưa lấy được vị trí", navStatus, "default", "warning")
                    notifyChanged()
                    return@launch
                }

                // 1. Multi-tier Geocoding: Android native Geocoder -> Photon -> Nominatim -> PC Server proxy
                var destLat: Double? = null
                var destLon: Double? = null
                var displayName = dest

                // Tier A: Android built-in Geocoder (Google Play Services, immune to ISP OSM DNS blocks!)
                if (context != null) {
                    try {
                        val gc = android.location.Geocoder(context, Locale("vi", "VN"))
                        @Suppress("DEPRECATION")
                        val list = gc.getFromLocationName("$dest, Vietnam", 1)
                            ?: gc.getFromLocationName(dest, 1)
                        val addr = list?.firstOrNull()
                        if (addr != null) {
                            destLat = addr.latitude
                            destLon = addr.longitude
                            displayName = addr.featureName ?: addr.thoroughfare ?: dest
                        }
                    } catch (_: Exception) {}
                }

                // Tier B: Photon CDN (Komoot)
                if (destLat == null) {
                    try {
                        val pUrl = "https://photon.komoot.io/api/?q=${URLEncoder.encode(dest, "UTF-8")}&limit=1"
                        val pJson = JSONObject(httpGetString(pUrl))
                        val feats = pJson.optJSONArray("features")
                        if (feats != null && feats.length() > 0) {
                            val f0 = feats.getJSONObject(0)
                            val coords = f0.getJSONObject("geometry").getJSONArray("coordinates")
                            destLon = coords.getDouble(0)
                            destLat = coords.getDouble(1)
                            displayName = f0.optJSONObject("properties")?.optString("name")?.ifBlank { dest } ?: dest
                        }
                    } catch (_: Exception) {}
                }

                // Tier C: OpenStreetMap Nominatim
                if (destLat == null) {
                    try {
                        val geoUrl = "https://nominatim.openstreetmap.org/search?q=${URLEncoder.encode(dest, "UTF-8")}&format=json&limit=1&countrycodes=vn"
                        val geoArr = JSONArray(httpGetString(geoUrl))
                        if (geoArr.length() > 0) {
                            val place = geoArr.getJSONObject(0)
                            destLat = place.getString("lat").toDouble()
                            destLon = place.getString("lon").toDouble()
                            displayName = place.optString("display_name", dest).substringBefore(",")
                        }
                    } catch (_: Exception) {}
                }

                if (destLat == null || destLon == null) {
                    navStatus = "Không tìm được tọa độ \"$dest\" (kiểm tra mạng Wi-Fi/4G hoặc tắt DNS chặn)"
                    navActive = false
                    notifyChanged()
                    return@launch
                }
                navDestination = displayName

                // 2. Multi-tier Turn-by-Turn Routing: OSRM -> OpenStreetMap.de -> PC Server proxy
                var routeJson: JSONObject? = null
                val routeUrls = listOf(
                    "https://router.project-osrm.org/route/v1/driving/$lastLon,$lastLat;$destLon,$destLat?steps=true&overview=false",
                    "https://routing.openstreetmap.de/routed-car/route/v1/driving/$lastLon,$lastLat;$destLon,$destLat?steps=true&overview=false",
                    "$pcUrl/api/nav-route?from=$lastLat,$lastLon&to=$destLat,$destLon"
                )
                var lastRouteErr = ""
                for (ru in routeUrls) {
                    try {
                        val j = JSONObject(httpGetString(ru))
                        if ((j.optJSONArray("routes")?.length() ?: 0) > 0) {
                            routeJson = j
                            break
                        }
                    } catch (e: Exception) {
                        lastRouteErr = e.message ?: "Lỗi mạng"
                    }
                }
                val routes = routeJson?.optJSONArray("routes")
                if (routes == null || routes.length() == 0) {
                    navStatus = "Không lấy được tuyến đường ($lastRouteErr)"
                    navActive = false
                    notifyChanged()
                    return@launch
                }
                val r0 = routes.getJSONObject(0)
                navTotalKm = r0.optDouble("distance", 0.0) / 1000.0
                navEtaMin = max(1, (r0.optDouble("duration", 60.0) / 60.0).roundToInt())

                val legs = r0.getJSONArray("legs")
                val stepsArr = legs.getJSONObject(0).getJSONArray("steps")
                val parsed = mutableListOf<NavStep>()
                for (i in 0 until stepsArr.length()) {
                    val s = stepsArr.getJSONObject(i)
                    val man = s.getJSONObject("maneuver")
                    val type = man.optString("type", "")
                    val mod = man.optString("modifier", "")
                    val loc = man.getJSONArray("location") // [lon, lat]
                    val road = s.optString("name", "").trim()
                    val distM = s.optDouble("distance", 0.0).roundToInt()
                    val text = formatVietnameseManeuver(type, mod, road)
                    parsed.add(NavStep(text, road, loc.getDouble(1), loc.getDouble(0), distM))
                }

                // Skip trivial depart step if there is a real first turn
                navSteps.clear()
                navSteps.addAll(parsed)
                navStepIdx = if (navSteps.size > 1) 1 else 0
                val first = navSteps[navStepIdx]
                navDistToNextM = haversineMeters(lastLat, lastLon, first.lat, first.lon).roundToInt()
                navStatus = "Đang dẫn đường tới $displayName (${String.format(Locale.US, "%.1f", navTotalKm)} km • ~$navEtaMin phút)"

                pushWatchAlert(
                    "🧭 Dẫn đường: $displayName",
                    "Tổng ${String.format(Locale.US, "%.1f", navTotalKm)} km (~$navEtaMin phút). Sắp tới (${navDistToNextM}m): ${first.instruction}",
                    "high",
                    "compass"
                )
                addLog("Nav started -> $displayName (${navSteps.size} buoc)")
            } catch (e: Exception) {
                navActive = false
                navStatus = "Lỗi tìm đường: ${e.message ?: "Kiểm tra mạng 4G"}"
            }
            notifyChanged()
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun trySeedLocation(context: Context) {
        try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager ?: return
            val providers = mutableListOf<String>()
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                providers.add(android.location.LocationManager.FUSED_PROVIDER)
            }
            providers.add(android.location.LocationManager.GPS_PROVIDER)
            providers.add(android.location.LocationManager.NETWORK_PROVIDER)
            providers.add(android.location.LocationManager.PASSIVE_PROVIDER)

            var best: android.location.Location? = null
            for (p in providers) {
                val loc = try { lm.getLastKnownLocation(p) } catch (_: Exception) { null }
                if (loc != null && (best == null || loc.time > best.time)) {
                    best = loc
                }
            }
            if (best != null) {
                lastLat = best.latitude
                lastLon = best.longitude
                hasLocationFix = true
                return
            }
            // Request single active current location (Android 11+) via Network/Fused so it works indoors too!
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                val p = when {
                    android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S &&
                        lm.isProviderEnabled(android.location.LocationManager.FUSED_PROVIDER) -> android.location.LocationManager.FUSED_PROVIDER
                    lm.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER) -> android.location.LocationManager.NETWORK_PROVIDER
                    else -> android.location.LocationManager.GPS_PROVIDER
                }
                lm.getCurrentLocation(p, null, context.mainExecutor) { loc ->
                    if (loc != null) {
                        lastLat = loc.latitude
                        lastLon = loc.longitude
                        hasLocationFix = true
                    }
                }
            }
        } catch (_: Exception) {}
    }

    fun setGoogleMapsLiveSync(enabled: Boolean) {
        gmapsLiveSyncEnabled = enabled
        if (!enabled) onGoogleMapsNavigationStopped()
        prefs?.edit()?.putBoolean("gmaps_live_sync", enabled)?.apply()
        addLog("Dong bo Google Maps truc tiep: ${if (enabled) "BAT" else "TAT"}")
        notifyChanged()
    }

    /**
     * Receives live turn-by-turn navigation updates parsed from Google Maps' ongoing notification.
     * Smart anti-spam: pushes to watch via ntfy immediately when the turn instruction changes,
     * or refreshes every 15s while moving.
     */
    fun onGoogleMapsNotificationUpdate(
        primary: String,
        detail: String,
        etaSub: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (!gmapsLiveSyncEnabled || primary.isBlank()) return
        val unchanged = gmapsLiveActive &&
            primary == gmapsLivePrimary &&
            etaSub == gmapsLiveEta
        gmapsLiveActive = true
        gmapsLivePrimary = primary
        gmapsLiveDetail = detail
        gmapsLiveEta = etaSub
        gmapsLiveUpdatedAtMs = nowMs
        navStatus = "🟢 Đồng bộ trực tiếp Google Maps${if (etaSub.isNotBlank()) " • $etaSub" else ""}"

        val normalizedKey = detail.replace(Regex("\\d+([.,]\\d+)?\\s*(m|km|ft|mi)"), "#").trim()
        val turnChanged = normalizedKey != gmapsLastAlertText
        val cooldownElapsed = (nowMs - gmapsLastAlertAtMs) >= 15_000L

        if (turnChanged || cooldownElapsed) {
            gmapsLastAlertText = normalizedKey
            gmapsLastAlertAtMs = nowMs
            val body = if (etaSub.isNotBlank()) "$primary\n⏱ $etaSub" else primary
            pushWatchAlert(
                "🧭 Google Maps",
                body,
                if (turnChanged) "high" else "default",
                "compass"
            )
            addLog("GMaps Live: $primary${if (etaSub.isNotBlank()) " ($etaSub)" else ""}")
        }
        if (!unchanged) notifyChanged()
    }

    fun onGoogleMapsNavigationStopped() {
        if (!gmapsLiveActive) return
        gmapsLiveActive = false
        gmapsLivePrimary = ""
        gmapsLiveDetail = ""
        gmapsLiveEta = ""
        gmapsLastAlertText = ""
        if (!navActive) {
            navStatus = "Google Maps đã kết thúc dẫn đường"
        }
        addLog("GMaps Live: da dung dan duong")
        notifyChanged()
    }

    fun stopNavigation() {
        navJob?.cancel()
        navJob = null
        navActive = false
        gmapsLiveActive = false
        navStatus = "Đã dừng dẫn đường"
        notifyChanged()
    }

    private fun handleNavigation(btn: String) {
        if (gmapsLiveActive && gmapsLivePrimary.isNotBlank()) {
            if (btn == "center") {
                val body = if (gmapsLiveEta.isNotBlank()) "$gmapsLivePrimary\n⏱ $gmapsLiveEta" else gmapsLivePrimary
                pushWatchAlert("🧭 Google Maps Live", body, "high", "compass")
            }
            return
        }
        if (navSteps.isEmpty()) return
        when (btn) {
            "prev" -> { navStepIdx = max(0, navStepIdx - 1); notifyChanged() }
            "next" -> { navStepIdx = min(navSteps.lastIndex, navStepIdx + 1); notifyChanged() }
            "center" -> {
                val st = navSteps.getOrNull(navStepIdx) ?: return
                val distStr = if (navDistToNextM >= 1000) String.format(Locale.US, "%.1f km", navDistToNextM / 1000.0) else "${navDistToNextM}m"
                pushWatchAlert("🧭 Bước ${navStepIdx + 1}/${navSteps.size} ($distStr)", st.instruction, "high", "compass")
            }
        }
    }

    private fun formatVietnameseManeuver(type: String, modifier: String, road: String): String {
        val roadSuffix = if (road.isNotBlank()) " vào $road" else ""
        return when (type) {
            "depart" -> "Xuất phát${if (road.isNotBlank()) " theo $road" else ""}"
            "arrive" -> "Đã đến điểm đích!"
            "roundabout", "rotary" -> "Vào vòng xoay, đi ra$roadSuffix"
            "merge" -> "Nhập làn$roadSuffix"
            "fork" -> when {
                modifier.contains("left") -> "Đi nhánh trái$roadSuffix"
                modifier.contains("right") -> "Đi nhánh phải$roadSuffix"
                else -> "Đi tiếp$roadSuffix"
            }
            else -> when (modifier) {
                "left" -> "Rẽ trái$roadSuffix"
                "sharp left" -> "Rẽ ngoặt trái$roadSuffix"
                "slight left" -> "Chếch sang trái$roadSuffix"
                "right" -> "Rẽ phải$roadSuffix"
                "sharp right" -> "Rẽ ngoặt phải$roadSuffix"
                "slight right" -> "Chếch sang phải$roadSuffix"
                "uturn" -> "Quay đầu$roadSuffix"
                else -> "Đi thẳng$roadSuffix"
            }
        }
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
        return 2 * r * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1 - a))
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
                    // Auto-sync ntfyTopic from PC Server if phone hasn't configured one yet
                    val pcTopic = obj.optJSONObject("automation")?.optString("ntfyTopic", "") ?: ""
                    if (ntfyTopic.isBlank() && pcTopic.isNotBlank()) {
                        saveNtfySettings(pcTopic, ntfyPushAll)
                    }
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
    // 14. Teleprompter (Presentation Cues + Optional PC Slide Sync)
    // ------------------------------------------------------------------
    private fun loadTeleprompter() {
        val raw = prefs?.getString("teleprompter_cues", null)
        if (!raw.isNullOrBlank()) {
            val lines = raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isNotEmpty()) {
                teleprompterCues.clear()
                teleprompterCues.addAll(lines)
            }
        }
        teleprompterSyncPcSlide = prefs?.getBoolean("teleprompter_sync_pc", true) ?: true
        teleprompterIdx = teleprompterIdx.coerceIn(0, (teleprompterCues.size - 1).coerceAtLeast(0))
    }

    fun saveTeleprompter(scriptText: String, syncPcSlide: Boolean) {
        val lines = scriptText.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isNotEmpty()) {
            teleprompterCues.clear()
            teleprompterCues.addAll(lines)
        }
        teleprompterSyncPcSlide = syncPcSlide
        teleprompterIdx = 0
        prefs?.edit()
            ?.putString("teleprompter_cues", teleprompterCues.joinToString("\n"))
            ?.putBoolean("teleprompter_sync_pc", syncPcSlide)
            ?.apply()
        addLog("Da luu ${teleprompterCues.size} y thuyet trinh (syncPC=$syncPcSlide)")
        notifyChanged()
    }

    private fun handleTeleprompter(btn: String) {
        if (teleprompterCues.isEmpty()) return
        when (btn) {
            "prev" -> {
                teleprompterIdx = if (teleprompterIdx > 0) teleprompterIdx - 1 else teleprompterCues.lastIndex
                if (teleprompterSyncPcSlide && pcConnected) handlePcRemote("prev")
                val cue = teleprompterCues[teleprompterIdx]
                pushWatchAlert("🎤 Ý ${teleprompterIdx + 1}/${teleprompterCues.size}", cue, "default", "microphone")
            }
            "next" -> {
                teleprompterIdx = (teleprompterIdx + 1) % teleprompterCues.size
                if (teleprompterSyncPcSlide && pcConnected) handlePcRemote("next")
                val cue = teleprompterCues[teleprompterIdx]
                pushWatchAlert("🎤 Ý ${teleprompterIdx + 1}/${teleprompterCues.size}", cue, "default", "microphone")
            }
            "center" -> {
                val cue = teleprompterCues[teleprompterIdx]
                pushWatchAlert("🎤 Nhắc ý ${teleprompterIdx + 1}/${teleprompterCues.size}", cue, "high", "memo")
            }
        }
        notifyChanged()
    }

    // ------------------------------------------------------------------
    // 15. Phone Battery Full / Low Alert via ntfy
    // ------------------------------------------------------------------
    private fun loadBatteryAlertPrefs() {
        val p = prefs ?: return
        batteryAlertEnabled = p.getBoolean("bat_alert_en", true)
        batteryHighPct = p.getInt("bat_alert_high", 90).coerceIn(70, 100)
        batteryLowPct = p.getInt("bat_alert_low", 15).coerceIn(5, 35)
    }

    fun saveBatteryAlertPrefs(enabled: Boolean, highPct: Int, lowPct: Int) {
        batteryAlertEnabled = enabled
        batteryHighPct = highPct.coerceIn(70, 100)
        batteryLowPct = lowPct.coerceIn(5, 35)
        batteryHighNotified = false
        batteryLowNotified = false
        prefs?.edit()
            ?.putBoolean("bat_alert_en", batteryAlertEnabled)
            ?.putInt("bat_alert_high", batteryHighPct)
            ?.putInt("bat_alert_low", batteryLowPct)
            ?.apply()
        addLog("Canh bao pin: ${if (enabled) "BAT" else "TAT"} (Day>=$batteryHighPct%, Yeu<=$batteryLowPct%)")
        notifyChanged()
    }

    fun onPhoneBatteryUpdate(pct: Int, isCharging: Boolean) {
        if (pct < 0) return
        phoneBatteryPct = pct
        phoneCharging = isCharging
        if (!batteryAlertEnabled) return

        // Reset hysteresis flags when leaving alert zone
        if (!isCharging || pct <= batteryHighPct - 5) batteryHighNotified = false
        if (isCharging || pct >= batteryLowPct + 5) batteryLowNotified = false

        if (isCharging && pct >= batteryHighPct && !batteryHighNotified) {
            batteryHighNotified = true
            pushWatchAlert(
                "🔋 Pin điện thoại đã đạt $pct%",
                "Có thể rút sạc ngay để bảo vệ tuổi thọ pin nhé!",
                "high",
                "battery"
            )
            addLog("Bao pin day $pct% -> ntfy")
        } else if (!isCharging && pct <= batteryLowPct && !batteryLowNotified) {
            batteryLowNotified = true
            pushWatchAlert(
                "🪫 Pin điện thoại yếu ($pct%)",
                "Nhớ cắm sạc sớm để giữ kết nối Redmi Watch Hub liên tục!",
                "high",
                "warning"
            )
            addLog("Bao pin yeu $pct% -> ntfy")
        }
    }

    // ------------------------------------------------------------------
    // 16. Smart Class Timetable (Weekly Schedule + .ICS Calendar Import)
    // ------------------------------------------------------------------
    fun dayOfWeekLabel(dow: Int): String = when (dow) {
        2 -> "T2"; 3 -> "T3"; 4 -> "T4"; 5 -> "T5"; 6 -> "T6"; 7 -> "T7"; else -> "CN"
    }

    private fun loadTimetable() {
        timetable.clear()
        val raw = prefs?.getString("timetable_json", null) ?: return
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                timetable.add(
                    TimetableEntry(
                        id = o.optString("id", "tt_$i"),
                        dayOfWeek = o.optInt("dow", 2),
                        hour = o.optInt("h", 7),
                        minute = o.optInt("m", 30),
                        subject = o.optString("subject", ""),
                        room = o.optString("room", ""),
                        leadMinutes = o.optInt("lead", 10),
                        enabled = o.optBoolean("enabled", true),
                        lastFiredDate = o.optString("lastFired", "")
                    )
                )
            }
        } catch (_: Exception) {}
    }

    fun saveTimetable() {
        val arr = JSONArray()
        timetable.forEach { e ->
            arr.put(JSONObject().apply {
                put("id", e.id)
                put("dow", e.dayOfWeek)
                put("h", e.hour)
                put("m", e.minute)
                put("subject", e.subject)
                put("room", e.room)
                put("lead", e.leadMinutes)
                put("enabled", e.enabled)
                put("lastFired", e.lastFiredDate)
            })
        }
        prefs?.edit()?.putString("timetable_json", arr.toString())?.apply()
    }

    fun addTimetableEntry(dayOfWeek: Int, hour: Int, minute: Int, subject: String, room: String, leadMin: Int = 10) {
        val entry = TimetableEntry(
            id = "tt_${System.currentTimeMillis()}_${Random.nextInt(100, 999)}",
            dayOfWeek = dayOfWeek.coerceIn(2, 8),
            hour = hour.coerceIn(0, 23),
            minute = minute.coerceIn(0, 59),
            subject = subject.trim().ifBlank { "Môn học" },
            room = room.trim(),
            leadMinutes = leadMin.coerceIn(0, 60)
        )
        timetable.add(entry)
        timetable.sortWith(compareBy<TimetableEntry> { it.dayOfWeek }.thenBy { it.hour * 60 + it.minute })
        saveTimetable()
        addLog("Them TKB: ${dayOfWeekLabel(entry.dayOfWeek)} ${String.format(Locale.US, "%02d:%02d", entry.hour, entry.minute)} ${entry.subject}")
        notifyChanged()
    }

    fun deleteTimetableEntry(id: String) {
        timetable.removeAll { it.id == id }
        saveTimetable()
        notifyChanged()
    }

    /**
     * Parses standard iCalendar (.ics) events from Google Calendar / University portals
     * and adds weekly class entries automatically!
     */
    fun importIcsTimetable(icsContent: String): Int {
        // Unfold RFC 5545 folded lines
        val unfolded = icsContent.replace("\r\n ", "").replace("\n ", "").replace("\r\n\t", "").replace("\n\t", "")
        val events = unfolded.split("BEGIN:VEVENT")
        var added = 0
        val seenKeys = HashSet<String>()
        timetable.forEach { seenKeys.add("${it.dayOfWeek}_${it.hour}_${it.minute}_${it.subject}") }

        val cal = java.util.Calendar.getInstance()
        for (idx in 1 until events.size) {
            val block = events[idx].substringBefore("END:VEVENT")
            var summary = ""
            var location = ""
            var dtStart = ""
            var byDay = ""
            for (rawLine in block.lines()) {
                val line = rawLine.trim()
                when {
                    line.startsWith("SUMMARY", true) -> summary = unescapeIcs(line.substringAfter(":").trim())
                    line.startsWith("LOCATION", true) -> location = unescapeIcs(line.substringAfter(":").trim())
                    line.startsWith("DTSTART", true) -> dtStart = line.substringAfter(":").trim()
                    line.startsWith("RRULE", true) -> {
                        val m = Regex("BYDAY=([A-Z,]+)").find(line)
                        if (m != null) byDay = m.groupValues[1]
                    }
                }
            }
            if (summary.isBlank() || dtStart.length < 13) continue
            val mDt = Regex("(\\d{4})(\\d{2})(\\d{2})T(\\d{2})(\\d{2})(?:\\d{2})?(Z)?").find(dtStart) ?: continue
            val yr = mDt.groupValues[1].toInt()
            val mo = mDt.groupValues[2].toInt() - 1
            val da = mDt.groupValues[3].toInt()
            var hr = mDt.groupValues[4].toInt()
            var mn = mDt.groupValues[5].toInt()
            val isUtc = mDt.groupValues[6] == "Z"

            if (isUtc) {
                val utcCal = java.util.Calendar.getInstance(TimeZone.getTimeZone("UTC"))
                utcCal.clear()
                utcCal.set(yr, mo, da, hr, mn, 0)
                cal.timeInMillis = utcCal.timeInMillis
                hr = cal.get(java.util.Calendar.HOUR_OF_DAY)
                mn = cal.get(java.util.Calendar.MINUTE)
            } else {
                cal.clear()
                cal.set(yr, mo, da, hr, mn, 0)
            }

            val dows = mutableListOf<Int>()
            if (byDay.isNotBlank()) {
                val map = mapOf("MO" to 2, "TU" to 3, "WE" to 4, "TH" to 5, "FR" to 6, "SA" to 7, "SU" to 8)
                byDay.split(",").forEach { code -> map[code.trim()]?.let { dows.add(it) } }
            }
            if (dows.isEmpty()) {
                val calDow = cal.get(java.util.Calendar.DAY_OF_WEEK) // Sun=1, Mon=2..Sat=7
                dows.add(if (calDow == java.util.Calendar.SUNDAY) 8 else calDow)
            }

            for (dow in dows) {
                val key = "${dow}_${hr}_${mn}_${summary}"
                if (seenKeys.add(key)) {
                    timetable.add(
                        TimetableEntry(
                            id = "ics_${System.currentTimeMillis()}_${added}_${dow}",
                            dayOfWeek = dow,
                            hour = hr,
                            minute = mn,
                            subject = summary.take(48),
                            room = location.take(28),
                            leadMinutes = 10
                        )
                    )
                    added++
                }
            }
        }
        if (added > 0) {
            timetable.sortWith(compareBy<TimetableEntry> { it.dayOfWeek }.thenBy { it.hour * 60 + it.minute })
            saveTimetable()
            addLog("Import ICS thanh cong: +$added buoi hoc")
            notifyChanged()
        }
        return added
    }

    private fun unescapeIcs(value: String): String =
        value.replace("\\,", ",")
            .replace("\\;", ";")
            .replace("\\n", " ")
            .replace("\\N", " ")
            .replace("\\\\", "\\")

    /**
     * Extracts and parses a JSON array of TimetableEntry items from an AI response
     * (handles optional markdown code fences or prose around the JSON array).
     */
    fun parseTimetableJson(rawText: String): List<TimetableEntry>? {
        val stripped = rawText.replace(Regex("```json|```", RegexOption.IGNORE_CASE), "").trim()
        val start = stripped.indexOf('[')
        val end = stripped.lastIndexOf(']')
        if (start < 0 || end < start) return null
        val jsonStr = stripped.substring(start, end + 1)
        return try {
            val arr = JSONArray(jsonStr)
            val entries = mutableListOf<TimetableEntry>()
            val baseTs = System.currentTimeMillis()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val subj = o.optString("subject", "").trim().take(48)
                if (subj.isBlank()) continue
                entries.add(
                    TimetableEntry(
                        id = "ai_${baseTs}_$i",
                        dayOfWeek = o.optInt("dow", 2).coerceIn(2, 8),
                        hour = o.optInt("h", 7).coerceIn(0, 23),
                        minute = o.optInt("m", 0).coerceIn(0, 59),
                        subject = subj,
                        room = o.optString("room", "").trim().take(28),
                        leadMinutes = 10
                    )
                )
            }
            entries
        } catch (_: Exception) {
            null
        }
    }

    fun analyzeTimetableImage(imageBase64: String, onResult: (List<TimetableEntry>?, String?) -> Unit) {
        val key = geminiApiKey
        if (key.isBlank()) {
            onResult(null, "Chưa nhập Gemini API Key — vào Cài đặt để nhập.")
            return
        }
        scope.launch {
            try {
                val prompt = """Phân tích ảnh thời khóa biểu này và trả về JSON array.
Mỗi phần tử có dạng: {"dow": 2-8, "h": 0-23, "m": 0-59, "subject": "tên môn", "room": "phòng"}
dow: 2=Thứ2, 3=Thứ3, 4=Thứ4, 5=Thứ5, 6=Thứ6, 7=Thứ7, 8=CN
Chỉ trả về JSON array, không giải thích, không markdown.
Nếu không đọc được ảnh, trả về []."""
                val payload = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", JSONArray()
                    .put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", imageBase64)))
                    .put(JSONObject().put("text", prompt))
                )))
                val primary = geminiModel.ifBlank { DEFAULT_GEMINI_MODEL }
                val candidates = linkedSetOf(primary, "gemini-3.8-flash", "gemini-3.6-flash", "gemini-3.5-flash-lite")
                var lastErr: String? = null
                var success = false
                for (model in candidates) {
                    val url = "https://generativelanguage.googleapis.com/v1beta/models/${URLEncoder.encode(model, "UTF-8")}:generateContent?key=${URLEncoder.encode(key, "UTF-8")}"
                    val res = httpPostJson(url, payload, readTimeoutMs = 30_000)
                    val txt = res?.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)?.optString("text")
                    if (!txt.isNullOrBlank()) {
                        val parsed = parseTimetableJson(txt)
                        if (parsed != null) {
                            if (parsed.isEmpty()) {
                                onResult(null, "Không đọc được môn học nào từ ảnh — thử ảnh rõ hơn.")
                            } else {
                                onResult(parsed, null)
                            }
                            success = true
                            break
                        } else {
                            lastErr = txt.take(120)
                            continue
                        }
                    } else {
                        val apiErr = res?.optJSONObject("error")?.optString("message") ?: ""
                        if (apiErr.contains("image input", ignoreCase = true) || apiErr.contains("does not support", ignoreCase = true)) {
                            lastErr = "Model \"$model\" không hỗ trợ đọc ảnh"
                            continue
                        }
                        if (apiErr.isNotBlank()) lastErr = apiErr.take(120)
                    }
                }
                if (!success) {
                    onResult(null, lastErr ?: "Không có model nào đọc được ảnh — hãy kiểm tra API Key.")
                }
            } catch (e: Exception) {
                onResult(null, "Lỗi phân tích: ${e.message}")
            }
        }
    }

    private fun checkTimetableDue() {
        val snapshot = timetable.toList()
        if (snapshot.isEmpty()) return
        val cal = java.util.Calendar.getInstance()
        val calDow = cal.get(java.util.Calendar.DAY_OF_WEEK)
        val todayDow = if (calDow == java.util.Calendar.SUNDAY) 8 else calDow
        val nowMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        val todayStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
        var dirty = false

        for (e in snapshot) {
            if (!e.enabled || e.dayOfWeek != todayDow || e.lastFiredDate == todayStr) continue
            val classMin = e.hour * 60 + e.minute
            val triggerMin = (classMin - e.leadMinutes).coerceAtLeast(0)
            if (nowMin in triggerMin..classMin) {
                e.lastFiredDate = todayStr
                dirty = true
                val timeTxt = String.format(Locale.US, "%02d:%02d", e.hour, e.minute)
                val roomTxt = if (e.room.isNotBlank()) " • Phòng ${e.room}" else ""
                val leadTxt = if (e.leadMinutes > 0) "${e.leadMinutes} phút nữa" else "Đến giờ vào lớp"
                pushWatchAlert(
                    "📚 $leadTxt: ${e.subject}",
                    "Bắt đầu lúc $timeTxt (${dayOfWeekLabel(e.dayOfWeek)})$roomTxt",
                    "high",
                    "books"
                )
                addLog("Nhac TKB: ${e.subject} ($timeTxt$roomTxt)")
            }
        }
        if (dirty) saveTimetable()
    }

    // ------------------------------------------------------------------
    // 17. Interactive Watchface Game (Media Controller + Watchface Canvas + .bin Sync)
    // ------------------------------------------------------------------
    fun getPetStage(): Int = when {
        wfPetLevel >= 12 -> 4 // Thần Long Apex
        wfPetLevel >= 8 -> 3  // Lôi Long Wyvern
        wfPetLevel >= 5 -> 2  // Hỏa Long Drake
        wfPetLevel >= 2 -> 1  // Rồng Con Baby
        else -> 0             // Trứng Rồng
    }

    fun getPetStageName(stage: Int = getPetStage()): String = when (stage) {
        0 -> "Trứng Rồng"
        1 -> "Rồng Con"
        2 -> "Hỏa Long"
        3 -> "Lôi Long"
        else -> "Thần Long Apex"
    }

    fun getPetXpTarget(level: Int = wfPetLevel): Int = 50 + (level - 1) * 35

    private fun loadWatchfaceGame() {
        val p = prefs ?: return
        wfGameSubMode = p.getString("wfg_submode", "pet") ?: "pet"
        wfPetName = p.getString("wfg_pet_name", "CyberDragon")?.ifBlank { "CyberDragon" } ?: "CyberDragon"
        wfPetLevel = p.getInt("wfg_pet_lv", 1).coerceAtLeast(1)
        wfPetXp = p.getInt("wfg_pet_xp", 0).coerceAtLeast(0)
        wfPetHunger = p.getInt("wfg_pet_hunger", 80).coerceIn(0, 100)
        wfPetHappy = p.getInt("wfg_pet_happy", 80).coerceIn(0, 100)
        wfPetEnergy = p.getInt("wfg_pet_energy", 85).coerceIn(0, 100)
        wfPetCoins = p.getInt("wfg_pet_coins", 20).coerceAtLeast(0)
        wfDodgeBest = p.getInt("wfg_dodge_best", 0).coerceAtLeast(0)
    }

    private fun saveWatchfaceGame() {
        prefs?.edit()
            ?.putString("wfg_submode", wfGameSubMode)
            ?.putString("wfg_pet_name", wfPetName)
            ?.putInt("wfg_pet_lv", wfPetLevel)
            ?.putInt("wfg_pet_xp", wfPetXp)
            ?.putInt("wfg_pet_hunger", wfPetHunger)
            ?.putInt("wfg_pet_happy", wfPetHappy)
            ?.putInt("wfg_pet_energy", wfPetEnergy)
            ?.putInt("wfg_pet_coins", wfPetCoins)
            ?.putInt("wfg_dodge_best", wfDodgeBest)
            ?.apply()
    }

    fun setWatchfaceGameSubMode(subMode: String) {
        wfGameSubMode = if (subMode == "dodge") "dodge" else "pet"
        if (wfGameSubMode == "dodge" && !wfDodgeRunning && !wfDodgeGameOver) {
            wfDodgeLastMsg = "Bấm ⏯ để bắt đầu né thiên thạch trên hình nền!"
        }
        saveWatchfaceGame()
        notifyChanged()
    }

    fun renameWatchfacePet(newName: String) {
        wfPetName = newName.trim().ifBlank { "CyberDragon" }.take(18)
        saveWatchfaceGame()
        notifyChanged()
    }

    fun resetWatchfaceGame(keepBest: Boolean = true) {
        wfPetLevel = 1
        wfPetXp = 0
        wfPetHunger = 80
        wfPetHappy = 80
        wfPetEnergy = 85
        wfPetCoins = 20
        wfPetActionAnim = "idle"
        wfPetActionAtMs = 0L
        wfPetLastMsg = "Đã ấp lại Trứng Rồng mới! Bấm ⏮ Ăn • ⏯ Chơi • ⏭ Ngủ"
        wfDodgeRunning = false
        wfDodgeGameOver = false
        wfDodgeLane = 1
        wfDodgeScore = 0
        if (!keepBest) wfDodgeBest = 0
        wfDodgeBlasts = 3
        wfDodgeObstacles.clear()
        wfDodgeLastMsg = "Bấm ⏯ để bắt đầu né thiên thạch trên hình nền!"
        saveWatchfaceGame()
        notifyChanged()
    }

    private fun grantPetXp(amount: Int): Boolean {
        val prevStage = getPetStage()
        wfPetXp += amount.coerceAtLeast(0)
        var leveled = false
        while (wfPetXp >= getPetXpTarget(wfPetLevel)) {
            wfPetXp -= getPetXpTarget(wfPetLevel)
            wfPetLevel += 1
            wfPetCoins += 15
            leveled = true
        }
        val newStage = getPetStage()
        if (newStage > prevStage) {
            wfPetActionAnim = "evolve"
            wfPetActionAtMs = System.currentTimeMillis()
            val stageName = getPetStageName(newStage)
            wfPetLastMsg = "TIẾN HÓA! $wfPetName đã thành $stageName (LV$wfPetLevel)!"
            pushWatchAlert(
                "🐉 Rồng tiến hóa: $stageName!",
                "$wfPetName đạt LV$wfPetLevel! Vào app để đồng bộ ngay hình nền đồng hồ (.bin) cấp mới.",
                "high",
                "dragon"
            )
            addLog("CyberPet tien hoa -> $stageName (LV$wfPetLevel)")
        } else if (leveled) {
            wfPetLastMsg = "Lên cấp LV$wfPetLevel! (+15 Xu)"
            pushWatchAlert(
                "⭐ $wfPetName lên cấp LV$wfPetLevel!",
                "${getPetStageName()} • +15 Xu • Tiếp tục bấm ⏮ Ăn / ⏯ Luyện để tiến hóa!",
                "default",
                "sparkles"
            )
            addLog("CyberPet len cap LV$wfPetLevel")
        }
        return leveled
    }

    /** Direct tap interaction on the live Watchface Canvas */
    fun petDragonOnWatchface() {
        if (wfGameSubMode == "dodge") {
            handleWatchfaceGame("center")
            return
        }
        wfPetHappy = (wfPetHappy + 10).coerceAtMost(100)
        wfPetActionAnim = "pet"
        wfPetActionAtMs = System.currentTimeMillis()
        wfPetLastMsg = "❤️ $wfPetName thích lắm! (+10 Vui, +6 XP)"
        grantPetXp(6)
        saveWatchfaceGame()
        notifyChanged()
    }

    fun startOrRestartDodgeGame() {
        wfGameSubMode = "dodge"
        wfDodgeRunning = true
        wfDodgeGameOver = false
        wfDodgeLane = 1
        wfDodgeScore = 0
        wfDodgeBlasts = 3
        wfDodgeObstacles.clear()
        wfDodgeObstacles.add(DodgeObstacle(Random.nextInt(0, 3), 0))
        wfDodgeLastMsg = "Đang bay! ⏮ Trái • ⏯ Bắn Laser • ⏭ Phải"
        notifyChanged()
    }

    private fun handleWatchfaceGame(btn: String) {
        if (wfGameSubMode == "dodge") {
            handleWatchfaceDodge(btn)
        } else {
            handleWatchfacePet(btn)
        }
    }

    private fun handleWatchfacePet(btn: String) {
        val now = System.currentTimeMillis()
        when (btn) {
            "prev" -> {
                wfPetHunger = (wfPetHunger + 24).coerceAtMost(100)
                wfPetHappy = (wfPetHappy + 5).coerceAtMost(100)
                wfPetActionAnim = "eat"
                wfPetActionAtMs = now
                wfPetLastMsg = "🍖 Đã cho $wfPetName ăn! (Đói $wfPetHunger% • +12 XP)"
                grantPetXp(12)
            }
            "center" -> {
                if (wfPetEnergy < 12) {
                    wfPetActionAnim = "sleep"
                    wfPetActionAtMs = now
                    wfPetLastMsg = "😴 $wfPetName đang mệt ($wfPetEnergy%) — bấm ⏭ để nghỉ ngơi!"
                } else {
                    wfPetEnergy = (wfPetEnergy - 14).coerceAtLeast(0)
                    wfPetHunger = (wfPetHunger - 6).coerceAtLeast(0)
                    wfPetHappy = (wfPetHappy + 22).coerceAtMost(100)
                    wfPetCoins += 5
                    wfPetActionAnim = "play"
                    wfPetActionAtMs = now
                    wfPetLastMsg = "🔥 Huấn luyện xong! (+22 Vui • +20 XP • +5 Xu)"
                    grantPetXp(20)
                }
            }
            else -> {
                wfPetEnergy = (wfPetEnergy + 30).coerceAtMost(100)
                wfPetHunger = (wfPetHunger - 4).coerceAtLeast(0)
                wfPetActionAnim = "sleep"
                wfPetActionAtMs = now
                wfPetLastMsg = "🌙 $wfPetName nghỉ ngơi hồi năng lượng ($wfPetEnergy%)"
                grantPetXp(6)
            }
        }
        saveWatchfaceGame()
        notifyChanged()
    }

    private fun handleWatchfaceDodge(btn: String) {
        if (!wfDodgeRunning || wfDodgeGameOver) {
            if (btn == "center" || btn == "next" || btn == "prev") {
                startOrRestartDodgeGame()
            }
            return
        }
        when (btn) {
            "prev" -> {
                wfDodgeLane = (wfDodgeLane - 1).coerceAtLeast(0)
                wfDodgeLastMsg = "Lách sang Trái (Làn ${wfDodgeLane + 1}) • Điểm $wfDodgeScore"
            }
            "next" -> {
                wfDodgeLane = (wfDodgeLane + 1).coerceAtMost(2)
                wfDodgeLastMsg = "Lách sang Phải (Làn ${wfDodgeLane + 1}) • Điểm $wfDodgeScore"
            }
            "center" -> {
                if (wfDodgeBlasts > 0) {
                    wfDodgeBlasts -= 1
                    wfDodgeBlastAtMs = System.currentTimeMillis()
                    val removed = wfDodgeObstacles.removeAll { it.lane == wfDodgeLane }
                    if (removed) {
                        wfDodgeScore += 3
                        if (wfDodgeScore > wfDodgeBest) {
                            wfDodgeBest = wfDodgeScore
                            saveWatchfaceGame()
                        }
                        wfDodgeLastMsg = "⚡ Bắn tan thiên thạch! (+3đ • Còn $wfDodgeBlasts tia)"
                    } else {
                        wfDodgeLastMsg = "⚡ Bắn tia laser! (Còn $wfDodgeBlasts tia)"
                    }
                } else {
                    wfDodgeLastMsg = "Hết tia laser! Né thêm để hồi năng lượng."
                }
            }
        }
        notifyChanged()
    }

    /** Advances active Watchface Game state by 1 second (called from onOneSecondTick). */
    fun tickWatchfaceGameOneSecond(): Boolean {
        var changed = false
        // Gentle Pet decay every 60s
        wfPetDecayCounter = (wfPetDecayCounter + 1) % 60
        if (wfPetDecayCounter == 0) {
            val prevH = wfPetHunger
            val prevP = wfPetHappy
            wfPetHunger = (wfPetHunger - 2).coerceAtLeast(0)
            wfPetHappy = (wfPetHappy - 1).coerceAtLeast(0)
            wfPetEnergy = (wfPetEnergy + 1).coerceAtMost(100)
            if (wfPetHunger != prevH || wfPetHappy != prevP) {
                saveWatchfaceGame()
                if (mode == WatchMode.WATCHFACE_GAME && wfGameSubMode == "pet") changed = true
            }
        }

        // 3-Lane Dodge tick when active & running
        if (mode == WatchMode.WATCHFACE_GAME && wfGameSubMode == "dodge" && wfDodgeRunning && !wfDodgeGameOver) {
            val iter = wfDodgeObstacles.iterator()
            var hit = false
            while (iter.hasNext()) {
                val obs = iter.next()
                obs.row += 1
                if (obs.row == 3 && obs.lane == wfDodgeLane) {
                    hit = true
                } else if (obs.row > 3) {
                    iter.remove()
                }
            }
            if (hit) {
                wfDodgeRunning = false
                wfDodgeGameOver = true
                val isRecord = wfDodgeScore > wfDodgeBest
                if (isRecord) {
                    wfDodgeBest = wfDodgeScore
                    saveWatchfaceGame()
                }
                wfDodgeLastMsg = "💥 Va chạm! Điểm: $wfDodgeScore (Kỷ lục: $wfDodgeBest) — Bấm ⏯ chơi lại"
                if (isRecord && wfDodgeScore >= 5) {
                    pushWatchAlert("🏆 Kỷ lục Game Hình Nền mới!", "Bạn đạt $wfDodgeScore điểm Né Thiên Thạch trên cổ tay!", "high", "trophy")
                }
            } else {
                wfDodgeScore += 1
                if (wfDodgeScore % 8 == 0 && wfDodgeBlasts < 3) {
                    wfDodgeBlasts += 1
                }
                if (wfDodgeScore > wfDodgeBest) {
                    wfDodgeBest = wfDodgeScore
                    saveWatchfaceGame()
                }
                // Spawn next obstacle at row 0 (ensure at least 1 lane always remains clear!)
                val spawnLane = Random.nextInt(0, 3)
                val busyAtTop = wfDodgeObstacles.count { it.row == 0 }
                if (busyAtTop < 2) {
                    wfDodgeObstacles.add(DodgeObstacle(spawnLane, 0))
                }
            }
            changed = true
        }
        return changed
    }

    private fun getWatchfaceGameDisplay(): WatchDisplay {
        return if (wfGameSubMode == "dodge") {
            if (wfDodgeGameOver) {
                WatchDisplay(
                    "GAME OVER | Diem:$wfDodgeScore (Max:$wfDodgeBest)",
                    "Bam || de choi lai",
                    "WF DODGE"
                )
            } else if (!wfDodgeRunning) {
                WatchDisplay(
                    "NE THIEN THACH | Max:$wfDodgeBest",
                    "<<Trai ||BAT DAU >>Phai",
                    "WF DODGE"
                )
            } else {
                val cells = arrayOf(".", ".", ".")
                for (obs in wfDodgeObstacles) {
                    if (obs.lane in 0..2 && obs.row in 1..3) {
                        cells[obs.lane] = if (obs.row >= 2) "!" else "*"
                    }
                }
                cells[wfDodgeLane] = "^"
                WatchDisplay(
                    "[ ${cells[0]} | ${cells[1]} | ${cells[2]} ] ${wfDodgeScore}d",
                    "<<Trai ||Ban($wfDodgeBlasts) >>Phai",
                    "WF DODGE"
                )
            }
        } else {
            val stg = getPetStageName()
            val xpTarget = getPetXpTarget().coerceAtLeast(1)
            val xpPct = (wfPetXp * 100 / xpTarget).coerceIn(0, 100)
            val filled = (xpPct * 6 / 100).coerceIn(0, 6)
            val xpBar = "[" + "#".repeat(filled) + "-".repeat(6 - filled) + "]"
            val recentAnim = (System.currentTimeMillis() - wfPetActionAtMs) < 3500L
            val actPrefix = if (recentAnim) {
                when (wfPetActionAnim) {
                    "eat" -> "+AN "
                    "play" -> "LUA! "
                    "sleep" -> "Zzz "
                    "pet" -> "<3 "
                    "evolve" -> "EVOLVE! "
                    else -> ""
                }
            } else ""
            WatchDisplay(
                title = toWatchText("LV$wfPetLevel $stg $xpBar ${xpPct}%").take(54),
                artist = toWatchText("${actPrefix}D:$wfPetHunger V:$wfPetHappy E:$wfPetEnergy | <<An ||Choi >>Ngu").take(54),
                modeTag = "WF PET",
                progressCurrentMs = wfPetXp.toLong() * 1000L,
                progressTotalMs = xpTarget.toLong() * 1000L
            )
        }
    }

    // ------------------------------------------------------------------
    // 18. Phone Calendar & Customizable Notes (Full Date & Time Display)
    // ------------------------------------------------------------------
    private fun vnDayShortFromCal(calDow: Int): String = when (calDow) {
        java.util.Calendar.MONDAY -> "T2"
        java.util.Calendar.TUESDAY -> "T3"
        java.util.Calendar.WEDNESDAY -> "T4"
        java.util.Calendar.THURSDAY -> "T5"
        java.util.Calendar.FRIDAY -> "T6"
        java.util.Calendar.SATURDAY -> "T7"
        else -> "CN"
    }

    fun formatFullDateTime(ms: Long, includeYear: Boolean = calShowYear): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = ms }
        val dow = vnDayShortFromCal(cal.get(java.util.Calendar.DAY_OF_WEEK))
        val dd = cal.get(java.util.Calendar.DAY_OF_MONTH)
        val mm = cal.get(java.util.Calendar.MONTH) + 1
        val yyyy = cal.get(java.util.Calendar.YEAR)
        val hh = cal.get(java.util.Calendar.HOUR_OF_DAY)
        val min = cal.get(java.util.Calendar.MINUTE)
        val datePart = if (includeYear) {
            String.format(Locale.US, "%s %02d/%02d/%04d", dow, dd, mm, yyyy)
        } else {
            String.format(Locale.US, "%s %02d/%02d", dow, dd, mm)
        }
        return String.format(Locale.US, "%s • %02d:%02d", datePart, hh, min)
    }

    fun formatCompactDateTime(ms: Long): String {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = ms }
        return String.format(
            Locale.US,
            "%02d/%02d %02d:%02d",
            cal.get(java.util.Calendar.DAY_OF_MONTH),
            cal.get(java.util.Calendar.MONTH) + 1,
            cal.get(java.util.Calendar.HOUR_OF_DAY),
            cal.get(java.util.Calendar.MINUTE)
        )
    }

    fun formatEventDateTimeRange(
        startMs: Long,
        endMs: Long,
        allDay: Boolean,
        showEndTime: Boolean = calShowEndTime,
        includeYear: Boolean = calShowYear
    ): String {
        val startCal = java.util.Calendar.getInstance().apply { timeInMillis = startMs }
        val dow = vnDayShortFromCal(startCal.get(java.util.Calendar.DAY_OF_WEEK))
        val dd = startCal.get(java.util.Calendar.DAY_OF_MONTH)
        val mm = startCal.get(java.util.Calendar.MONTH) + 1
        val yyyy = startCal.get(java.util.Calendar.YEAR)
        val dateStr = if (includeYear) {
            String.format(Locale.US, "%s %02d/%02d/%04d", dow, dd, mm, yyyy)
        } else {
            String.format(Locale.US, "%s %02d/%02d", dow, dd, mm)
        }
        if (allDay) return "$dateStr • Cả ngày"

        val startTime = String.format(
            Locale.US,
            "%02d:%02d",
            startCal.get(java.util.Calendar.HOUR_OF_DAY),
            startCal.get(java.util.Calendar.MINUTE)
        )
        if (!showEndTime || endMs <= startMs) return "$dateStr • $startTime"

        val endCal = java.util.Calendar.getInstance().apply { timeInMillis = endMs }
        val sameDay = startCal.get(java.util.Calendar.YEAR) == endCal.get(java.util.Calendar.YEAR) &&
            startCal.get(java.util.Calendar.DAY_OF_YEAR) == endCal.get(java.util.Calendar.DAY_OF_YEAR)
        val endTime = String.format(
            Locale.US,
            "%02d:%02d",
            endCal.get(java.util.Calendar.HOUR_OF_DAY),
            endCal.get(java.util.Calendar.MINUTE)
        )
        return if (sameDay) {
            "$dateStr • $startTime–$endTime"
        } else {
            val endDow = vnDayShortFromCal(endCal.get(java.util.Calendar.DAY_OF_WEEK))
            val endDate = String.format(
                Locale.US,
                "%s %02d/%02d",
                endDow,
                endCal.get(java.util.Calendar.DAY_OF_MONTH),
                endCal.get(java.util.Calendar.MONTH) + 1
            )
            "$dateStr $startTime → $endDate $endTime"
        }
    }

    /**
     * Parses user-entered Vietnamese date/time strings for notes:
     * - "25/12/2026 14:30"
     * - "25/12 14:30"
     * - "25/12/2026" or "25/12" (defaults to 09:00)
     * - "14:30" (defaults to today)
     * Returns epoch millis or 0L if blank/invalid.
     */
    fun parseVietnameseDateTime(input: String, nowMs: Long = System.currentTimeMillis()): Long {
        val raw = input.trim()
        if (raw.isBlank()) return 0L
        val cal = java.util.Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val full = Regex("^(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}))?\\s+(\\d{1,2}):(\\d{2})$").find(raw)
        if (full != null) {
            val d = full.groupValues[1].toIntOrNull() ?: return 0L
            val mo = full.groupValues[2].toIntOrNull() ?: return 0L
            val y = full.groupValues[3].toIntOrNull() ?: cal.get(java.util.Calendar.YEAR)
            val h = full.groupValues[4].toIntOrNull() ?: return 0L
            val m = full.groupValues[5].toIntOrNull() ?: return 0L
            if (d !in 1..31 || mo !in 1..12 || h !in 0..23 || m !in 0..59) return 0L
            cal.set(y, mo - 1, d, h, m, 0)
            return cal.timeInMillis
        }
        val dateOnly = Regex("^(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}))?$").find(raw)
        if (dateOnly != null) {
            val d = dateOnly.groupValues[1].toIntOrNull() ?: return 0L
            val mo = dateOnly.groupValues[2].toIntOrNull() ?: return 0L
            val y = dateOnly.groupValues[3].toIntOrNull() ?: cal.get(java.util.Calendar.YEAR)
            if (d !in 1..31 || mo !in 1..12) return 0L
            cal.set(y, mo - 1, d, 9, 0, 0)
            return cal.timeInMillis
        }
        val timeOnly = Regex("^(\\d{1,2}):(\\d{2})$").find(raw)
        if (timeOnly != null) {
            val h = timeOnly.groupValues[1].toIntOrNull() ?: return 0L
            val m = timeOnly.groupValues[2].toIntOrNull() ?: return 0L
            if (h !in 0..23 || m !in 0..59) return 0L
            cal.set(java.util.Calendar.HOUR_OF_DAY, h)
            cal.set(java.util.Calendar.MINUTE, m)
            return cal.timeInMillis
        }
        return 0L
    }

    private fun loadCalendarNotes() {
        val p = prefs ?: return
        calSyncEnabled = p.getBoolean("cal_sync_en", true)
        calDaysAhead = p.getInt("cal_days_ahead", 7).coerceIn(1, 60)
        calRemindLeadMin = p.getInt("cal_remind_lead", 15).coerceIn(0, 120)
        calNotesFilter = p.getString("cal_notes_filter", "all") ?: "all"
        calShowEndTime = p.getBoolean("cal_show_end", true)
        calShowYear = p.getBoolean("cal_show_year", false)
        calAutoPushSharedNote = p.getBoolean("cal_auto_push_shared", true)
        calNotesFolderUri = p.getString("cal_notes_folder_uri", "") ?: ""
        calLastSyncMs = p.getLong("cal_last_sync_ms", 0L)

        calSelectedIds.clear()
        val idsRaw = p.getString("cal_selected_ids", "") ?: ""
        idsRaw.split(",").mapNotNull { it.trim().toLongOrNull() }.forEach { calSelectedIds.add(it) }

        syncedCalendarEvents.clear()
        val evRaw = p.getString("cal_events_json", null)
        if (!evRaw.isNullOrBlank()) {
            try {
                val arr = JSONArray(evRaw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    syncedCalendarEvents.add(
                        SyncedCalendarEvent(
                            id = o.optString("id"),
                            calendarId = o.optLong("calId"),
                            calendarName = o.optString("calName", "Lịch máy"),
                            title = o.optString("title"),
                            startMs = o.optLong("startMs"),
                            endMs = o.optLong("endMs"),
                            allDay = o.optBoolean("allDay", false),
                            location = o.optString("loc", ""),
                            description = o.optString("desc", ""),
                            lastAlertedKey = o.optString("alerted", "")
                        )
                    )
                }
            } catch (_: Exception) {}
        }

        hubNotes.clear()
        val notesRaw = p.getString("hub_notes_json", null)
        if (!notesRaw.isNullOrBlank()) {
            try {
                val arr = JSONArray(notesRaw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    hubNotes.add(
                        HubNoteItem(
                            id = o.optString("id"),
                            title = o.optString("title"),
                            content = o.optString("content"),
                            category = o.optString("cat", "Chung"),
                            pinned = o.optBoolean("pinned", false),
                            done = o.optBoolean("done", false),
                            createdAtMs = o.optLong("createdAt", System.currentTimeMillis()),
                            updatedAtMs = o.optLong("updatedAt", System.currentTimeMillis()),
                            dueAtMs = o.optLong("dueAt", 0L),
                            source = o.optString("src", "hub")
                        )
                    )
                }
            } catch (_: Exception) {}
        }
    }

    private fun saveCalendarNotes() {
        val evArr = JSONArray()
        syncedCalendarEvents.toList().forEach { e ->
            evArr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("calId", e.calendarId)
                    .put("calName", e.calendarName)
                    .put("title", e.title)
                    .put("startMs", e.startMs)
                    .put("endMs", e.endMs)
                    .put("allDay", e.allDay)
                    .put("loc", e.location)
                    .put("desc", e.description)
                    .put("alerted", e.lastAlertedKey)
            )
        }
        val notesArr = JSONArray()
        hubNotes.toList().forEach { n ->
            notesArr.put(
                JSONObject()
                    .put("id", n.id)
                    .put("title", n.title)
                    .put("content", n.content)
                    .put("cat", n.category)
                    .put("pinned", n.pinned)
                    .put("done", n.done)
                    .put("createdAt", n.createdAtMs)
                    .put("updatedAt", n.updatedAtMs)
                    .put("dueAt", n.dueAtMs)
                    .put("src", n.source)
            )
        }
        prefs?.edit()
            ?.putBoolean("cal_sync_en", calSyncEnabled)
            ?.putInt("cal_days_ahead", calDaysAhead)
            ?.putInt("cal_remind_lead", calRemindLeadMin)
            ?.putString("cal_selected_ids", calSelectedIds.joinToString(","))
            ?.putString("cal_notes_filter", calNotesFilter)
            ?.putBoolean("cal_show_end", calShowEndTime)
            ?.putBoolean("cal_show_year", calShowYear)
            ?.putBoolean("cal_auto_push_shared", calAutoPushSharedNote)
            ?.putString("cal_notes_folder_uri", calNotesFolderUri)
            ?.putLong("cal_last_sync_ms", calLastSyncMs)
            ?.putString("cal_events_json", evArr.toString())
            ?.putString("hub_notes_json", notesArr.toString())
            ?.apply()
    }

    fun saveCalendarNotesPrefs(
        syncEnabled: Boolean = calSyncEnabled,
        daysAhead: Int = calDaysAhead,
        remindLeadMin: Int = calRemindLeadMin,
        selectedIds: Set<Long> = calSelectedIds,
        filter: String = calNotesFilter,
        showEndTime: Boolean = calShowEndTime,
        showYear: Boolean = calShowYear,
        autoPushShared: Boolean = calAutoPushSharedNote,
        folderUri: String = calNotesFolderUri
    ) {
        calSyncEnabled = syncEnabled
        calDaysAhead = daysAhead.coerceIn(1, 60)
        calRemindLeadMin = remindLeadMin.coerceIn(0, 120)
        if (selectedIds !== calSelectedIds) {
            calSelectedIds.clear()
            calSelectedIds.addAll(selectedIds)
        }
        calNotesFilter = filter
        calShowEndTime = showEndTime
        calShowYear = showYear
        calAutoPushSharedNote = autoPushShared
        calNotesFolderUri = folderUri
        calNotesIdx = 0
        saveCalendarNotes()
        notifyChanged()
    }

    fun updateSyncedCalendarEvents(events: List<SyncedCalendarEvent>, syncedAtMs: Long = System.currentTimeMillis()) {
        val prevAlerted = syncedCalendarEvents.associate { it.id to it.lastAlertedKey }
        syncedCalendarEvents.clear()
        events.sortedBy { it.startMs }.forEach { e ->
            e.lastAlertedKey = prevAlerted[e.id] ?: e.lastAlertedKey
            syncedCalendarEvents.add(e)
        }
        calLastSyncMs = syncedAtMs
        saveCalendarNotes()
        addLog("Dong bo lich may: ${syncedCalendarEvents.size} su kien ($calDaysAhead ngay)")
        notifyChanged()
    }

    fun mergeFolderNotes(folderNotes: List<HubNoteItem>) {
        val existingPinDone = hubNotes.filter { it.source == "folder" }.associate { it.id to (it.pinned to it.done) }
        hubNotes.removeAll { it.source == "folder" }
        folderNotes.forEach { n ->
            val prev = existingPinDone[n.id]
            if (prev != null) {
                n.pinned = prev.first
                if (prev.second) n.done = true
            }
            hubNotes.add(n)
        }
        sortNotesInPlace()
        saveCalendarNotes()
        addLog("Dong bo thu muc ghi chu: ${folderNotes.size} file")
        notifyChanged()
    }

    fun addOrUpdateNote(
        title: String,
        content: String,
        category: String = "Chung",
        pinned: Boolean = false,
        dueAtMs: Long = 0L,
        source: String = "hub",
        editId: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): HubNoteItem {
        val cleanTitle = title.trim().ifBlank { content.trim().lines().firstOrNull()?.take(48) ?: "Ghi chú" }.take(64)
        val cleanContent = content.trim().take(500)
        val cleanCat = category.trim().ifBlank { "Chung" }.take(20)
        val existing = editId?.let { id -> hubNotes.find { it.id == id } }
        val note = if (existing != null) {
            existing.title = cleanTitle
            existing.content = cleanContent
            existing.category = cleanCat
            existing.pinned = pinned
            existing.dueAtMs = dueAtMs
            existing.updatedAtMs = nowMs
            existing
        } else {
            HubNoteItem(
                id = "note_${nowMs}_${Random.nextInt(100, 999)}",
                title = cleanTitle,
                content = cleanContent,
                category = cleanCat,
                pinned = pinned,
                done = false,
                createdAtMs = nowMs,
                updatedAtMs = nowMs,
                dueAtMs = dueAtMs,
                source = source
            ).also { hubNotes.add(0, it) }
        }
        sortNotesInPlace()
        saveCalendarNotes()
        notifyChanged()
        return note
    }

    fun importSharedNote(title: String, content: String, source: String = "share", nowMs: Long = System.currentTimeMillis()): HubNoteItem {
        val note = addOrUpdateNote(
            title = title,
            content = content,
            category = "Chia sẻ",
            pinned = true,
            dueAtMs = 0L,
            source = source,
            nowMs = nowMs
        )
        addLog("Nhan ghi chu chia se: ${note.title}")
        if (calAutoPushSharedNote) {
            val dt = formatFullDateTime(note.updatedAtMs)
            pushWatchAlert(
                "📝 ${note.title}",
                "🕒 $dt\n${note.content.ifBlank { note.title }}",
                "high",
                "memo"
            )
        }
        return note
    }

    fun toggleNotePin(id: String) {
        val n = hubNotes.find { it.id == id } ?: return
        n.pinned = !n.pinned
        n.updatedAtMs = System.currentTimeMillis()
        sortNotesInPlace()
        saveCalendarNotes()
        notifyChanged()
    }

    fun toggleNoteDone(id: String) {
        val n = hubNotes.find { it.id == id } ?: return
        n.done = !n.done
        n.updatedAtMs = System.currentTimeMillis()
        sortNotesInPlace()
        saveCalendarNotes()
        notifyChanged()
    }

    fun deleteNote(id: String) {
        hubNotes.removeAll { it.id == id }
        saveCalendarNotes()
        notifyChanged()
    }

    private fun sortNotesInPlace() {
        hubNotes.sortWith(
            compareBy<HubNoteItem> { it.done }
                .thenByDescending { it.pinned }
                .thenBy { if (it.dueAtMs > 0L) it.dueAtMs else Long.MAX_VALUE }
                .thenByDescending { it.updatedAtMs }
        )
    }

    fun getCombinedAgendaItems(): List<AgendaDisplayItem> {
        val out = mutableListOf<AgendaDisplayItem>()
        if (calNotesFilter == "all" || calNotesFilter == "calendar") {
            syncedCalendarEvents.toList().forEach { ev ->
                val range = formatEventDateTimeRange(ev.startMs, ev.endMs, ev.allDay)
                val compact = if (ev.allDay) {
                    val cal = java.util.Calendar.getInstance().apply { timeInMillis = ev.startMs }
                    String.format(Locale.US, "%02d/%02d CaNgay", cal.get(java.util.Calendar.DAY_OF_MONTH), cal.get(java.util.Calendar.MONTH) + 1)
                } else {
                    formatCompactDateTime(ev.startMs)
                }
                val details = buildString {
                    if (ev.location.isNotBlank()) append("📍 ${ev.location}")
                    if (ev.description.isNotBlank()) {
                        if (isNotEmpty()) append("\n")
                        append(ev.description)
                    }
                    if (isEmpty()) append("Lịch: ${ev.calendarName}")
                }
                out.add(
                    AgendaDisplayItem(
                        isEvent = true,
                        id = ev.id,
                        headerDateTime = range,
                        compactDateTime = compact,
                        title = ev.title,
                        body = details,
                        badge = ev.calendarName
                    )
                )
            }
        }
        if (calNotesFilter == "all" || calNotesFilter == "notes" || calNotesFilter == "pinned") {
            hubNotes.toList()
                .filter { calNotesFilter != "pinned" || it.pinned }
                .forEach { n ->
                    val headerDt = if (n.dueAtMs > 0L) {
                        "Hạn: ${formatFullDateTime(n.dueAtMs)}"
                    } else {
                        "Lưu: ${formatFullDateTime(n.updatedAtMs)}"
                    }
                    val compactDt = if (n.dueAtMs > 0L) formatCompactDateTime(n.dueAtMs) else formatCompactDateTime(n.updatedAtMs)
                    out.add(
                        AgendaDisplayItem(
                            isEvent = false,
                            id = n.id,
                            headerDateTime = headerDt,
                            compactDateTime = compactDt,
                            title = if (n.done) "✓ ${n.title}" else n.title,
                            body = n.content.ifBlank { n.title },
                            badge = n.category,
                            done = n.done,
                            pinned = n.pinned
                        )
                    )
                }
        }
        return out
    }

    fun pushAgendaItemToWatch(item: AgendaDisplayItem) {
        val icon = if (item.isEvent) "📅" else "📝"
        val tag = if (item.isEvent) "calendar" else "memo"
        pushWatchAlert(
            "$icon ${item.title}",
            "🕒 ${item.headerDateTime} (${item.badge})\n${item.body}",
            "high",
            tag
        )
        addLog("Day len dong ho: ${item.compactDateTime} ${item.title}")
    }

    private fun handleCalendarNotes(btn: String) {
        val items = getCombinedAgendaItems()
        if (items.isEmpty()) {
            pushWatchAlert("📅 Lịch & Ghi chú trống", "Mở Redmi Watch Hub để đồng bộ Lịch điện thoại hoặc thêm Ghi chú.", "default", "calendar")
            return
        }
        calNotesIdx = calNotesIdx.coerceIn(0, items.lastIndex)
        when (btn) {
            "prev" -> {
                calNotesIdx = (calNotesIdx - 1 + items.size) % items.size
                notifyChanged()
            }
            "next" -> {
                calNotesIdx = (calNotesIdx + 1) % items.size
                notifyChanged()
            }
            "center" -> {
                pushAgendaItemToWatch(items[calNotesIdx])
                notifyChanged()
            }
        }
    }

    private fun getCalendarNotesDisplay(): WatchDisplay {
        val items = getCombinedAgendaItems()
        if (items.isEmpty()) {
            return WatchDisplay(
                "Chua co Lich / Ghi chu",
                "Mo app bam Dong bo Lich may",
                "LICH & NOTE"
            )
        }
        val idx = calNotesIdx.coerceIn(0, items.lastIndex)
        val item = items[idx]
        val prefix = if (item.isEvent) "L" else "N"
        return WatchDisplay(
            toWatchText("[$prefix ${idx + 1}/${items.size}] ${item.compactDateTime} ${item.title}").take(54),
            toWatchText("${item.headerDateTime} | ||DocNtfy").take(54),
            if (item.isEvent) "LICH MAY" else "GHI CHU"
        )
    }

    fun checkCalendarReminders(nowMs: Long = System.currentTimeMillis()): Int {
        if (!calSyncEnabled || calRemindLeadMin <= 0) return 0
        val leadMs = calRemindLeadMin * 60_000L
        var fired = 0
        var dirty = false
        for (ev in syncedCalendarEvents.toList()) {
            if (ev.allDay) continue
            val delta = ev.startMs - nowMs
            val key = "${ev.id}_${ev.startMs}"
            if (delta in 0L..leadMs && ev.lastAlertedKey != key && alertedCalendarKeys.add(key)) {
                ev.lastAlertedKey = key
                dirty = true
                fired++
                val minsLeft = max(1, (delta / 60_000L).toInt())
                val range = formatEventDateTimeRange(ev.startMs, ev.endMs, ev.allDay)
                val locTxt = if (ev.location.isNotBlank()) "\n📍 ${ev.location}" else ""
                pushWatchAlert(
                    "📅 Còn ${minsLeft}p: ${ev.title}",
                    "🕒 $range (${ev.calendarName})$locTxt",
                    "high",
                    "calendar"
                )
                addLog("Nhac lich ($minsLeft phut): ${ev.title} [$range]")
            }
        }
        // Also check Notes that have a specific dueAtMs date & time!
        for (n in hubNotes.toList()) {
            if (n.done || n.dueAtMs <= 0L) continue
            val delta = n.dueAtMs - nowMs
            val key = "note_${n.id}_${n.dueAtMs}"
            if (delta in 0L..leadMs && alertedCalendarKeys.add(key)) {
                fired++
                val minsLeft = max(1, (delta / 60_000L).toInt())
                val dt = formatFullDateTime(n.dueAtMs)
                pushWatchAlert(
                    "📝 Nhắc ghi chú (${minsLeft}p): ${n.title}",
                    "🕒 Hạn: $dt\n${n.content.ifBlank { n.title }}",
                    "high",
                    "memo"
                )
                addLog("Nhac ghi chu: ${n.title} [$dt]")
            }
        }
        if (dirty) saveCalendarNotes()
        return fired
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

    private fun httpPostJson(urlStr: String, body: JSONObject, readTimeoutMs: Int = 10_000): JSONObject? {
        return try {
            val conn = URL(urlStr).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 8_000
            conn.readTimeout = readTimeoutMs
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
            val text = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            conn.disconnect()
            if (text.isNotBlank()) JSONObject(text) else null
        } catch (e: Exception) {
            addLog("HTTP POST err: ${e.message}")
            null
        }
    }
}
