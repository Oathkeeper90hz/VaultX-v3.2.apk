package com.raju.vaultx.service.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.audiofx.Equalizer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.KeyEvent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.raju.vaultx.MainActivity
import com.raju.vaultx.R
import com.raju.vaultx.VaultXApp
import com.raju.vaultx.data.fs.FileItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class AudioPlayMode(val label: String) {
    PLAY_ONCE("Play Once"),
    LOOP_ALL("Loop All"),
    LOOP_ONE("Loop One"),
    SHUFFLE("Shuffle")
}

data class EqBandUi(
    val index: Int,
    val centerFreqLabel: String,
    val levelMb: Short
)

data class AudioPositionState(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

data class AudioPlayerState(
    val queue: List<FileItem> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val playMode: AudioPlayMode = AudioPlayMode.LOOP_ALL,
    val speed: Float = 1.0f,
    val isVaultSession: Boolean = false,
    val doubleTapSeeks: Boolean = false,
    val tripleTapVolumeUp: Boolean = true,
    val errorText: String? = null,
    val restoredPaused: Boolean = false,
    val eqAvailable: Boolean = false,
    val eqEnabled: Boolean = false,
    val eqMinLevelMb: Short = -1500,
    val eqMaxLevelMb: Short = 1500,
    val eqBands: List<EqBandUi> = emptyList(),
    val eqPresets: List<String> = emptyList(),
    val eqSelectedPreset: Int = -1,
    val sleepRemainingSec: Long = 0L,
    val sleepEndOfTrack: Boolean = false
) {
    val currentItem: FileItem? get() = queue.getOrNull(currentIndex)
    val isActive: Boolean get() = currentItem != null
    val hasSleepTimer: Boolean get() = sleepRemainingSec > 0L || sleepEndOfTrack
}

object AudioPlayerController {
    val state = MutableStateFlow(AudioPlayerState())
    val positionState = MutableStateFlow(AudioPositionState())

    @Volatile
    internal var serviceRef: AudioPlaybackService? = null

    @Volatile
    var onAudioStartedCallback: (() -> Unit)? = null

    fun pauseBecauseVideoStarted() {
        val svc = serviceRef
        if (svc != null && !svc.isStopping && !svc.isReleased) {
            svc.pauseOnly()
        } else {
            state.update { if (it.isPlaying) it.copy(isPlaying = false) else it }
        }
    }

    fun playQueue(context: Context, items: List<FileItem>, startIndex: Int, startPosMs: Long = 0L) {
        if (items.isEmpty()) return
        val appCtx = context.applicationContext
        val idx = startIndex.coerceIn(0, items.lastIndex)
        val isVault = items.any { it.vaultId != null }

        positionState.value = AudioPositionState(positionMs = startPosMs.coerceAtLeast(0L), durationMs = 0L)
        state.update {
            it.copy(
                queue = items,
                currentIndex = idx,
                isVaultSession = isVault,
                errorText = null,
                restoredPaused = false
            )
        }

        // Pause any active video immediately
        onAudioStartedCallback?.invoke()

        // If the service is already alive, healthy, and foregrounded, command it directly on main thread
        // to eliminate startForegroundService() queuing races and Android 12+ background start limits.
        val existing = serviceRef
        if (existing != null && !existing.isStopping && !existing.isReleased) {
            if (!existing.isForeground) {
                val intent = Intent(appCtx, AudioPlaybackService::class.java).apply {
                    action = AudioPlaybackService.ACTION_LOAD_QUEUE
                    putExtra(AudioPlaybackService.EXTRA_START_POS, startPosMs)
                }
                startServiceSafely(appCtx, intent)
            } else {
                existing.loadQueueAndPlay(startPosMs)
            }
            return
        }

        val intent = Intent(appCtx, AudioPlaybackService::class.java).apply {
            action = AudioPlaybackService.ACTION_LOAD_QUEUE
            putExtra(AudioPlaybackService.EXTRA_START_POS, startPosMs)
        }
        startServiceSafely(appCtx, intent)
    }

    private fun startServiceSafely(appCtx: Context, intent: Intent) {
        try {
            appCtx.startForegroundService(intent)
        } catch (firstErr: Throwable) {
            try {
                appCtx.startService(intent)
            } catch (secondErr: Throwable) {
                state.update {
                    it.copy(
                        isPlaying = false,
                        errorText = "Unable to start audio service: ${secondErr.javaClass.simpleName}"
                    )
                }
            }
        }
    }

    suspend fun restoreLastPlayedIfIdle(context: Context) {
        if (state.value.isActive) return
        val app = context.applicationContext as VaultXApp
        val p = app.prefs.prefsFlow.first()
        if (p.lastAudioPath.isBlank()) return
        val songFile = File(p.lastAudioPath)
        if (!songFile.isFile) return
        val folderDir = File(p.lastAudioFolder).takeIf { it.isDirectory } ?: songFile.parentFile ?: return
        val folderSongs = withContext(Dispatchers.IO) {
            folderDir.listFiles().orEmpty()
                .filter { it.isFile }
                .map { app.fsRepo.fileToFileItem(it) }
                .filter { it.isAudio }
                .sortedBy { it.name.lowercase() }
        }
        if (folderSongs.isEmpty()) return
        val idx = folderSongs.indexOfFirst { it.path == songFile.absolutePath }.coerceAtLeast(0)
        val mode = runCatching { AudioPlayMode.valueOf(p.lastAudioMode) }.getOrDefault(AudioPlayMode.LOOP_ALL)
        positionState.value = AudioPositionState(positionMs = p.lastAudioPositionMs.coerceAtLeast(0L), durationMs = 0L)
        state.update {
            it.copy(
                queue = folderSongs,
                currentIndex = idx,
                isPlaying = false,
                playMode = mode,
                restoredPaused = true,
                errorText = null
            )
        }
    }

    fun togglePlayPause(context: Context? = null) {
        val st = state.value
        val svc = serviceRef
        val healthyService = svc != null && !svc.isStopping && !svc.isReleased
        if ((!healthyService || st.restoredPaused) && context != null && st.queue.isNotEmpty()) {
            playQueue(context, st.queue, st.currentIndex, positionState.value.positionMs)
            return
        }
        if (healthyService) {
            svc!!.togglePlayPause()
        }
    }

    fun next(context: Context? = null) {
        val st = state.value
        val svc = serviceRef
        val healthyService = svc != null && !svc.isStopping && !svc.isReleased
        if (!healthyService && context != null && st.queue.isNotEmpty()) {
            playQueue(context, st.queue, (st.currentIndex + 1) % st.queue.size, 0L)
            return
        }
        if (healthyService) svc!!.skipNext()
    }

    fun previous(context: Context? = null) {
        val st = state.value
        val svc = serviceRef
        val healthyService = svc != null && !svc.isStopping && !svc.isReleased
        if (!healthyService && context != null && st.queue.isNotEmpty()) {
            playQueue(context, st.queue, if (st.currentIndex > 0) st.currentIndex - 1 else st.queue.lastIndex, 0L)
            return
        }
        if (healthyService) svc!!.skipPrevious()
    }

    fun seekTo(ms: Long) {
        val clamped = ms.coerceAtLeast(0L)
        positionState.update { it.copy(positionMs = clamped) }
        val svc = serviceRef
        if (svc != null && !svc.isStopping && !svc.isReleased) {
            svc.seekTo(clamped)
        }
    }

    fun seekBy(deltaMs: Long) {
        val svc = serviceRef
        if (svc != null && !svc.isStopping && !svc.isReleased) svc.seekBy(deltaMs)
    }

    fun playAtIndex(context: Context? = null, index: Int) {
        val st = state.value
        val svc = serviceRef
        val healthyService = svc != null && !svc.isStopping && !svc.isReleased
        if (!healthyService && context != null && st.queue.isNotEmpty()) {
            playQueue(context, st.queue, index, 0L)
            return
        }
        if (healthyService) svc!!.playAtIndex(index)
    }

    fun cyclePlayMode(): AudioPlayMode {
        val next = when (state.value.playMode) {
            AudioPlayMode.PLAY_ONCE -> AudioPlayMode.LOOP_ALL
            AudioPlayMode.LOOP_ALL -> AudioPlayMode.LOOP_ONE
            AudioPlayMode.LOOP_ONE -> AudioPlayMode.SHUFFLE
            AudioPlayMode.SHUFFLE -> AudioPlayMode.PLAY_ONCE
        }
        state.update { it.copy(playMode = next) }
        val svc = serviceRef
        if (svc != null && !svc.isStopping && !svc.isReleased) svc.applyPlayMode(next)
        return next
    }

    fun setSpeed(speed: Float) {
        val svc = serviceRef
        if (svc != null && !svc.isStopping && !svc.isReleased) svc.setSpeed(speed)
        else state.update { it.copy(speed = speed) }
    }

    fun setDoubleTapSeeks(seeks: Boolean) { state.update { it.copy(doubleTapSeeks = seeks) } }
    fun setTripleTapVolumeUp(volUp: Boolean) { state.update { it.copy(tripleTapVolumeUp = volUp) } }

    fun ensureEqualizerAttached() {
        val svc = serviceRef
        if (svc != null && !svc.isStopping && !svc.isReleased) svc.ensureEqualizerAttached()
    }

    fun setEqEnabled(enabled: Boolean) {
        val svc = serviceRef
        if (svc != null && !svc.isStopping && !svc.isReleased) svc.setEqEnabled(enabled)
    }

    fun setEqBandLevel(bandIndex: Int, levelMb: Short) {
        val svc = serviceRef
        if (svc != null && !svc.isStopping && !svc.isReleased) svc.setEqBandLevel(bandIndex, levelMb)
    }

    fun applyEqPreset(presetIndex: Int) {
        val svc = serviceRef
        if (svc != null && !svc.isStopping && !svc.isReleased) svc.applyEqPreset(presetIndex)
    }

    fun setSleepTimerMinutes(minutes: Int) {
        val svc = serviceRef
        if (svc != null && !svc.isStopping && !svc.isReleased) svc.setSleepTimerMinutes(minutes)
    }

    fun setSleepEndOfTrack() {
        val svc = serviceRef
        if (svc != null && !svc.isStopping && !svc.isReleased) svc.setSleepEndOfTrack()
    }

    fun cancelSleepTimer() {
        val svc = serviceRef
        if (svc != null && !svc.isStopping && !svc.isReleased) svc.cancelSleepTimer()
    }

    fun stopAndClear(context: Context) {
        val svc = serviceRef
        if (svc != null) {
            // Do NOT also call context.stopService(): stopPlaybackAndSelf() clears serviceRef
            // synchronously and invokes stopSelf() to avoid racing a rapid subsequent playQueue().
            svc.stopPlaybackAndSelf()
        } else {
            positionState.value = AudioPositionState()
            state.value = AudioPlayerState()
        }
    }
}

class AudioPlaybackService : Service() {

    private var exoPlayer: ExoPlayer? = null
    private var equalizer: Equalizer? = null
    private var eqRequestedByUser: Boolean = false
    private var mediaSession: MediaSession? = null
    private var audioManager: AudioManager? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tickerJob: Job? = null
    private var sleepJob: Job? = null
    private var artJob: Job? = null
    private var currentArtwork: Bitmap? = null
    private var lastArtworkPath: String = ""
    private var lastPersistMs: Long = 0L
    private var currentQueuePaths: List<String> = emptyList()

    @Volatile
    internal var isForeground: Boolean = false

    @Volatile
    internal var isStopping: Boolean = false

    @Volatile
    internal var isReleased: Boolean = false

    private var tapCount = 0
    private val tapCommitRunnable = Runnable {
        val taps = tapCount
        tapCount = 0
        handleMultiTapGesture(taps)
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        isStopping = false
        isReleased = false
        AudioPlayerController.serviceRef = this
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        createChannel()

        val crypto = (application as VaultXApp).vaultCrypto
        val dsFactory = VaultDataSource.HybridFactory(this, crypto)

        val renderersFactory = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(2500, 15000, 1000, 2000)
            .build()

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dsFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttrs, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isStopping || isReleased) return
                if (isPlaying) {
                    AudioPlayerController.onAudioStartedCallback?.invoke()
                    if (player.volume < 0.99f && AudioPlayerController.state.value.sleepRemainingSec !in 1L..10L) {
                        player.volume = 1.0f
                    }
                    AudioPlayerController.state.update { it.copy(isPlaying = true, restoredPaused = false, errorText = null) }
                } else {
                    AudioPlayerController.state.update { it.copy(isPlaying = false, restoredPaused = false) }
                }
                AudioPlayerController.positionState.value = AudioPositionState(
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    durationMs = player.duration.coerceAtLeast(0L)
                )
                syncMediaSessionState()
                updateNotification()
                persistLastPlayedNow(force = true)
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                // Only re-attach Equalizer if the user actually opened/enabled it!
                // Never run synchronous Equalizer(0, id) Binder IPC during normal playback startup.
                if (eqRequestedByUser && audioSessionId > 0) {
                    mainHandler.post {
                        if (!isStopping && !isReleased && eqRequestedByUser) {
                            attachEqualizerInternal(audioSessionId)
                        }
                    }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (isStopping || isReleased) return
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                    AudioPlayerController.state.value.sleepEndOfTrack
                ) {
                    player.pause()
                    AudioPlayerController.state.update { it.copy(sleepEndOfTrack = false, sleepRemainingSec = 0L) }
                    return
                }
                val idx = player.currentMediaItemIndex
                val st = AudioPlayerController.state.value
                if (idx in st.queue.indices) {
                    AudioPlayerController.state.update { it.copy(currentIndex = idx, errorText = null) }
                }
                AudioPlayerController.positionState.value = AudioPositionState(
                    positionMs = 0L,
                    durationMs = player.duration.coerceAtLeast(0L)
                )
                loadCurrentTrackArtwork()
                syncMediaSessionState()
                updateNotification()
                persistLastPlayedNow(force = true)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (isStopping || isReleased) return
                if (playbackState == Player.STATE_ENDED && AudioPlayerController.state.value.sleepEndOfTrack) {
                    AudioPlayerController.state.update { it.copy(sleepEndOfTrack = false, sleepRemainingSec = 0L) }
                }
                if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
                    AudioPlayerController.positionState.update {
                        it.copy(
                            positionMs = player.currentPosition.coerceAtLeast(0L),
                            durationMs = player.duration.coerceAtLeast(0L)
                        )
                    }
                }
                syncMediaSessionState()
                updateNotification()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (isStopping || isReleased) return
                AudioPlayerController.state.update {
                    it.copy(
                        isPlaying = false,
                        errorText = "Error (${error.errorCodeName}) — tap Play to retry or Next to skip"
                    )
                }
                syncMediaSessionState()
                updateNotification()
            }
        })
        exoPlayer = player

        val session = MediaSession(this, "VaultXAudioSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { togglePlayPause(forcePlay = true) }
                override fun onPause() { togglePlayPause(forcePlay = false) }
                override fun onSkipToNext() {
                    if (AudioPlayerController.state.value.doubleTapSeeks) seekBy(10_000L) else skipNext()
                }
                override fun onSkipToPrevious() {
                    if (AudioPlayerController.state.value.doubleTapSeeks) seekBy(-10_000L) else skipPrevious()
                }
                override fun onFastForward() { seekBy(10_000L) }
                override fun onRewind() { seekBy(-10_000L) }
                override fun onSeekTo(pos: Long) { seekTo(pos) }
                override fun onStop() { stopPlaybackAndSelf() }

                override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                    val ke: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
                    }
                    if (ke == null) return super.onMediaButtonEvent(mediaButtonIntent)
                    if (ke.action != KeyEvent.ACTION_DOWN || ke.repeatCount > 0) return true

                    when (ke.keyCode) {
                        KeyEvent.KEYCODE_HEADSETHOOK,
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                            tapCount++
                            mainHandler.removeCallbacks(tapCommitRunnable)
                            mainHandler.postDelayed(tapCommitRunnable, 420L)
                            return true
                        }
                        KeyEvent.KEYCODE_MEDIA_PLAY -> { togglePlayPause(forcePlay = true); return true }
                        KeyEvent.KEYCODE_MEDIA_PAUSE -> { togglePlayPause(forcePlay = false); return true }
                        KeyEvent.KEYCODE_MEDIA_NEXT -> {
                            if (AudioPlayerController.state.value.doubleTapSeeks) seekBy(10_000L) else skipNext()
                            return true
                        }
                        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                            if (AudioPlayerController.state.value.doubleTapSeeks) seekBy(-10_000L) else skipPrevious()
                            return true
                        }
                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(10_000L); return true }
                        KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-10_000L); return true }
                    }
                    return super.onMediaButtonEvent(mediaButtonIntent)
                }
            })
            isActive = true
        }
        mediaSession = session

        // Lightweight ticker: ONLY updates positionState (NOT root AudioPlayerState!),
        // and only while playing so MainActivity does zero wasted recompositions.
        tickerJob = scope.launch {
            while (isActive) {
                val p = exoPlayer
                if (p != null && !isStopping && !isReleased && p.isPlaying) {
                    val pos = p.currentPosition.coerceAtLeast(0L)
                    val dur = p.duration.coerceAtLeast(0L)
                    AudioPlayerController.positionState.value = AudioPositionState(pos, dur)
                    val now = System.currentTimeMillis()
                    if (now - lastPersistMs >= 4500L) {
                        lastPersistMs = now
                        persistLastPlayedNow(force = false)
                    }
                }
                delay(350L)
            }
        }
    }

    // --- Lazy Opt-In Equalizer (never stalls startup or codec transitions) ---
    fun ensureEqualizerAttached() {
        eqRequestedByUser = true
        val p = exoPlayer ?: return
        if (equalizer != null) {
            runCatching { publishEqState(equalizer!!) }
            return
        }
        val sessionId = p.audioSessionId
        if (sessionId > 0) {
            attachEqualizerInternal(sessionId)
        }
    }

    private fun attachEqualizerInternal(audioSessionId: Int) {
        try {
            runCatching { equalizer?.release() }
            val eq = Equalizer(0, audioSessionId)
            equalizer = eq
            publishEqState(eq)
        } catch (_: Throwable) {
            equalizer = null
            AudioPlayerController.state.update { it.copy(eqAvailable = false, eqEnabled = false) }
        }
    }

    private fun publishEqState(eq: Equalizer) {
        val range = eq.bandLevelRange
        val minMb = range.getOrNull(0) ?: -1500
        val maxMb = range.getOrNull(1) ?: 1500
        val bands = (0 until eq.numberOfBands.toInt()).map { idx ->
            val hz = eq.getCenterFreq(idx.toShort()) / 1000
            val label = if (hz >= 1000) "${hz / 1000}kHz" else "${hz}Hz"
            EqBandUi(idx, label, eq.getBandLevel(idx.toShort()))
        }
        val presets = (0 until eq.numberOfPresets.toInt()).map { idx -> eq.getPresetName(idx.toShort()) }
        AudioPlayerController.state.update {
            it.copy(
                eqAvailable = true,
                eqEnabled = eq.enabled,
                eqMinLevelMb = minMb,
                eqMaxLevelMb = maxMb,
                eqBands = bands,
                eqPresets = presets,
                eqSelectedPreset = eq.currentPreset.toInt()
            )
        }
    }

    fun setEqEnabled(enabled: Boolean) {
        if (enabled && equalizer == null) {
            ensureEqualizerAttached()
        }
        runCatching { equalizer?.let { eq -> eq.enabled = enabled; publishEqState(eq) } }
    }

    fun setEqBandLevel(bandIndex: Int, levelMb: Short) {
        if (equalizer == null) ensureEqualizerAttached()
        runCatching {
            equalizer?.let { eq ->
                eq.setBandLevel(bandIndex.toShort(), levelMb)
                publishEqState(eq)
                AudioPlayerController.state.update { it.copy(eqSelectedPreset = -1) }
            }
        }
    }

    fun applyEqPreset(presetIndex: Int) {
        if (equalizer == null) ensureEqualizerAttached()
        runCatching {
            equalizer?.let { eq ->
                if (!eq.enabled) eq.enabled = true
                eq.usePreset(presetIndex.toShort())
                publishEqState(eq)
            }
        }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepJob?.cancel()
        exoPlayer?.volume = 1.0f
        if (minutes <= 0) {
            AudioPlayerController.state.update { it.copy(sleepRemainingSec = 0L, sleepEndOfTrack = false) }
            return
        }
        var remaining = minutes * 60L
        AudioPlayerController.state.update { it.copy(sleepRemainingSec = remaining, sleepEndOfTrack = false) }
        sleepJob = scope.launch {
            while (isActive && remaining > 0L) {
                delay(1000L)
                remaining--
                if (remaining in 1L..10L) {
                    exoPlayer?.volume = (remaining / 10f).coerceIn(0.08f, 1.0f)
                }
                AudioPlayerController.state.update { it.copy(sleepRemainingSec = remaining) }
            }
            if (remaining <= 0L) {
                exoPlayer?.pause()
                exoPlayer?.volume = 1.0f
                AudioPlayerController.state.update { it.copy(sleepRemainingSec = 0L, sleepEndOfTrack = false) }
                updateNotification()
            }
        }
    }

    fun setSleepEndOfTrack() {
        sleepJob?.cancel()
        exoPlayer?.volume = 1.0f
        AudioPlayerController.state.update { it.copy(sleepRemainingSec = 0L, sleepEndOfTrack = true) }
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        exoPlayer?.volume = 1.0f
        AudioPlayerController.state.update { it.copy(sleepRemainingSec = 0L, sleepEndOfTrack = false) }
    }

    private fun persistLastPlayedNow(force: Boolean) {
        val st = AudioPlayerController.state.value
        val cur = st.currentItem ?: return
        if (cur.vaultId != null) return
        val now = System.currentTimeMillis()
        if (!force && now - lastPersistMs < 3500L) return
        lastPersistMs = now
        val pos = AudioPlayerController.positionState.value.positionMs
        val folder = File(cur.path).parentFile?.absolutePath ?: ""
        scope.launch(Dispatchers.IO) {
            runCatching {
                (application as VaultXApp).prefs.saveLastPlayedAudio(cur.path, folder, pos, st.playMode.name)
            }
        }
    }

    private fun handleMultiTapGesture(taps: Int) {
        val st = AudioPlayerController.state.value
        when (taps) {
            1 -> togglePlayPause()
            2 -> if (st.doubleTapSeeks) seekBy(10_000L) else skipNext()
            3 -> {
                val dir = if (st.tripleTapVolumeUp) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                audioManager?.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
            }
            else -> audioManager?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            // Avoid keeping an empty zombie foreground service alive if restarted with null Intent
            if (AudioPlayerController.state.value.queue.isEmpty() || (exoPlayer?.mediaItemCount ?: 0) == 0) {
                if (!isForeground) promoteForeground()
                stopPlaybackAndSelf()
                return START_NOT_STICKY
            }
        }

        isStopping = false
        AudioPlayerController.serviceRef = this
        promoteForeground()

        when (intent?.action) {
            ACTION_LOAD_QUEUE -> loadQueueAndPlay(intent.getLongExtra(EXTRA_START_POS, 0L))
            ACTION_PLAY_PAUSE -> togglePlayPause()
            ACTION_NEXT -> skipNext()
            ACTION_PREV -> skipPrevious()
            ACTION_STOP -> {
                stopPlaybackAndSelf()
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun promoteForeground() {
        val notif = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIF_ID, notif)
            }
            isForeground = true
        } catch (err: Throwable) {
            isForeground = false
            AudioPlayerController.state.update {
                it.copy(errorText = "Foreground notification blocked: ${err.javaClass.simpleName}")
            }
        }
    }

    internal fun loadQueueAndPlay(startPosMs: Long) {
        val p = exoPlayer ?: return
        val st = AudioPlayerController.state.value
        if (st.queue.isEmpty()) return
        if (isReleased) return
        isStopping = false

        AudioPlayerController.onAudioStartedCallback?.invoke()

        val targetIndex = st.currentIndex.coerceIn(0, st.queue.lastIndex)
        val newPaths = st.queue.map { it.path }
        val safeStartPos = startPosMs.coerceAtLeast(0L)

        try {
            if (currentQueuePaths == newPaths && p.mediaItemCount == st.queue.size) {
                // Fast reuse of prepared queue when tapping another song in the same folder!
                p.seekTo(targetIndex, safeStartPos)
                if (p.playbackState == Player.STATE_IDLE || p.playerError != null) {
                    p.prepare()
                }
            } else {
                val items = st.queue.map { item ->
                    val uri = if (item.vaultBlobPath != null) {
                        VaultDataSource.buildVaultUri(item.vaultBlobPath, item.isVaultEncrypted)
                    } else {
                        Uri.fromFile(File(item.path))
                    }
                    MediaItem.Builder()
                        .setMediaId(item.path)
                        .setUri(uri)
                        .build()
                }
                currentQueuePaths = newPaths
                p.setMediaItems(items, targetIndex, safeStartPos)
                p.prepare()
            }

            applyPlayMode(st.playMode)
            p.volume = 1.0f
            p.playbackParameters = PlaybackParameters(st.speed)
            p.playWhenReady = true
            p.play()
        } catch (err: Throwable) {
            AudioPlayerController.state.update {
                it.copy(isPlaying = false, errorText = "Playback failed: ${err.message ?: err.javaClass.simpleName}")
            }
            return
        }

        AudioPlayerController.state.update { it.copy(errorText = null, restoredPaused = false) }
        loadCurrentTrackArtwork()
        syncMediaSessionState()
        updateNotification()
        persistLastPlayedNow(force = true)
    }

    fun pauseOnly() {
        val p = exoPlayer ?: return
        if (p.isPlaying || p.playWhenReady) {
            p.pause()
            syncMediaSessionState()
            updateNotification()
        }
    }

    fun applyPlayMode(mode: AudioPlayMode) {
        val p = exoPlayer ?: return
        when (mode) {
            AudioPlayMode.PLAY_ONCE -> { p.shuffleModeEnabled = false; p.repeatMode = Player.REPEAT_MODE_OFF }
            AudioPlayMode.LOOP_ALL -> { p.shuffleModeEnabled = false; p.repeatMode = Player.REPEAT_MODE_ALL }
            AudioPlayMode.LOOP_ONE -> { p.shuffleModeEnabled = false; p.repeatMode = Player.REPEAT_MODE_ONE }
            AudioPlayMode.SHUFFLE -> { p.shuffleModeEnabled = true; p.repeatMode = Player.REPEAT_MODE_ALL }
        }
        persistLastPlayedNow(force = true)
    }

    fun togglePlayPause(forcePlay: Boolean? = null) {
        val p = exoPlayer ?: return
        val st = AudioPlayerController.state.value
        val shouldPlay = forcePlay ?: !p.isPlaying
        if (shouldPlay) {
            if (p.mediaItemCount == 0 && st.queue.isNotEmpty()) {
                loadQueueAndPlay(AudioPlayerController.positionState.value.positionMs)
                return
            }
            AudioPlayerController.onAudioStartedCallback?.invoke()
            p.volume = 1.0f
            // Crucial recovery: if ExoPlayer entered STATE_IDLE after an error or stop(), re-prepare before play()!
            if (p.playbackState == Player.STATE_IDLE || p.playerError != null) {
                p.prepare()
            } else if (p.playbackState == Player.STATE_ENDED) {
                p.seekTo(0L)
            }
            p.playWhenReady = true
            p.play()
        } else {
            p.pause()
        }
    }

    fun skipNext() {
        val p = exoPlayer ?: return
        val st = AudioPlayerController.state.value
        if (p.mediaItemCount == 0 && st.queue.isNotEmpty()) {
            loadQueueAndPlay(0L)
            return
        }
        if (p.hasNextMediaItem()) p.seekToNextMediaItem()
        else if (p.mediaItemCount > 0) p.seekTo(0, 0L)
        if (p.playbackState == Player.STATE_IDLE || p.playerError != null) {
            p.prepare()
            p.play()
        } else if (!p.isPlaying) {
            p.play()
        }
    }

    fun skipPrevious() {
        val p = exoPlayer ?: return
        val st = AudioPlayerController.state.value
        if (p.mediaItemCount == 0 && st.queue.isNotEmpty()) {
            loadQueueAndPlay(0L)
            return
        }
        if (p.currentPosition > 3_500L) p.seekTo(0L)
        else if (p.hasPreviousMediaItem()) p.seekToPreviousMediaItem()
        else p.seekTo(0L)
        if (p.playbackState == Player.STATE_IDLE || p.playerError != null) {
            p.prepare()
            p.play()
        } else if (!p.isPlaying) {
            p.play()
        }
    }

    fun playAtIndex(index: Int) {
        val p = exoPlayer ?: return
        val st = AudioPlayerController.state.value
        if (p.mediaItemCount == 0 && st.queue.isNotEmpty()) {
            AudioPlayerController.state.update { it.copy(currentIndex = index.coerceIn(0, st.queue.lastIndex)) }
            loadQueueAndPlay(0L)
            return
        }
        if (index in 0 until p.mediaItemCount) {
            AudioPlayerController.onAudioStartedCallback?.invoke()
            p.volume = 1.0f
            p.seekTo(index, 0L)
            if (p.playbackState == Player.STATE_IDLE || p.playerError != null) p.prepare()
            p.playWhenReady = true
            p.play()
        }
    }

    fun seekTo(ms: Long) {
        val p = exoPlayer ?: return
        if (p.mediaItemCount > 0) {
            p.seekTo(ms.coerceAtLeast(0L))
        }
    }

    fun seekBy(deltaMs: Long) {
        val p = exoPlayer ?: return
        if (p.mediaItemCount > 0) {
            val dur = p.duration.coerceAtLeast(0L)
            p.seekTo((p.currentPosition + deltaMs).coerceIn(0L, if (dur > 0L) dur else Long.MAX_VALUE))
        }
    }

    fun setSpeed(speed: Float) {
        exoPlayer?.playbackParameters = PlaybackParameters(speed)
        AudioPlayerController.state.update { it.copy(speed = speed) }
    }

    fun stopPlaybackAndSelf() {
        if (isStopping) return
        isStopping = true
        // Clear static reference synchronously BEFORE async onDestroy() runs
        if (AudioPlayerController.serviceRef === this) {
            AudioPlayerController.serviceRef = null
        }
        persistLastPlayedNow(force = true)
        tickerJob?.cancel()
        sleepJob?.cancel()
        artJob?.cancel()
        mainHandler.removeCallbacks(tapCommitRunnable)
        runCatching { equalizer?.release() }
        equalizer = null
        currentQueuePaths = emptyList()
        runCatching { exoPlayer?.stop() }
        runCatching { exoPlayer?.clearMediaItems() }
        runCatching { exoPlayer?.release() }
        exoPlayer = null
        runCatching {
            mediaSession?.isActive = false
            mediaSession?.release()
        }
        mediaSession = null
        isReleased = true
        isForeground = false
        AudioPlayerController.positionState.value = AudioPositionState()
        AudioPlayerController.state.value = AudioPlayerState()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun loadCurrentTrackArtwork() {
        val item = AudioPlayerController.state.value.currentItem ?: return
        if (item.path == lastArtworkPath && currentArtwork != null) return
        lastArtworkPath = item.path
        artJob?.cancel()
        artJob = scope.launch {
            val crypto = (application as VaultXApp).vaultCrypto
            val bmp = withContext(Dispatchers.IO) {
                extractAudioArtBitmap(item.path, item.vaultBlobPath, item.isVaultEncrypted, crypto, 320)
            }
            if (isStopping || isReleased) return@launch
            if (AudioPlayerController.state.value.currentItem?.path != item.path) return@launch
            currentArtwork = bmp
            syncMediaSessionMetadata(item, bmp)
            updateNotification()
        }
    }

    private fun syncMediaSessionMetadata(item: FileItem, art: Bitmap?) {
        val dur = exoPlayer?.duration?.coerceAtLeast(0L) ?: 0L
        val builder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, item.name.substringBeforeLast('.'))
            .putString(MediaMetadata.METADATA_KEY_ARTIST, if (item.vaultId != null) "VaultX Private Audio" else File(item.path).parentFile?.name ?: "VaultX")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, dur)
        if (art != null) builder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
        runCatching { mediaSession?.setMetadata(builder.build()) }
    }

    private fun syncMediaSessionState() {
        val p = exoPlayer ?: return
        val pbState = if (p.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP
        runCatching {
            mediaSession?.setPlaybackState(
                PlaybackState.Builder().setActions(actions).setState(pbState, p.currentPosition.coerceAtLeast(0L), p.playbackParameters.speed).build()
            )
        }
    }

    private fun createChannel() {
        val ch = NotificationChannel(CHANNEL_ID, "VaultX Audio Player", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Background audio playback & headphone controls"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
    }

    private fun buildNotification(): Notification {
        val st = AudioPlayerController.state.value
        val title = st.currentItem?.name?.substringBeforeLast('.') ?: "VaultX Audio"
        val subtitle = if (st.isVaultSession) "Private Vault Audio" else (st.currentItem?.let { File(it.path).parentFile?.name } ?: "Background Audio")

        val openPi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val prevPi = PendingIntent.getService(this, 1, Intent(this, AudioPlaybackService::class.java).apply { action = ACTION_PREV }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val togglePi = PendingIntent.getService(this, 2, Intent(this, AudioPlaybackService::class.java).apply { action = ACTION_PLAY_PAUSE }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val nextPi = PendingIntent.getService(this, 3, Intent(this, AudioPlaybackService::class.java).apply { action = ACTION_NEXT }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stopPi = PendingIntent.getService(this, 4, Intent(this, AudioPlaybackService::class.java).apply { action = ACTION_STOP }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        val playPauseIcon = if (st.isPlaying) R.drawable.ic_notif_pause else R.drawable.ic_notif_play
        val style = Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2)
        mediaSession?.sessionToken?.let { style.setMediaSession(it) }

        val b = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_media)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setOngoing(st.isPlaying)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .setStyle(style)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_notif_prev), "Prev", prevPi).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, playPauseIcon), if (st.isPlaying) "Pause" else "Play", togglePi).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_notif_next), "Next", nextPi).build())
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_notif_close), "Close", stopPi).build())

        currentArtwork?.let { b.setLargeIcon(it) }
        return b.build()
    }

    private fun updateNotification() {
        if (isStopping || isReleased || !isForeground) return
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification()) }
    }

    override fun onDestroy() {
        if (!isReleased) {
            isStopping = true
            isReleased = true
            if (AudioPlayerController.serviceRef === this) AudioPlayerController.serviceRef = null
            persistLastPlayedNow(force = true)
            mainHandler.removeCallbacks(tapCommitRunnable)
            tickerJob?.cancel()
            sleepJob?.cancel()
            artJob?.cancel()
            runCatching { equalizer?.release() }
            equalizer = null
            runCatching {
                mediaSession?.isActive = false
                mediaSession?.release()
            }
            mediaSession = null
            runCatching { exoPlayer?.release() }
            exoPlayer = null
        }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_LOAD_QUEUE = "com.raju.vaultx.audio.LOAD"
        const val ACTION_PLAY_PAUSE = "com.raju.vaultx.audio.PLAY_PAUSE"
        const val ACTION_NEXT = "com.raju.vaultx.audio.NEXT"
        const val ACTION_PREV = "com.raju.vaultx.audio.PREV"
        const val ACTION_STOP = "com.raju.vaultx.audio.STOP"
        const val EXTRA_START_POS = "start_pos_ms"
        private const val CHANNEL_ID = "vx_audio_player"
        private const val NOTIF_ID = 7003
    }
}
