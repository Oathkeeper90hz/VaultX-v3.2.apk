package com.raju.vaultx.ui.player

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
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
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.raju.vaultx.VaultXApp
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.data.fs.formatCompactDate
import com.raju.vaultx.data.fs.formatSize
import com.raju.vaultx.service.media.AudioPlayerController
import com.raju.vaultx.service.media.VaultDataSource
import com.raju.vaultx.ui.components.RedDotSeekBar
import com.raju.vaultx.ui.vault.EnforceFlagSecureEffect
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    initialPlaylist: List<FileItem>,
    initialIndex: Int,
    onIndexChanged: (Int) -> Unit = {},
    onPlaylistUpdated: (List<FileItem>) -> Unit = {},
    onAllDeleted: () -> Unit = {},
    onDeleteVideo: (FileItem) -> Unit,
    onBack: () -> Unit
) {
    val playlist = remember { mutableStateListOf<FileItem>().apply { addAll(initialPlaylist) } }
    if (playlist.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val context = LocalContext.current
    val activity = context as? Activity
    val app = context.applicationContext as VaultXApp
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }

    var currentIndex by remember { mutableIntStateOf(initialIndex.coerceIn(0, playlist.lastIndex)) }
    val safeIndex = currentIndex.coerceIn(0, playlist.lastIndex)
    val currentItem = playlist[safeIndex]

    LaunchedEffect(safeIndex) {
        onIndexChanged(safeIndex)
    }

    if (currentItem.vaultId != null) EnforceFlagSecureEffect()

    var controlsVisible by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var speed by remember { mutableFloatStateOf(1.0f) }
    var landscapeLocked by remember { mutableStateOf(false) }
    var gestureHudText by remember { mutableStateOf<String?>(null) }
    var showInfoDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var wasPlayingBeforeDialog by remember { mutableStateOf(false) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }

    val exoPlayer = remember {
        val dsFactory = VaultDataSource.HybridFactory(context, app.vaultCrypto)
        val renderersFactory = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(2500, 15000, 1000, 2000)
            .build()
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dsFactory))
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttrs, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    // Strict mutual exclusion with Audio Player!
    DisposableEffect(exoPlayer) {
        AudioPlayerController.pauseBecauseVideoStarted()
        AudioPlayerController.onAudioStartedCallback = {
            if (exoPlayer.isPlaying || exoPlayer.playWhenReady) exoPlayer.pause()
        }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing && AudioPlayerController.state.value.isPlaying) {
                    AudioPlayerController.pauseBecauseVideoStarted()
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                isPlaying = false
                Toast.makeText(context, "Playback error: ${error.errorCodeName}", Toast.LENGTH_SHORT).show()
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            AudioPlayerController.onAudioStartedCallback = null
            exoPlayer.removeListener(listener)
            exoPlayer.release()
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        exoPlayer.pause()
    }

    LaunchedEffect(currentItem.path) {
        AudioPlayerController.pauseBecauseVideoStarted()
        val uri = if (currentItem.vaultBlobPath != null) {
            VaultDataSource.buildVaultUri(currentItem.vaultBlobPath, currentItem.isVaultEncrypted)
        } else {
            Uri.fromFile(File(currentItem.path))
        }
        runCatching {
            exoPlayer.stop()
            exoPlayer.setMediaItem(MediaItem.fromUri(uri))
            exoPlayer.playbackParameters = PlaybackParameters(speed)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }.onFailure {
            Toast.makeText(context, "Unable to open video: ${it.message}", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            val playingNow = exoPlayer.isPlaying
            if (isPlaying != playingNow) isPlaying = playingNow
            val dur = exoPlayer.duration.coerceAtLeast(0L)
            if (durationMs != dur) durationMs = dur
            if (!isScrubbing && playingNow) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            delay(250L)
        }
    }

    LaunchedEffect(controlsVisible, isPlaying, isScrubbing, showInfoDialog, showDeleteDialog) {
        if (controlsVisible && isPlaying && !isScrubbing && !showInfoDialog && !showDeleteDialog) {
            delay(3800L)
            controlsVisible = false
        }
    }

    LaunchedEffect(gestureHudText) {
        if (gestureHudText != null) {
            delay(800L)
            gestureHudText = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { viewSize = it }
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    player = exoPlayer
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            }
        )

        // Tap to toggle UI + Vertical edge gestures for Brightness / Volume ONLY (no swipe-to-next!)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 64.dp, bottom = 136.dp)
                .pointerInput(currentItem.path) {
                    detectTapGestures(onTap = { controlsVisible = !controlsVisible })
                }
                .pointerInput(currentItem.path) {
                    var accumVol = 0f
                    detectVerticalDragGestures(
                        onDragStart = { accumVol = 0f },
                        onVerticalDrag = { change, dragAmount ->
                            val w = viewSize.width.coerceAtLeast(1)
                            val h = viewSize.height.coerceAtLeast(1)
                            if (change.position.x < w / 2f) {
                                val win = activity?.window ?: return@detectVerticalDragGestures
                                val attrs = win.attributes
                                val cur = if (attrs.screenBrightness < 0f) 0.5f else attrs.screenBrightness
                                val next = (cur - dragAmount / h).coerceIn(0.05f, 1.0f)
                                attrs.screenBrightness = next
                                win.attributes = attrs
                                gestureHudText = "Brightness ${(next * 100).toInt()}%"
                            } else {
                                accumVol += dragAmount
                                if (accumVol <= -36f || accumVol >= 36f) {
                                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                    val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    val step = if (accumVol < 0f) 1 else -1
                                    val nextVol = (curVol + step).coerceIn(0, maxVol)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                    gestureHudText = "Volume ${(nextVol * 100 / maxVol)}%"
                                    accumVol = 0f
                                }
                            }
                        }
                    )
                }
        )

        gestureHudText?.let { hud ->
            Surface(
                color = Color(0xCC0F172A),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Text(hud, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
            }
        }

        if (controlsVisible) {
            // Clean Top Bar: Back + Video Name ONLY!
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 8.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Text(
                    currentItem.name,
                    color = Color.White,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                )
            }

            // Bottom Controls: Slim Red-Dot Seek Bar + Perfectly Centered Play/Pause!
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000))))
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .align(Alignment.BottomCenter)
            ) {
                val activePos = if (isScrubbing) scrubPositionMs else positionMs
                val sliderFraction = if (durationMs > 0L) (activePos.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(formatDuration(activePos), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    RedDotSeekBar(
                        value = sliderFraction,
                        onValueChange = { frac ->
                            isScrubbing = true
                            scrubPositionMs = (frac * durationMs).toLong()
                        },
                        onValueChangeFinished = {
                            exoPlayer.seekTo(scrubPositionMs)
                            positionMs = scrubPositionMs
                            isScrubbing = false
                        },
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp)
                    )
                    Text(formatDuration(durationMs), color = Color(0xFFCBD5E1), fontSize = 12.sp)
                }

                Spacer(Modifier.height(6.dp))

                // Exact Symmetric Row:
                // Left (weight 1): [Info] [Delete] [Prev]
                // Dead Center:     [Play / Pause]
                // Right (weight 1): [Next] [Speed] [Rotate]
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                wasPlayingBeforeDialog = exoPlayer.isPlaying
                                exoPlayer.pause() // Automatically pauses video while Info is shown!
                                showInfoDialog = true
                            }
                        ) {
                            Icon(Icons.Filled.Info, contentDescription = "Info", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        IconButton(
                            onClick = {
                                wasPlayingBeforeDialog = exoPlayer.isPlaying
                                exoPlayer.pause()
                                showDeleteDialog = true
                            }
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = Color(0xFFF87171), modifier = Modifier.size(22.dp))
                        }
                        IconButton(
                            enabled = safeIndex > 0,
                            onClick = { currentIndex = (safeIndex - 1).coerceAtLeast(0) }
                        ) {
                            Icon(
                                Icons.Filled.SkipPrevious,
                                contentDescription = "Previous",
                                tint = if (safeIndex > 0) Color.White else Color.Gray,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    // Dead-center Play / Pause button
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFF0033)),
                        contentAlignment = Alignment.Center
                    ) {
                        IconButton(onClick = {
                            if (exoPlayer.isPlaying) {
                                exoPlayer.pause()
                            } else {
                                AudioPlayerController.pauseBecauseVideoStarted()
                                if (exoPlayer.playbackState == Player.STATE_IDLE || exoPlayer.playerError != null) {
                                    exoPlayer.prepare()
                                } else if (exoPlayer.playbackState == Player.STATE_ENDED) {
                                    exoPlayer.seekTo(0L)
                                }
                                exoPlayer.playWhenReady = true
                                exoPlayer.play()
                            }
                        }) {
                            Icon(
                                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = Color.White,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            enabled = safeIndex < playlist.lastIndex,
                            onClick = { currentIndex = (safeIndex + 1).coerceAtMost(playlist.lastIndex) }
                        ) {
                            Icon(
                                Icons.Filled.SkipNext,
                                contentDescription = "Next",
                                tint = if (safeIndex < playlist.lastIndex) Color.White else Color.Gray,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                        TextButton(
                            onClick = {
                                val speeds = listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f)
                                speed = speeds[(speeds.indexOf(speed) + 1) % speeds.size]
                                exoPlayer.playbackParameters = PlaybackParameters(speed)
                                gestureHudText = "Speed ${speed}x"
                            },
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            Text("${speed}x", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        IconButton(
                            onClick = {
                                landscapeLocked = !landscapeLocked
                                activity?.requestedOrientation = if (landscapeLocked) {
                                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                } else {
                                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                }
                                gestureHudText = if (landscapeLocked) "Landscape" else "Portrait"
                            }
                        ) {
                            Icon(
                                if (landscapeLocked) Icons.Filled.ScreenLockRotation else Icons.Filled.ScreenRotation,
                                contentDescription = "Orientation",
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    // Video Info Dialog (video paused while open!)
    if (showInfoDialog) {
        val vidFmt = exoPlayer.videoFormat
        var detailedProps by remember(currentItem.path) { mutableStateOf<com.raju.vaultx.data.media.DetailedMediaProps?>(null) }
        LaunchedEffect(currentItem.path) {
            detailedProps = com.raju.vaultx.data.media.MediaMetadataHelper.inspect(
                filePath = currentItem.path,
                fileSizeBytes = currentItem.sizeBytes,
                vaultBlobPath = currentItem.vaultBlobPath,
                isVaultEncrypted = currentItem.isVaultEncrypted,
                crypto = app.vaultCrypto
            )
        }
        AlertDialog(
            onDismissRequest = {
                showInfoDialog = false
                if (wasPlayingBeforeDialog) exoPlayer.play()
            },
            title = { Text("Video Info", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Name: ${currentItem.name}", fontSize = 13.sp)
                    Text("Size: ${formatSize(currentItem.sizeBytes)}", fontSize = 13.sp)
                    Text("Duration: ${formatDuration(durationMs)}", fontSize = 13.sp)
                    val w = detailedProps?.width?.takeIf { it > 0 } ?: (vidFmt?.width ?: 0)
                    val h = detailedProps?.height?.takeIf { it > 0 } ?: (vidFmt?.height ?: 0)
                    if (w > 0 && h > 0) {
                        val fpsStr = detailedProps?.fps?.takeIf { it > 0 }?.let { " ($it fps)" } ?: ""
                        Text("Resolution: $w × $h$fpsStr", fontSize = 13.sp)
                    }
                    detailedProps?.let { mp ->
                        if (mp.videoKbps > 0) Text("Video Bitrate: ${mp.videoKbps} kbps" + if (mp.videoCodec.isNotEmpty()) " (${mp.videoCodec})" else "", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        if (mp.audioKbps > 0) Text("Audio Bitrate: ${mp.audioKbps} kbps" + if (mp.audioCodec.isNotEmpty()) " (${mp.audioCodec})" else "", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        if (mp.overallKbps > 0) Text("Overall Bitrate: ${mp.overallKbps} kbps", fontSize = 12.5.sp)
                    }
                    Text("Modified: ${formatCompactDate(currentItem.lastModifiedMs)}", fontSize = 13.sp)
                    Text("Path: ${currentItem.path}", fontSize = 11.5.sp)
                }
            },
            confirmButton = {
                Button(onClick = {
                    showInfoDialog = false
                    if (wasPlayingBeforeDialog) exoPlayer.play()
                }) { Text("Close") }
            }
        )
    }

    // Video Delete Confirmation Dialog (advances to next video cleanly; exits only if 0 left!)
    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = {
                showDeleteDialog = false
                if (wasPlayingBeforeDialog) exoPlayer.play()
            },
            title = { Text("Delete Video?", fontWeight = FontWeight.Bold) },
            text = { Text("Permanently delete \"${currentItem.name}\"?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                    onClick = {
                        val toRemove = currentItem
                        showDeleteDialog = false
                        onDeleteVideo(toRemove)
                        playlist.removeAt(safeIndex)
                        onPlaylistUpdated(playlist.toList())
                        if (playlist.isEmpty()) {
                            onAllDeleted()
                        } else {
                            val nextIdx = safeIndex.coerceAtMost(playlist.lastIndex)
                            currentIndex = nextIdx
                            onIndexChanged(nextIdx)
                        }
                    }
                ) { Text("Delete", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showDeleteDialog = false
                    if (wasPlayingBeforeDialog) exoPlayer.play()
                }) { Text("Cancel") }
            }
        )
    }
}

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%02d:%02d", m, s)
}
