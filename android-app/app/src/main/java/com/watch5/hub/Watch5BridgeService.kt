package com.watch5.hub

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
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

    private val gpsListener = LocationListener { loc ->
        val delta = lastLocation?.distanceTo(loc) ?: 0f
        lastLocation = loc
        WatchHubEngine.updateLocation(loc.latitude, loc.longitude, loc.speed, delta)
    }

    private val engineListener: () -> Unit = {
        mainHandler.post {
            syncGpsState()
            pushMetadataAndNotification()
        }
    }

    override fun onCreate() {
        super.onCreate()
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

        startForeground(NOTIF_ID, buildMediaNotification(WatchHubEngine.getDisplay()))
        pushMetadataAndNotification()
        startOneSecondTicker()
        startSseLoop()
        WatchHubEngine.addLog("Foreground MediaSession Service da khoi chay!")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RECONNECT_SSE) {
            startSseLoop()
        }
        MediaButtonReceiver.handleIntent(mediaSession, intent)
        return START_STICKY
    }

    private fun setupMediaSession() {
        mediaSession = MediaSessionCompat(this, "Watch5SuperHubSession").apply {
            setFlags(
                MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
            )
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
        val keyCode = when (btn) {
            "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        try {
            val am = getSystemService(AUDIO_SERVICE) as AudioManager
            // Temporarily deactivate our MediaSession so Android routes the key to Spotify / YouTube Music / Zing MP3
            if (::mediaSession.isInitialized) mediaSession.isActive = false
            val now = SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            am.dispatchMediaKeyEvent(KeyEvent(now, now + 20, KeyEvent.ACTION_UP, keyCode, 0))
            mainHandler.postDelayed({
                if (WatchHubEngine.isServiceRunning && ::mediaSession.isInitialized) {
                    mediaSession.isActive = true
                    pushMetadataAndNotification()
                }
            }, 300L)
        } catch (e: Exception) {
            WatchHubEngine.addLog("Loi dieu khien nhac DT: ${e.message}")
        }
    }

    private fun dispatchHardwareButton(btn: String, src: String) {
        val now = System.currentTimeMillis()
        if (now - lastHardwareBtnAt < 220L) return
        lastHardwareBtnAt = now
        WatchHubEngine.handleButton(btn, src)
    }

    // Brief PAUSED -> PLAYING transition keeps Redmi Watch 5 Active & Gadgetbridge/Mi Fitness 100% synced
    private fun pulsePlaybackState() {
        mediaSession.setPlaybackState(buildPlaybackState(PlaybackStateCompat.STATE_PAUSED))
        mainHandler.postDelayed({
            if (WatchHubEngine.isServiceRunning) {
                mediaSession.setPlaybackState(buildPlaybackState(PlaybackStateCompat.STATE_PLAYING))
                pushMetadataAndNotification()
            }
        }, 180L)
    }

    private fun buildPlaybackState(state: Int): PlaybackStateCompat {
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_STOP
        return PlaybackStateCompat.Builder()
            .setActions(actions)
            .setState(state, 1000L, 1.0f)
            .build()
    }

    // Ultra-tiny inaudible 1-LSB PCM AudioTrack anchors Android's active MediaSession focus with screen OFF
    private fun startSilentAudioAnchor() {
        try {
            val sampleRate = 8000
            val frames = sampleRate * 4 // 4 seconds loop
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

    private fun pushMetadataAndNotification() {
        if (!::mediaSession.isInitialized) return
        val disp = WatchHubEngine.getDisplay()
        syncNonce = (syncNonce + 1) % 2
        val artist = if (syncNonce == 1) "${disp.artist} " else disp.artist

        val metadata = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, disp.title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "Watch5 Super Hub")
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, 60_000L)
            .build()

        mediaSession.setMetadata(metadata)
        mediaSession.setPlaybackState(buildPlaybackState(PlaybackStateCompat.STATE_PLAYING))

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
        } catch (_: Exception) {
            // ignore if POST_NOTIFICATIONS not granted
        }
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
            while (isActive) {
                val baseUrl = WatchHubEngine.pcUrl
                if (!baseUrl.startsWith("http")) {
                    WatchHubEngine.pcConnected = false
                    WatchHubEngine.notifyChanged()
                    delay(5000L)
                    continue
                }
                var conn: HttpURLConnection? = null
                try {
                    conn = URL("$baseUrl/api/events").openConnection() as HttpURLConnection
                    conn.connectTimeout = 4000
                    conn.readTimeout = 30_000
                    conn.setRequestProperty("Accept", "text/event-stream")
                    BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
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
                } finally {
                    conn?.disconnect()
                }
                delay(4000L)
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
                    // Seed last known location immediately for instant Navigation routing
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
