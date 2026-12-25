package com.watch5.hub

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class Watch5BridgeService : Service() {

    companion object {
        const val CHANNEL_MEDIA = "watch5_media_bridge"
        const val CHANNEL_ALERTS = "watch5_alerts"
        const val NOTIF_ID = 5001
        const val ACTION_START = "com.watch5.hub.ACTION_START"
        const val ACTION_STOP = "com.watch5.hub.ACTION_STOP"
        const val ACTION_RECONNECT_SSE = "com.watch5.hub.ACTION_RECONNECT_SSE"
        @Volatile var instance: Watch5BridgeService? = null

        fun onListenerConnected() {
            instance?.let { svc ->
                svc.mainHandler.post { svc.setupMediaControllerCallback() }
            }
        }

        fun onListenerDisconnected() {
            instance?.let { svc ->
                svc.mainHandler.post { svc.teardownMediaControllerCallback() }
            }
        }
    }

    private var activeController: MediaController? = null
    private var mediaControllerCallback: MediaController.Callback? = null
    private var sessionsChangedListener: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private var lastPushedDisplay: WatchDisplay? = null

    private fun attachController(controller: MediaController) {
        teardownControllerOnly()
        val mc = MediaController(this, controller.sessionToken)
        val cb = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) {
                val playing = state?.state == PlaybackState.STATE_PLAYING
                val md = mc.metadata
                val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: WatchHubEngine.musicTitle
                val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: WatchHubEngine.musicArtist
                WatchHubEngine.onMusicMetadataUpdate(title, artist, playing)
            }

            override fun onMetadataChanged(metadata: MediaMetadata?) {
                val playing = mc.playbackState?.state == PlaybackState.STATE_PLAYING
                val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
                val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
                if (title.isNotBlank()) {
                    WatchHubEngine.onMusicMetadataUpdate(title, artist, playing)
                }
            }
        }
        mc.registerCallback(cb, mainHandler)
        activeController = mc
        mediaControllerCallback = cb

        val md = mc.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
        val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
        val playing = mc.playbackState?.state == PlaybackState.STATE_PLAYING
        if (title.isNotBlank()) WatchHubEngine.onMusicMetadataUpdate(title, artist, playing)
        WatchHubEngine.addLog("MediaController callback dang ky: ${controller.packageName}")
    }

    private fun setupMediaControllerCallback() {
        try {
            val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
            val component = ComponentName(this, MusicNotificationListener::class.java)

            if (sessionsChangedListener == null) {
                val listener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
                    val target = controllers?.firstOrNull { it.packageName != packageName }
                    if (target != null && target.sessionToken != activeController?.sessionToken) {
                        attachController(target)
                    }
                }
                msm.addOnActiveSessionsChangedListener(listener, component, mainHandler)
                sessionsChangedListener = listener
            }

            val sessions = msm.getActiveSessions(component)
            val controller = sessions.firstOrNull { it.packageName != packageName } ?: return
            if (controller.sessionToken != activeController?.sessionToken) {
                attachController(controller)
            }
        } catch (_: SecurityException) {
            // Notification Listener not granted yet; service still runs normally for all non-MUSIC_PASS modes
        } catch (e: Exception) {
            WatchHubEngine.addLog("Loi dang ky MediaController: ${e.message}")
        }
    }

    private fun teardownControllerOnly() {
        try {
            val cb = mediaControllerCallback
            if (cb != null) activeController?.unregisterCallback(cb)
        } catch (_: Exception) {}
        activeController = null
        mediaControllerCallback = null
    }

    private fun teardownMediaControllerCallback() {
        teardownControllerOnly()
        try {
            val l = sessionsChangedListener
            if (l != null) {
                val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
                msm?.removeOnActiveSessionsChangedListener(l)
            }
        } catch (_: Exception) {}
        sessionsChangedListener = null
    }

    private lateinit var mediaSession: MediaSessionCompat
    private var silentTrack: AudioTrack? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var sseJob: Job? = null
    private var lastHardwareBtnAt = 0L
    private var syncNonce = 0
    private var alertNotifSeq = 6000
    private var gpsListening = false
    private var lastLocation: Location? = null
    private var batteryReceiverRegistered = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val pct = if (level >= 0) (level * 100) / scale else -1
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            WatchHubEngine.onPhoneBatteryUpdate(pct, charging)
        }
    }

    private val gpsListener = LocationListener { loc ->
        val delta = lastLocation?.distanceTo(loc) ?: 0f
        lastLocation = loc
        WatchHubEngine.updateLocation(loc.latitude, loc.longitude, loc.speed, delta)
    }

    private val syncRunnable = Runnable {
        if (!WatchHubEngine.isServiceRunning) return@Runnable
        syncGpsState()
        pushMetadataAndNotification(force = false)
    }

    private val engineListener: () -> Unit = {
        mainHandler.removeCallbacks(syncRunnable)
        mainHandler.post(syncRunnable)
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        WatchHubEngine.init(this)
        createNotificationChannels()
        setupMediaSession()
        startSilentAudioAnchor()

        WatchHubEngine.isServiceRunning = true
        WatchHubEngine.addListener(engineListener)
        WatchHubEngine.onWatchNotificationRequest = { title, body ->
            postAlertNotification(title, body)
        }
        WatchHubEngine.onMusicPassthroughRequest = { btn ->
            mainHandler.post { dispatchPhoneMusicKey(btn) }
        }

        val notif = buildMediaNotification(WatchHubEngine.getDisplay())
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else 0
        ServiceCompat.startForeground(this, NOTIF_ID, notif, fgType)
        pushMetadataAndNotification(force = true)

        try {
            ContextCompat.registerReceiver(
                this,
                batteryReceiver,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            batteryReceiverRegistered = true
        } catch (_: Exception) {}

        startOneSecondTicker()
        startSseLoop()
        MusicNotificationListener.ensureBound(this)
        WatchHubEngine.addLog("Foreground MediaSession Service da khoi chay!")

        mainHandler.post { setupMediaControllerCallback() }
        mainHandler.postDelayed({ setupMediaControllerCallback() }, 2500L)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RECONNECT_SSE) {
            startSseLoop()
        }
        if (intent?.action == Intent.ACTION_MEDIA_BUTTON) {
            MediaButtonReceiver.handleIntent(mediaSession, intent)
        }
        return START_STICKY
    }

    private fun setupMediaSession() {
        mediaSession = MediaSessionCompat(this, "Watch5SuperHubSession").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onMediaButtonEvent(mediaButtonEvent: Intent?): Boolean {
                    val event: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        mediaButtonEvent?.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        mediaButtonEvent?.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    }
                    if (event != null && event.action == KeyEvent.ACTION_DOWN) {
                        when (event.keyCode) {
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                                dispatchHardwareButton("prev", "KeyEvent.PREV")
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                                dispatchHardwareButton("next", "KeyEvent.NEXT")
                                return true
                            }
                            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                            KeyEvent.KEYCODE_MEDIA_PLAY,
                            KeyEvent.KEYCODE_MEDIA_PAUSE,
                            KeyEvent.KEYCODE_HEADSETHOOK -> {
                                dispatchHardwareButton("center", "KeyEvent.CENTER")
                                pulsePlaybackState()
                                return true
                            }
                        }
                    }
                    return super.onMediaButtonEvent(mediaButtonEvent)
                }

                override fun onSkipToPrevious() {
                    dispatchHardwareButton("prev", "Callback.Prev")
                }

                override fun onSkipToNext() {
                    dispatchHardwareButton("next", "Callback.Next")
                }

                override fun onPause() {
                    dispatchHardwareButton("center", "Callback.Pause")
                    pulsePlaybackState()
                }

                override fun onPlay() {
                    dispatchHardwareButton("center", "Callback.Play")
                    pulsePlaybackState()
                }

                override fun onStop() {
                    dispatchHardwareButton("center", "Callback.Stop")
                    pulsePlaybackState()
                }
            })
            setPlaybackState(buildPlaybackState(PlaybackStateCompat.STATE_PLAYING))
            isActive = true
        }
    }

    private fun dispatchPhoneMusicKey(btn: String) {
        try {
            val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager ?: return
            val component = ComponentName(this, MusicNotificationListener::class.java)
            val sessions = msm.getActiveSessions(component)
            val controller = sessions.firstOrNull { it.packageName != packageName }
            if (controller == null) {
                WatchHubEngine.musicLastAction = "Chưa có nhạc đang phát — mở app nhạc trước"
                WatchHubEngine.addLog("Khong co MediaSession nao dang hoat dong")
                WatchHubEngine.pushWatchAlert("🎵 Chưa có nhạc đang phát", "Mở Spotify / YouTube Music / Zing MP3 trước rồi thử lại.", "default", "warning")
                WatchHubEngine.notifyChanged()
                return
            }
            val tc = controller.transportControls
            val stateBefore = controller.playbackState?.state
            when (btn) {
                "prev" -> tc.skipToPrevious()
                "next" -> tc.skipToNext()
                else -> {
                    if (stateBefore == PlaybackState.STATE_PLAYING) tc.pause() else tc.play()
                }
            }
            mainHandler.postDelayed({
                try {
                    val mc = MediaController(this, controller.sessionToken)
                    val stateAfter = mc.playbackState?.state
                    val md = mc.metadata
                    val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: ""
                    val artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: ""
                    val isPlaying = stateAfter == PlaybackState.STATE_PLAYING
                    WatchHubEngine.onMusicMetadataUpdate(title, artist, isPlaying)
                    WatchHubEngine.musicLastAction = when (btn) {
                        "prev" -> "Đã chuyển bài trước${if (title.isNotBlank()) ": $title" else ""}"
                        "next" -> "Đã chuyển bài tiếp${if (title.isNotBlank()) ": $title" else ""}"
                        else -> if (isPlaying) "Đang phát${if (title.isNotBlank()) ": $title" else ""}" else "Đã tạm dừng${if (title.isNotBlank()) ": $title" else ""}"
                    }
                    WatchHubEngine.addLog("MediaController: $btn -> ${controller.packageName} -> $stateAfter")
                    WatchHubEngine.notifyChanged()
                } catch (e: Exception) {
                    WatchHubEngine.musicLastAction = when (btn) {
                        "prev" -> "Đã chuyển bài trước"
                        "next" -> "Đã chuyển bài tiếp"
                        else -> if (stateBefore == PlaybackState.STATE_PLAYING) "Đã tạm dừng" else "Đã phát"
                    }
                    WatchHubEngine.addLog("Loi kiem tra trang thai nhac sau lenh: ${e.message}")
                    WatchHubEngine.notifyChanged()
                }
            }, 400L)
        } catch (_: SecurityException) {
            WatchHubEngine.musicLastAction = "Cần cấp quyền Truy cập thông báo (Cài đặt → Cấp quyền đầy đủ)"
            WatchHubEngine.addLog("Thieu quyen NotificationListener khi dieu khien nhac")
            WatchHubEngine.notifyChanged()
        } catch (e: Exception) {
            WatchHubEngine.addLog("Loi dieu khien nhac DT: ${e.message}")
        }
    }

    private val resumePlayingRunnable = Runnable {
        if (WatchHubEngine.isServiceRunning && ::mediaSession.isInitialized) {
            val cur = WatchHubEngine.getDisplay()
            mediaSession.setPlaybackState(buildPlaybackState(PlaybackStateCompat.STATE_PLAYING, cur.progressCurrentMs))
            pushMetadataAndNotification(force = true)
        }
    }

    private fun dispatchHardwareButton(btn: String, src: String) {
        val now = System.currentTimeMillis()
        val minGap = if (btn == "center") 150L else 200L
        if (now - lastHardwareBtnAt < minGap) return
        lastHardwareBtnAt = now
        WatchHubEngine.handleButton(btn, src)
    }

    private fun pulsePlaybackState() {
        val disp = WatchHubEngine.getDisplay()
        mainHandler.removeCallbacks(resumePlayingRunnable)
        mediaSession.setPlaybackState(buildPlaybackState(PlaybackStateCompat.STATE_PAUSED, disp.progressCurrentMs))
        mainHandler.postDelayed(resumePlayingRunnable, 220L)
    }

    private fun buildPlaybackState(state: Int, positionMs: Long = 1000L): PlaybackStateCompat {
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_STOP
        return PlaybackStateCompat.Builder()
            .setActions(actions)
            .setState(state, positionMs.coerceAtLeast(0L), 0f)
            .build()
    }

    private fun startSilentAudioAnchor() {
        try {
            val sampleRate = 8000
            val frames = sampleRate * 4
            val pcm = ShortArray(frames) { i -> if (i % 2 == 0) 1 else -1 }
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(pcm, 0, pcm.size)
            track.setLoopPoints(0, frames, -1)
            track.setVolume(0.0001f)
            track.play()
            silentTrack = track
        } catch (e: Exception) {
            WatchHubEngine.addLog("Audio anchor note: ${e.message}")
        }
    }

    private fun pushMetadataAndNotification(force: Boolean = false) {
        if (!::mediaSession.isInitialized) return
        val disp = WatchHubEngine.getDisplay()
        if (!force && disp == lastPushedDisplay) return
        lastPushedDisplay = disp

        syncNonce = (syncNonce + 1) % 2
        val artist = if (syncNonce == 1) "${disp.artist} " else disp.artist

        val metadata = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, disp.title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "Redmi Watch Hub")
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, disp.progressTotalMs.coerceAtLeast(1000L))
            .build()

        mediaSession.setMetadata(metadata)
        mediaSession.setPlaybackState(buildPlaybackState(PlaybackStateCompat.STATE_PLAYING, disp.progressCurrentMs))

        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildMediaNotification(disp))
    }

    private fun buildMediaNotification(disp: WatchDisplay): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val prevIntent = MediaButtonReceiver.buildMediaButtonPendingIntent(this, PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS)
        val playPauseIntent = MediaButtonReceiver.buildMediaButtonPendingIntent(this, PlaybackStateCompat.ACTION_PLAY_PAUSE)
        val nextIntent = MediaButtonReceiver.buildMediaButtonPendingIntent(this, PlaybackStateCompat.ACTION_SKIP_TO_NEXT)

        return NotificationCompat.Builder(this, CHANNEL_MEDIA)
            .setSmallIcon(R.drawable.ic_watch_notif)
            .setContentTitle(disp.title)
            .setContentText(disp.artist)
            .setSubText(disp.modeTag)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Prev", prevIntent)
            .addAction(android.R.drawable.ic_media_pause, "Select", playPauseIntent)
            .addAction(android.R.drawable.ic_media_next, "Next", nextIntent)
            .setStyle(
                MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    private fun postAlertNotification(title: String, body: String) {
        try {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val n = NotificationCompat.Builder(this, CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_watch_notif)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            nm.notify(++alertNotifSeq, n)
        } catch (_: Exception) {}
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val mediaCh = NotificationChannel(CHANNEL_MEDIA, "Watch5 MediaSession Bridge", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Giu ket noi MediaSession 2 chieu voi Redmi Watch 5 Active"
            setShowBadge(false)
        }
        val alertCh = NotificationChannel(CHANNEL_ALERTS, "Watch5 Alerts & AI Approval", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Thong bao Pomodoro, Gym va Duyet lenh AI tu PC"
        }
        nm.createNotificationChannel(mediaCh)
        nm.createNotificationChannel(alertCh)
    }

    private fun startOneSecondTicker() {
        serviceScope.launch {
            while (isActive) {
                delay(1000L)
                WatchHubEngine.onOneSecondTick()
            }
        }
    }

    private fun startSseLoop() {
        sseJob?.cancel()
        sseJob = serviceScope.launch {
            var retryDelayMs = 4000L
            while (isActive) {
                val baseUrl = WatchHubEngine.pcUrl.trim().trimEnd('/')
                if (!baseUrl.startsWith("http://") && !baseUrl.startsWith("https://")) {
                    if (WatchHubEngine.pcConnected) {
                        WatchHubEngine.pcConnected = false
                        WatchHubEngine.notifyChanged()
                    }
                    delay(10_000L)
                    continue
                }
                var conn: HttpURLConnection? = null
                try {
                    conn = URL("$baseUrl/api/events").openConnection() as HttpURLConnection
                    conn.connectTimeout = 4000
                    conn.readTimeout = 30_000
                    conn.setRequestProperty("Accept", "text/event-stream")
                    BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                        retryDelayMs = 4000L
                        var currentEvent = "message"
                        while (isActive) {
                            val line = reader.readLine() ?: break
                            if (line.startsWith("event:")) {
                                currentEvent = line.removePrefix("event:").trim()
                            } else if (line.startsWith("data:")) {
                                val data = line.removePrefix("data:").trim()
                                WatchHubEngine.onSseEvent(currentEvent, data)
                            }
                        }
                    }
                } catch (_: Exception) {
                    if (WatchHubEngine.pcConnected) {
                        WatchHubEngine.pcConnected = false
                        WatchHubEngine.notifyChanged()
                    }
                    retryDelayMs = (retryDelayMs * 2).coerceAtMost(30_000L)
                } finally {
                    conn?.disconnect()
                }
                delay(retryDelayMs)
            }
        }
    }

    private fun syncGpsState() {
        val wantGps = (WatchHubEngine.mode == WatchMode.GPS_SPEED && WatchHubEngine.gpsActive) || WatchHubEngine.navActive
        val lm = getSystemService(LOCATION_SERVICE) as? LocationManager ?: return
        if (wantGps && !gpsListening) {
            val hasPerm = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (hasPerm) {
                try {
                    val known = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                        ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
                    if (known != null) {
                        lastLocation = known
                        WatchHubEngine.updateLocation(known.latitude, known.longitude, known.speed, 0f)
                    }
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1200L, 1f, gpsListener, Looper.getMainLooper())
                    if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                        lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 4000L, 5f, gpsListener, Looper.getMainLooper())
                    }
                    gpsListening = true
                    WatchHubEngine.addLog("GPS/Navigation da bat!")
                } catch (e: Exception) {
                    WatchHubEngine.addLog("Loi bat GPS: ${e.message}")
                }
            }
        } else if (!wantGps && gpsListening) {
            try { lm.removeUpdates(gpsListener) } catch (_: Exception) {}
            gpsListening = false
            lastLocation = null
        }
    }

    override fun onDestroy() {
        instance = null
        mainHandler.removeCallbacksAndMessages(null)
        teardownMediaControllerCallback()
        try {
            if (batteryReceiverRegistered) {
                unregisterReceiver(batteryReceiver)
                batteryReceiverRegistered = false
            }
        } catch (_: Exception) {}
        try {
            if (gpsListening) {
                (getSystemService(LOCATION_SERVICE) as? LocationManager)?.removeUpdates(gpsListener)
                gpsListening = false
            }
        } catch (_: Exception) {}
        WatchHubEngine.isServiceRunning = false
        WatchHubEngine.removeListener(engineListener)
        WatchHubEngine.onWatchNotificationRequest = null
        WatchHubEngine.onMusicPassthroughRequest = null
        serviceScope.cancel()
        try {
            silentTrack?.stop()
            silentTrack?.release()
        } catch (_: Exception) {}
        try {
            mediaSession.isActive = false
            mediaSession.release()
        } catch (_: Exception) {}
        WatchHubEngine.notifyChanged()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
