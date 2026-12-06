package com.opentune.ui.player

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.opentune.R
import com.opentune.data.lyrics.Lyrics
import com.opentune.data.lyrics.LyricsRepository
import com.opentune.data.lyrics.activeIndex
import com.opentune.playback.PlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground draggable overlay bubble displaying live synchronized lyrics
 * or current track info over other apps with quick play/pause controls.
 */
class FloatingLyricsService : Service() {

    private var windowManager: WindowManager? = null
    private var floatView: View? = null
    private var params: WindowManager.LayoutParams? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var boundPlayer: Player? = null
    private var loadedMediaId: String? = null
    private var loadedLyrics: Lyrics? = null
    private var lyricsJob: Job? = null

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updatePlayPauseButton(isPlaying)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            fetchLyricsFor(mediaItem)
            updateDisplay()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        active = true
        _activeFlow.value = true

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        promoteToForeground()

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        floatView = LayoutInflater.from(this).inflate(R.layout.floating_lyrics_bubble, null)

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 100
            y = 200
        }

        setupDragAndControls()
        windowManager?.addView(floatView, params)

        scope.launch {
            PlaybackService.activePlayerFlow.collectLatest { player ->
                boundPlayer?.removeListener(playerListener)
                boundPlayer = player
                player?.addListener(playerListener)
                fetchLyricsFor(player?.currentMediaItem)
                updateDisplay()
                updatePlayPauseButton(player?.isPlaying == true)
            }
        }

        // Fast sync tick for smooth line transitions while playing
        scope.launch {
            while (isActive) {
                val player = boundPlayer ?: PlaybackService.activePlayer
                updateDisplay(player)
                updatePlayPauseButton(player?.isPlaying == true)
                delay(if (player?.isPlaying == true) 250L else 800L)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun promoteToForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Floating Lyrics", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "Keeps the floating lyrics overlay active over other apps"
                        setShowBadge(false)
                        setSound(null, null)
                    }
                )
            }
        }
        val stopIntent = Intent(this, FloatingLyricsService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(com.opentune.core.R.drawable.ic_stat_opentune)
            .setContentTitle("OpenBlast Floating Lyrics")
            .setContentText("Showing synchronized lyrics over other apps")
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, "Close", stopPending)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun fetchLyricsFor(item: MediaItem?) {
        val id = item?.mediaId?.takeIf { it.isNotBlank() }
        if (id == null) {
            loadedMediaId = null
            loadedLyrics = null
            lyricsJob?.cancel()
            return
        }
        if (id == loadedMediaId) return
        loadedMediaId = id
        loadedLyrics = null
        lyricsJob?.cancel()
        val title = item.mediaMetadata.title?.toString().orEmpty()
        val artist = item.mediaMetadata.artist?.toString().orEmpty()
        val durationMs = (boundPlayer ?: PlaybackService.activePlayer)?.duration?.takeIf { it > 0L } ?: 0L
        lyricsJob = scope.launch {
            loadedLyrics = runCatching {
                LyricsRepository.lyricsFor(id, title, artist, durationMs)
            }.getOrNull()
            updateDisplay()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDragAndControls() {
        val root = floatView ?: return
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        root.setOnTouchListener { _, event ->
            val p = params ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = p.x
                    initialY = p.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    p.x = initialX + (event.rawX - initialTouchX).toInt()
                    p.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager?.updateViewLayout(floatView, p)
                    true
                }
                else -> false
            }
        }

        root.findViewById<ImageButton>(R.id.floating_play_pause)?.setOnClickListener {
            val player = boundPlayer ?: PlaybackService.activePlayer ?: return@setOnClickListener
            if (player.isPlaying) {
                player.pause()
                updatePlayPauseButton(false)
            } else {
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                player.play()
                updatePlayPauseButton(true)
            }
        }

        root.findViewById<ImageButton>(R.id.floating_close)?.setOnClickListener {
            stopSelf()
        }
    }

    private fun updatePlayPauseButton(isPlaying: Boolean) {
        val btn = floatView?.findViewById<ImageButton>(R.id.floating_play_pause) ?: return
        btn.setImageResource(if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
    }

    private fun updateDisplay(player: Player? = boundPlayer ?: PlaybackService.activePlayer) {
        val textView = floatView?.findViewById<TextView>(R.id.floating_lyrics_text) ?: return
        val item = player?.currentMediaItem
        if (item != null && item.mediaId != loadedMediaId) fetchLyricsFor(item)

        val synced = loadedLyrics as? Lyrics.Synced
        val lyricLine = if (synced != null && player != null) {
            val lines = synced.lines.filter { it.text.isNotBlank() }
            if (lines.isNotEmpty()) lines[lines.activeIndex(player.currentPosition).coerceAtLeast(0)].text else null
        } else null

        val title = item?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
        val artist = item?.mediaMetadata?.artist?.toString()?.takeIf { it.isNotBlank() }

        val target = when {
            !lyricLine.isNullOrBlank() -> lyricLine
            title != null && artist != null -> "$title - $artist"
            title != null -> title
            else -> "OpenBlast Lyrics"
        }
        if (textView.text?.toString() != target) {
            textView.text = target
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        active = false
        _activeFlow.value = false
        boundPlayer?.removeListener(playerListener)
        boundPlayer = null
        lyricsJob?.cancel()
        scope.cancel()
        floatView?.let { runCatching { windowManager?.removeView(it) } }
        floatView = null
    }

    companion object {
        private const val CHANNEL_ID = "openblast_floating_lyrics"
        private const val NOTIFICATION_ID = 7_165
        private const val ACTION_STOP = "com.opentune.STOP_FLOATING_LYRICS"

        @Volatile
        var active: Boolean = false
            private set

        private val _activeFlow = MutableStateFlow(false)
        val activeFlow: StateFlow<Boolean> = _activeFlow.asStateFlow()

        fun canDrawOverlays(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.canDrawOverlays(context)
            } else {
                true
            }
        }

        fun overlayPermissionIntent(context: Context): Intent {
            return Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
        }

        fun start(context: Context) {
            val intent = Intent(context, FloatingLyricsService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingLyricsService::class.java))
        }

        fun toggle(context: Context) {
            if (active) stop(context) else start(context)
        }
    }
}
