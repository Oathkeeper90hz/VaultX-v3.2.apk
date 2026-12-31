package com.raju.vaultx.ui.player

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.data.fs.formatCompactDate
import com.raju.vaultx.data.fs.formatSize
import com.raju.vaultx.service.media.VaultThumbRequest
import com.raju.vaultx.ui.vault.EnforceFlagSecureEffect
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ImageViewerScreen(
    initialImages: List<FileItem>,
    initialIndex: Int,
    onMoveToVault: (FileItem) -> Unit,
    onDeleteImage: (FileItem) -> Unit,
    onBack: () -> Unit
) {
    val images = remember { mutableStateListOf<FileItem>().apply { addAll(initialImages) } }
    if (images.isEmpty()) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = initialIndex.coerceIn(0, images.lastIndex)) { images.size }
    val safePage = pagerState.currentPage.coerceIn(0, images.lastIndex)
    val current = images[safePage]

    if (current.vaultId != null) EnforceFlagSecureEffect()

    var rotationDeg by remember(current.path) { mutableFloatStateOf(0f) }
    var chromeVisible by remember { mutableStateOf(true) }
    var showInfoSheet by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    fun removeCurrentAndAdvance() {
        val idx = safePage
        images.removeAt(idx)
        if (images.isEmpty()) {
            onBack()
        } else {
            val nextPage = idx.coerceAtMost(images.lastIndex)
            scope.launch { pagerState.scrollToPage(nextPage) }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pagerState,
            key = { idx -> images.getOrNull(idx)?.path ?: idx },
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1
        ) { page ->
            val item = images.getOrNull(page) ?: return@HorizontalPager
            var scale by remember(item.path) { mutableFloatStateOf(1f) }
            var offset by remember(item.path) { mutableStateOf(Offset.Zero) }

            val req = remember(item.path, item.vaultBlobPath) {
                if (item.vaultBlobPath != null) {
                    ImageRequest.Builder(context)
                        .data(VaultThumbRequest(item.vaultBlobPath, item.isVaultEncrypted, isVideo = false))
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .build()
                } else {
                    ImageRequest.Builder(context).data(File(item.path)).build()
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(item.path) {
                        detectTapGestures(
                            onTap = { chromeVisible = !chromeVisible },
                            onDoubleTap = {
                                if (scale > 1.2f) { scale = 1f; offset = Offset.Zero }
                                else scale = 2.6f
                            }
                        )
                    }
                    .pointerInput(item.path) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            do {
                                val event = awaitPointerEvent()
                                val pointerCount = event.changes.count { it.pressed }
                                if (pointerCount >= 2 || scale > 1.05f) {
                                    val zoom = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                                    scale = nextScale
                                    offset = if (nextScale > 1.05f) offset + pan else Offset.Zero
                                    event.changes.forEach { it.consume() }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = req,
                    contentDescription = item.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                            rotationZ = if (page == safePage) rotationDeg else 0f
                        )
                )
            }
        }

        if (chromeVisible) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xAA000000))
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 6.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(current.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${safePage + 1} / ${images.size} • ${formatSize(current.sizeBytes)}", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                }
                IconButton(onClick = { rotationDeg = (rotationDeg + 90f) % 360f }) {
                    Icon(Icons.Filled.RotateRight, contentDescription = "Rotate", tint = Color.White)
                }
                IconButton(onClick = { showInfoSheet = true }) {
                    Icon(Icons.Filled.Info, contentDescription = "EXIF Info", tint = Color.White)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xAA000000))
                    .navigationBarsPadding()
                    .padding(vertical = 8.dp)
                    .align(Alignment.BottomCenter),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                if (current.vaultId == null) {
                    IconButton(onClick = {
                        runCatching {
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(current.path))
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = current.mimeType
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "Share image"))
                        }
                    }) { Icon(Icons.Filled.Share, contentDescription = "Share", tint = Color.White) }

                    IconButton(onClick = {
                        val movedItem = current
                        onMoveToVault(movedItem)
                        Toast.makeText(context, "Moved ${movedItem.name} to Private Vault", Toast.LENGTH_SHORT).show()
                        removeCurrentAndAdvance()
                    }) { Icon(Icons.Filled.Lock, contentDescription = "Move to Vault", tint = Color(0xFF2DD4BF)) }
                }
                IconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = Color(0xFFF87171))
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Image?", fontWeight = FontWeight.Bold) },
            text = { Text("Permanently delete \"${current.name}\"?") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                    onClick = {
                        val target = current
                        showDeleteConfirm = false
                        onDeleteImage(target)
                        removeCurrentAndAdvance()
                    }
                ) { Text("Delete", color = Color.White) }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } }
        )
    }

    if (showInfoSheet) {
        val exifLines = remember(current.path) {
            if (current.vaultId != null) {
                listOf("Location: Isolated Private Vault", "Encryption: ${if (current.isVaultEncrypted) "AES-256-GCM" else "Fast Isolated"}")
            } else {
                runCatching {
                    val exif = ExifInterface(current.path)
                    listOfNotNull(
                        exif.getAttribute(ExifInterface.TAG_IMAGE_WIDTH)?.let { w ->
                            val h = exif.getAttribute(ExifInterface.TAG_IMAGE_LENGTH) ?: "?"
                            "Resolution: $w × $h"
                        },
                        exif.getAttribute(ExifInterface.TAG_MAKE)?.let { mk ->
                            val mdl = exif.getAttribute(ExifInterface.TAG_MODEL).orEmpty()
                            "Camera: $mk $mdl"
                        },
                        exif.getAttribute(ExifInterface.TAG_DATETIME)?.let { "Captured: $it" }
                    )
                }.getOrDefault(emptyList())
            }
        }
        AlertDialog(
            onDismissRequest = { showInfoSheet = false },
            title = { Text("Image Info & EXIF", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Name: ${current.name}", fontSize = 13.sp)
                    Text("Size: ${formatSize(current.sizeBytes)}", fontSize = 13.sp)
                    Text("Modified: ${formatCompactDate(current.lastModifiedMs)}", fontSize = 13.sp)
                    exifLines.forEach { Text(it, fontSize = 13.sp) }
                }
            },
            confirmButton = { Button(onClick = { showInfoSheet = false }) { Text("Close") } }
        )
    }
}
