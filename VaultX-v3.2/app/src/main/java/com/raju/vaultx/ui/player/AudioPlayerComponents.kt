package com.raju.vaultx.ui.player

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.service.media.AudioArtRequest
import com.raju.vaultx.service.media.AudioPlayMode
import com.raju.vaultx.service.media.AudioPlayerController
import com.raju.vaultx.service.media.AudioPlayerState
import com.raju.vaultx.ui.components.RedDotSeekBar
import com.raju.vaultx.ui.dialogs.FilePropertiesDialog
import com.raju.vaultx.ui.theme.LocalVxColors
import java.io.File

@Composable
private fun SongArtworkBox(item: FileItem, size: Dp, cornerRadius: Dp) {
    val context = LocalContext.current
    val artReq = remember(item.path, item.vaultBlobPath, item.isVaultEncrypted) {
        ImageRequest.Builder(context)
            .data(AudioArtRequest(item.path, item.vaultBlobPath, item.isVaultEncrypted))
            .diskCachePolicy(if (item.vaultBlobPath != null) CachePolicy.DISABLED else CachePolicy.ENABLED)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .size(512)
            .build()
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(Brush.linearGradient(listOf(Color(0xFF0F3D3E), Color(0xFF1E293B)))),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Filled.MusicNote, contentDescription = null, tint = Color(0xFF2DD4BF), modifier = Modifier.size(size * 0.48f))
        AsyncImage(model = artReq, contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

private fun playModeIconAndTint(mode: AudioPlayMode): Pair<ImageVector, Color> = when (mode) {
    AudioPlayMode.PLAY_ONCE -> Icons.Filled.TrendingFlat to Color(0xFF94A3B8)
    AudioPlayMode.LOOP_ALL -> Icons.Filled.Repeat to Color(0xFF2DD4BF)
    AudioPlayMode.LOOP_ONE -> Icons.Filled.RepeatOne to Color(0xFF38BDF8)
    AudioPlayMode.SHUFFLE -> Icons.Filled.Shuffle to Color(0xFFF59E0B)
}

@Composable
fun PersistentAudioMiniPlayer(
    state: AudioPlayerState,
    onExpandFullPlayer: () -> Unit
) {
    val item = state.currentItem ?: return
    val context = LocalContext.current
    val vx = LocalVxColors.current
    val posState by AudioPlayerController.positionState.collectAsState()
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableLongStateOf(0L) }

    val activePos = if (isScrubbing) scrubMs else posState.positionMs
    val progress = if (posState.durationMs > 0L) (activePos.toFloat() / posState.durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val (modeIcon, modeTint) = playModeIconAndTint(state.playMode)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Surface(
            color = vx.topBarBg,
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 8.dp,
            shadowElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .border(0.75.dp, Color(0xFF2DD4BF).copy(alpha = 0.32f), RoundedCornerShape(16.dp))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.clickable(onClick = onExpandFullPlayer), contentAlignment = Alignment.Center) {
                    SongArtworkBox(item = item, size = 56.dp, cornerRadius = 12.dp)
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable(onClick = onExpandFullPlayer),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            item.name.substringBeforeLast('.'),
                            color = Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("${formatDuration(activePos)}/${formatDuration(posState.durationMs)}", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                    }
                    RedDotSeekBar(
                        value = progress,
                        onValueChange = { f -> isScrubbing = true; scrubMs = (f * posState.durationMs).toLong() },
                        onValueChangeFinished = { AudioPlayerController.seekTo(scrubMs); isScrubbing = false },
                        trackHeight = 3.dp,
                        thumbRadius = 6.dp,
                        modifier = Modifier.height(20.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { AudioPlayerController.previous(context) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Filled.SkipPrevious, contentDescription = "Back", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = { AudioPlayerController.togglePlayPause(context) }, modifier = Modifier.size(34.dp)) {
                            Icon(if (state.isPlaying) Icons.Filled.PauseCircle else Icons.Filled.PlayCircle, contentDescription = "Play/Pause", tint = Color(0xFFFF0033), modifier = Modifier.size(30.dp))
                        }
                        IconButton(onClick = { AudioPlayerController.next(context) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Filled.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        IconButton(
                            onClick = {
                                val nextMode = AudioPlayerController.cyclePlayMode()
                                Toast.makeText(context, nextMode.label, Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(modeIcon, contentDescription = state.playMode.label, tint = modeTint, modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { AudioPlayerController.stopAndClear(context) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color(0xFF94A3B8), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FullAudioPlayerScreen(
    state: AudioPlayerState,
    onCutAudio: (FileItem) -> Unit,
    onCollapse: () -> Unit
) {
    val item = state.currentItem
    if (item == null) {
        LaunchedEffect(Unit) { onCollapse() }
        return
    }
    val context = LocalContext.current
    val posState by AudioPlayerController.positionState.collectAsState()
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubMs by remember { mutableLongStateOf(0L) }
    var showQueue by remember { mutableStateOf(false) }
    var showHeadphoneSettings by remember { mutableStateOf(false) }
    var showEqualizer by remember { mutableStateOf(false) }
    var showSleepTimer by remember { mutableStateOf(false) }
    var showProps by remember { mutableStateOf(false) }
    val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0E222A), Color(0xFF0C1016), Color(0xFF090C10))))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onCollapse) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Minimize", tint = Color.White, modifier = Modifier.size(30.dp))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    Text(
                        if (state.isVaultSession) "PRIVATE VAULT AUDIO" else "NOW PLAYING",
                        color = Color(0xFF2DD4BF),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        when {
                            state.sleepRemainingSec > 0L -> "Sleep in ${formatDuration(state.sleepRemainingSec * 1000L)}"
                            state.sleepEndOfTrack -> "Sleep at end of track"
                            else -> "Track ${state.currentIndex + 1} of ${state.queue.size}"
                        },
                        color = if (state.hasSleepTimer) Color(0xFFF59E0B) else Color(0xFF94A3B8),
                        fontSize = 11.5.sp
                    )
                }
                IconButton(onClick = { showHeadphoneSettings = true }) {
                    Icon(Icons.Filled.Headphones, contentDescription = "Headphones", tint = Color.White)
                }
                IconButton(onClick = { showQueue = !showQueue }) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue", tint = if (showQueue) Color(0xFF2DD4BF) else Color.White)
                }
            }

            if (showQueue) {
                Text("Playing Queue (${state.queue.size} songs)", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    itemsIndexed(state.queue, key = { idx, f -> "${f.path}_$idx" }) { idx, track ->
                        val active = idx == state.currentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) Color(0x282DD4BF) else Color.Transparent)
                                .clickable { AudioPlayerController.playAtIndex(context, idx) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SongArtworkBox(track, size = 40.dp, cornerRadius = 8.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(track.name.substringBeforeLast('.'), color = if (active) Color(0xFF2DD4BF) else Color.White, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.formattedSize, color = Color(0xFF94A3B8), fontSize = 11.sp)
                            }
                            if (active) Icon(Icons.Filled.GraphicEq, null, tint = Color(0xFF2DD4BF), modifier = Modifier.size(20.dp))
                        }
                    }
                }
            } else {
                Spacer(Modifier.weight(0.5f))
                SongArtworkBox(item = item, size = 240.dp, cornerRadius = 24.dp)
                Spacer(Modifier.weight(0.5f))
                Text(item.name.substringBeforeLast('.'), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                Spacer(Modifier.height(4.dp))
                Text(if (item.vaultId != null) "VaultX Private Audio" else (File(item.path).parentFile?.name ?: "Local Audio"), color = Color(0xFF94A3B8), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                state.errorText?.let { err ->
                    Spacer(Modifier.height(6.dp))
                    Text(err, color = Color(0xFFF87171), fontSize = 12.sp)
                }
                Spacer(Modifier.height(14.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PlayerChipBtn(Icons.Filled.Equalizer, "EQ", state.eqEnabled) { showEqualizer = true }
                PlayerChipBtn(Icons.Filled.Bedtime, if (state.hasSleepTimer) "Timer ON" else "Sleep", state.hasSleepTimer) { showSleepTimer = true }
                if (item.vaultId == null) {
                    PlayerChipBtn(Icons.Filled.ContentCut, "Cut", false) { onCutAudio(item) }
                }
                PlayerChipBtn(Icons.Filled.Info, "kbps/Info", false) { showProps = true }
            }

            val activePos = if (isScrubbing) scrubMs else posState.positionMs
            val frac = if (posState.durationMs > 0L) (activePos.toFloat() / posState.durationMs.toFloat()).coerceIn(0f, 1f) else 0f
            RedDotSeekBar(
                value = frac,
                onValueChange = { f -> isScrubbing = true; scrubMs = (f * posState.durationMs).toLong() },
                onValueChangeFinished = { AudioPlayerController.seekTo(scrubMs); isScrubbing = false }
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatDuration(activePos), color = Color(0xFFCBD5E1), fontSize = 12.sp)
                Text(formatDuration(posState.durationMs), color = Color(0xFF94A3B8), fontSize = 12.sp)
            }

            Spacer(Modifier.height(12.dp))

            val (modeIcon, modeTint) = playModeIconAndTint(state.playMode)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = {
                    val nextMode = AudioPlayerController.cyclePlayMode()
                    Toast.makeText(context, "Mode: ${nextMode.label}", Toast.LENGTH_SHORT).show()
                }) {
                    Icon(modeIcon, contentDescription = state.playMode.label, tint = modeTint, modifier = Modifier.size(26.dp))
                }
                IconButton(onClick = { AudioPlayerController.previous(context) }) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(36.dp))
                }
                Box(
                    modifier = Modifier.size(66.dp).clip(CircleShape).background(Color(0xFFFF0033)),
                    contentAlignment = Alignment.Center
                ) {
                    IconButton(onClick = { AudioPlayerController.togglePlayPause(context) }) {
                        Icon(if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = "Play/Pause", tint = Color.White, modifier = Modifier.size(38.dp))
                    }
                }
                IconButton(onClick = { AudioPlayerController.next(context) }) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(36.dp))
                }
                TextButton(
                    onClick = {
                        val next = speeds[(speeds.indexOf(state.speed) + 1) % speeds.size]
                        AudioPlayerController.setSpeed(next)
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp)
                ) { Text("${state.speed}x", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold, fontSize = 13.sp) }
            }

            Spacer(Modifier.height(6.dp))
            Text("Mode: ${state.playMode.label}", color = Color(0xFF94A3B8), fontSize = 11.5.sp)
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showEqualizer) {
        LaunchedEffect(Unit) { AudioPlayerController.ensureEqualizerAttached() }
        AlertDialog(
            onDismissRequest = { showEqualizer = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Equalizer", fontWeight = FontWeight.Bold)
                    if (state.eqAvailable) Switch(checked = state.eqEnabled, onCheckedChange = { AudioPlayerController.setEqEnabled(it) })
                }
            },
            text = {
                if (!state.eqAvailable || state.eqBands.isEmpty()) {
                    Text("Start playing a song first (or this device does not expose a hardware AudioFX Equalizer).", fontSize = 13.sp)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (state.eqPresets.isNotEmpty()) {
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                state.eqPresets.forEachIndexed { idx, presetName ->
                                    FilterChip(selected = state.eqSelectedPreset == idx, onClick = { AudioPlayerController.applyEqPreset(idx) }, label = { Text(presetName, fontSize = 11.sp) })
                                }
                            }
                        }
                        state.eqBands.forEach { band ->
                            val dbVal = band.levelMb / 100
                            Column {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(band.centerFreqLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text("${if (dbVal >= 0) "+" else ""}$dbVal dB", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.primary)
                                }
                                Slider(
                                    value = band.levelMb.toFloat(),
                                    onValueChange = { v -> AudioPlayerController.setEqBandLevel(band.index, v.toInt().toShort()) },
                                    valueRange = state.eqMinLevelMb.toFloat()..state.eqMaxLevelMb.toFloat(),
                                    enabled = state.eqEnabled
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { showEqualizer = false }) { Text("Done") } }
        )
    }

    if (showSleepTimer) {
        AlertDialog(
            onDismissRequest = { showSleepTimer = false },
            title = { Text("Audio Sleep Timer", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Auto-pauses with a smooth 10-second fade-out.", fontSize = 12.5.sp)
                    listOf(5, 10, 15, 30, 45, 60).forEach { mins ->
                        OutlinedButton(
                            onClick = {
                                AudioPlayerController.setSleepTimerMinutes(mins)
                                showSleepTimer = false
                                Toast.makeText(context, "Sleep timer set: ${mins}m", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("$mins minutes") }
                    }
                    OutlinedButton(
                        onClick = {
                            AudioPlayerController.setSleepEndOfTrack()
                            showSleepTimer = false
                            Toast.makeText(context, "Will pause at end of this track", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("End of current track") }
                    if (state.hasSleepTimer) {
                        Button(
                            onClick = { AudioPlayerController.cancelSleepTimer(); showSleepTimer = false },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Cancel Sleep Timer", color = Color.White) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSleepTimer = false }) { Text("Close") } }
        )
    }

    if (showProps) FilePropertiesDialog(item = item, onDismiss = { showProps = false })

    if (showHeadphoneSettings) {
        AlertDialog(
            onDismissRequest = { showHeadphoneSettings = false },
            title = { Text("Headphone Tap Gestures", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("• Single tap: Play / Pause", fontSize = 13.sp)
                    Text("• Double tap: Forward / Backward (or Next/Prev)", fontSize = 13.sp)
                    Text("• Triple tap: Increase / Decrease Volume", fontSize = 13.sp)
                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("Double-tap seeks ±10s", fontSize = 13.sp)
                            Text("Off = Next / Previous song", fontSize = 11.sp)
                        }
                        Switch(checked = state.doubleTapSeeks, onCheckedChange = { AudioPlayerController.setDoubleTapSeeks(it) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("Triple-tap increases Volume", fontSize = 13.sp)
                            Text("Off = Triple-tap decreases Volume", fontSize = 11.sp)
                        }
                        Switch(checked = state.tripleTapVolumeUp, onCheckedChange = { AudioPlayerController.setTripleTapVolumeUp(it) })
                    }
                }
            },
            confirmButton = { Button(onClick = { showHeadphoneSettings = false }) { Text("Done") } }
        )
    }
}

@Composable
private fun PlayerChipBtn(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (active) Color(0x332DD4BF) else Color(0x22FFFFFF),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(icon, contentDescription = label, tint = if (active) Color(0xFF2DD4BF) else Color.White, modifier = Modifier.size(16.dp))
            Text(label, color = if (active) Color(0xFF2DD4BF) else Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
        }
    }
}
