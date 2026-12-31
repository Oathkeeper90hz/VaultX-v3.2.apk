package com.raju.vaultx.ui.player

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.raju.vaultx.VaultXApp
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.data.fs.formatCompactDate
import com.raju.vaultx.data.fs.formatSize
import com.raju.vaultx.data.media.DetailedMediaProps
import com.raju.vaultx.data.media.MediaMetadataHelper
import com.raju.vaultx.service.media.VaultThumbRequest
import com.raju.vaultx.ui.vault.EnforceFlagSecureEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * First-tap enlarged scrollable Video Preview Gallery:
 * - Swipe left/right smoothly across all videos in the folder (or Private Vault)
 * - Shows crisp enlarged video frame thumbnail + center Play button
 * - Tapping the video or Play launches the full VideoPlayerScreen
 * - Pressing Back from VideoPlayerScreen returns right back to THIS scrollable gallery
 *   at the exact same video index!
 * - Includes Delete (confirmation -> moves to next video), Share, and Info (with exact kbps).
 */
@Composable
fun VideoPreviewPagerScreen(
    videos: List<FileItem>,
    currentIndex: Int,
    onIndexChanged: (Int) -> Unit,
    onPlayVideo: (index: Int) -> Unit,
    onDeleteVideo: (FileItem) -> Unit,
    onPlaylistUpdated: (List<FileItem>) -> Unit,
    onBack: () -> Unit
) {
    if (videos.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val context = LocalContext.current
    val app = context.applicationContext as VaultXApp
    val scope = rememberCoroutineScope()

    val safeInitIdx = currentIndex.coerceIn(0, videos.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitIdx) { videos.size }

    // Keep pager synchronized when returning from VideoPlayerScreen after Next/Prev/Delete!
    LaunchedEffect(currentIndex, videos.size) {
        val target = currentIndex.coerceIn(0, videos.lastIndex)
        if (pagerState.currentPage != target) {
            pagerState.scrollToPage(target)
        }
    }

    // Report page swipes back up so shared index stays exact
    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage in videos.indices) {
            onIndexChanged(pagerState.currentPage)
        }
    }

    val safePage = pagerState.currentPage.coerceIn(0, videos.lastIndex)
    val current = videos[safePage]

    if (current.vaultId != null) EnforceFlagSecureEffect()

    var showInfoDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var currentMeta by remember(current.path) { mutableStateOf<DetailedMediaProps?>(null) }

    LaunchedEffect(current.path) {
        delay(160L)
        currentMeta = MediaMetadataHelper.inspect(
            filePath = current.path,
            fileSizeBytes = current.sizeBytes,
            vaultBlobPath = current.vaultBlobPath,
            isVaultEncrypted = current.isVaultEncrypted,
            crypto = app.vaultCrypto
        )
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pagerState,
            key = { idx -> videos.getOrNull(idx)?.path ?: idx },
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1
        ) { page ->
            val item = videos.getOrNull(page) ?: return@HorizontalPager
            val thumbReq = remember(item.path, item.vaultBlobPath, item.isVaultEncrypted) {
                if (item.vaultBlobPath != null) {
                    ImageRequest.Builder(context)
                        .data(VaultThumbRequest(item.vaultBlobPath, item.isVaultEncrypted, isVideo = true))
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .memoryCachePolicy(CachePolicy.ENABLED)
                        .build()
                } else {
                    ImageRequest.Builder(context)
                        .data(File(item.path))
                        .build()
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { onPlayVideo(page) },
                contentAlignment = Alignment.Center
            ) {
                // Subtle placeholder icon behind thumbnail while loading
                Icon(
                    imageVector = Icons.Filled.Movie,
                    contentDescription = null,
                    tint = Color(0xFF334155),
                    modifier = Modifier.size(72.dp)
                )

                AsyncImage(
                    model = thumbReq,
                    contentDescription = item.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )

                // Dead-center Play button (clear visual cue that tapping again plays the video!)
                Box(
                    modifier = Modifier
                        .size(78.dp)
                        .clip(CircleShape)
                        .background(Color(0xB8000000))
                        .border(2.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.PlayArrow,
                        contentDescription = "Play video",
                        tint = Color.White,
                        modifier = Modifier.size(46.dp)
                    )
                }

                // Bottom metadata pill (duration + resolution if ready)
                if (page == safePage) {
                    val metaText = buildList {
                        currentMeta?.durationMs?.takeIf { it > 0L }?.let { add(formatDuration(it)) }
                        currentMeta?.let { mp ->
                            if (mp.width > 0 && mp.height > 0) add("${mp.width}×${mp.height}")
                        }
                        add("Tap to play")
                    }.joinToString(" • ")

                    Surface(
                        color = Color(0xAA0F172A),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 104.dp)
                    ) {
                        Text(
                            metaText,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        // Top Bar: Back + Name + Counter & Size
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
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to folder", tint = Color.White)
            }
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    current.name,
                    color = Color.White,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${safePage + 1} / ${videos.size} • ${formatSize(current.sizeBytes)}",
                    color = Color(0xFFCBD5E1),
                    fontSize = 11.5.sp
                )
            }
        }

        // Bottom Bar: Share | Info | Delete
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xDC000000))))
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .align(Alignment.BottomCenter),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (current.vaultId == null) {
                PreviewActionBtn(
                    icon = Icons.Filled.Share,
                    label = "Share",
                    tint = Color.White,
                    onClick = {
                        runCatching {
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(current.path))
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = current.mimeType.ifBlank { "video/*" }
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "Share video"))
                        }.onFailure {
                            Toast.makeText(context, "Unable to share video", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }

            PreviewActionBtn(
                icon = Icons.Filled.Info,
                label = "Info",
                tint = Color(0xFF38BDF8),
                onClick = { showInfoDialog = true }
            )

            PreviewActionBtn(
                icon = Icons.Filled.Delete,
                label = "Delete",
                tint = Color(0xFFF87171),
                onClick = { showDeleteConfirm = true }
            )
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Video?", fontWeight = FontWeight.Bold) },
            text = { Text("Permanently delete \"${current.name}\"?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                    onClick = {
                        val toDelete = current
                        val delIdx = safePage
                        showDeleteConfirm = false
                        onDeleteVideo(toDelete)

                        val nextList = videos.toMutableList().apply { removeAt(delIdx) }
                        onPlaylistUpdated(nextList)
                        if (nextList.isEmpty()) {
                            onBack()
                        } else {
                            val nextIdx = delIdx.coerceAtMost(nextList.lastIndex)
                            onIndexChanged(nextIdx)
                            scope.launch { pagerState.scrollToPage(nextIdx) }
                        }
                    }
                ) { Text("Delete", color = Color.White) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    if (showInfoDialog) {
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            title = { Text("Video Info", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Name: ${current.name}", fontSize = 13.sp)
                    Text("Size: ${formatSize(current.sizeBytes)}", fontSize = 13.sp)
                    currentMeta?.let { mp ->
                        if (mp.durationMs > 0L) Text("Duration: ${formatDuration(mp.durationMs)}", fontSize = 13.sp)
                        if (mp.width > 0 && mp.height > 0) {
                            val fpsStr = if (mp.fps > 0) " (${mp.fps} fps)" else ""
                            Text("Resolution: ${mp.width} × ${mp.height}$fpsStr", fontSize = 13.sp)
                        }
                        if (mp.videoKbps > 0) {
                            val est = if (mp.isEstimatedVideoBitrate) " (~est)" else ""
                            Text("Video Bitrate: ${mp.videoKbps} kbps$est" + if (mp.videoCodec.isNotEmpty()) " (${mp.videoCodec})" else "", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (mp.audioKbps > 0) {
                            Text("Audio Bitrate: ${mp.audioKbps} kbps" + if (mp.audioCodec.isNotEmpty()) " (${mp.audioCodec})" else "", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (mp.overallKbps > 0) Text("Overall Bitrate: ${mp.overallKbps} kbps", fontSize = 12.5.sp)
                    }
                    Text("Modified: ${formatCompactDate(current.lastModifiedMs)}", fontSize = 13.sp)
                    Text("Path: ${current.path}", fontSize = 11.5.sp)
                }
            },
            confirmButton = { Button(onClick = { showInfoDialog = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun PreviewActionBtn(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
    }
}
