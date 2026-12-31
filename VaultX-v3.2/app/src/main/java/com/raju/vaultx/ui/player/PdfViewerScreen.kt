package com.raju.vaultx.ui.player

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raju.vaultx.VaultXApp
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.ui.theme.LocalVxColors
import com.raju.vaultx.ui.vault.EnforceFlagSecureEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
private fun searchPdfPagesApi35(renderer: PdfRenderer, query: String): Map<Int, List<RectF>> {
    val map = LinkedHashMap<Int, List<RectF>>()
    synchronized(renderer) {
        for (idx in 0 until renderer.pageCount) {
            runCatching {
                renderer.openPage(idx).use { page ->
                    val matches = page.searchText(query)
                    if (matches.isNotEmpty()) {
                        val rects = mutableListOf<RectF>()
                        matches.forEach { m -> rects.addAll(m.bounds) }
                        if (rects.isNotEmpty()) map[idx] = rects
                    }
                }
            }
        }
    }
    return map
}

@Composable
fun PdfViewerScreen(item: FileItem, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as VaultXApp
    val vx = LocalVxColors.current
    val scope = rememberCoroutineScope()

    if (item.vaultId != null) EnforceFlagSecureEffect()

    var pageCount by remember { mutableIntStateOf(0) }
    var renderer by remember { mutableStateOf<PdfRenderer?>(null) }
    var pfd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var tempVaultFile by remember { mutableStateOf<File?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var scale by remember { mutableFloatStateOf(1f) }
    val listState = rememberLazyListState()

    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchNote by remember { mutableStateOf<String?>(null) }
    var matchRectsByPage by remember { mutableStateOf<Map<Int, List<RectF>>>(emptyMap()) }
    var matchedPageIndices by remember { mutableStateOf<List<Int>>(emptyList()) }
    var activeMatchPos by remember { mutableIntStateOf(0) }
    var searching by remember { mutableStateOf(false) }

    val currentPage by remember {
        derivedStateOf { (listState.firstVisibleItemIndex + 1).coerceAtMost(pageCount.coerceAtLeast(1)) }
    }

    LaunchedEffect(item.path, item.vaultBlobPath) {
        withContext(Dispatchers.IO) {
            runCatching {
                val targetFile = if (item.vaultBlobPath != null) {
                    val privTmp = File(context.noBackupFilesDir, "vx_pdf_${System.nanoTime()}.pdf")
                    if (item.isVaultEncrypted) app.vaultCrypto.decryptFile(File(item.vaultBlobPath), privTmp)
                    else File(item.vaultBlobPath).copyTo(privTmp, overwrite = true)
                    tempVaultFile = privTmp
                    privTmp
                } else File(item.path)
                val fd = ParcelFileDescriptor.open(targetFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val r = PdfRenderer(fd)
                pfd = fd
                renderer = r
                pageCount = r.pageCount
            }.onFailure { err -> errorMsg = "Cannot render PDF: ${err.message}" }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
            runCatching { tempVaultFile?.delete() }
        }
    }

    fun executeSearch(rawQuery: String) {
        val q = rawQuery.trim()
        val r = renderer ?: return
        if (q.isEmpty()) {
            matchRectsByPage = emptyMap()
            matchedPageIndices = emptyList()
            searchNote = null
            return
        }
        val asPage = q.toIntOrNull()
        if (asPage != null && asPage in 1..pageCount) {
            searchNote = "Jumped to page $asPage"
            scope.launch { listState.scrollToItem(asPage - 1) }
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            searching = true
            searchNote = null
            scope.launch {
                val found = withContext(Dispatchers.IO) { searchPdfPagesApi35(r, q) }
                matchRectsByPage = found
                matchedPageIndices = found.keys.toList().sorted()
                activeMatchPos = 0
                searching = false
                if (matchedPageIndices.isNotEmpty()) listState.scrollToItem(matchedPageIndices.first())
                else searchNote = "No matches found"
            }
        } else {
            searchNote = "Type page # to jump (text search requires Android 15+)"
        }
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF141820))) {
        Row(
            modifier = Modifier.fillMaxWidth().background(vx.topBarBg).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (searchOpen) {
                IconButton(onClick = {
                    searchOpen = false; searchQuery = ""; matchRectsByPage = emptyMap(); matchedPageIndices = emptyList(); searchNote = null
                }) { Icon(Icons.Filled.Close, contentDescription = "Close Search", tint = Color.White) }
                TextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it; executeSearch(it) },
                    placeholder = { Text("Search text or page #...", color = Color.White.copy(alpha = 0.65f), fontSize = 14.sp) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                    ),
                    modifier = Modifier.weight(1f)
                )
                if (matchedPageIndices.isNotEmpty()) {
                    Text("${activeMatchPos + 1}/${matchedPageIndices.size}", color = Color(0xFF38BDF8), fontSize = 12.sp)
                    IconButton(onClick = {
                        activeMatchPos = if (activeMatchPos > 0) activeMatchPos - 1 else matchedPageIndices.lastIndex
                        scope.launch { listState.scrollToItem(matchedPageIndices[activeMatchPos]) }
                    }) { Icon(Icons.Filled.KeyboardArrowUp, "Prev match", tint = Color.White) }
                    IconButton(onClick = {
                        activeMatchPos = (activeMatchPos + 1) % matchedPageIndices.size
                        scope.launch { listState.scrollToItem(matchedPageIndices[activeMatchPos]) }
                    }) { Icon(Icons.Filled.KeyboardArrowDown, "Next match", tint = Color.White) }
                }
            } else {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(item.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (pageCount > 0) Text("Page $currentPage / $pageCount", color = Color(0xFF94A3B8), fontSize = 11.sp)
                }
                if (scale > 1.05f) TextButton(onClick = { scale = 1f }) { Text("1x", color = Color(0xFF38BDF8), fontSize = 12.sp) }
                IconButton(onClick = { searchOpen = true }) { Icon(Icons.Filled.Search, "Search PDF", tint = Color.White) }
            }
        }

        if (searching) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        searchNote?.let { note ->
            Surface(color = Color(0xFF1E293B), modifier = Modifier.fillMaxWidth()) {
                Text(note, color = Color(0xFF93C5FD), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp))
            }
        }

        if (errorMsg != null) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) { Text(errorMsg!!, color = Color(0xFFF87171)) }
        } else if (renderer == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            Box(
                modifier = Modifier.fillMaxSize().navigationBarsPadding()
                    .pointerInput(Unit) { detectTransformGestures { _, _, zoom, _ -> scale = (scale * zoom).coerceIn(1f, 3.5f) } }
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale),
                    contentPadding = PaddingValues(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(pageCount) { pageIdx ->
                        PdfPageBitmapItem(renderer = renderer!!, pageIndex = pageIdx, highlights = matchRectsByPage[pageIdx].orEmpty())
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPageBitmapItem(renderer: PdfRenderer, pageIndex: Int, highlights: List<RectF>) {
    var bmp by remember(pageIndex, highlights.size) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(renderer, pageIndex, highlights) {
        bmp = withContext(Dispatchers.IO) {
            synchronized(renderer) {
                runCatching {
                    renderer.openPage(pageIndex).use { page ->
                        val targetW = 1080
                        val ratio = targetW.toFloat() / page.width.coerceAtLeast(1)
                        val targetH = (ratio * page.height).toInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(AndroidColor.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        if (highlights.isNotEmpty()) {
                            val c = AndroidCanvas(bitmap)
                            val paint = Paint().apply { color = AndroidColor.argb(110, 255, 235, 59); style = Paint.Style.FILL }
                            highlights.forEach { r ->
                                c.drawRect(r.left * ratio, r.top * ratio, r.right * ratio, r.bottom * ratio, paint)
                            }
                        }
                        bitmap
                    }
                }.getOrNull()
            }
        }
    }

    val loaded = bmp
    if (loaded != null) {
        Image(bitmap = loaded.asImageBitmap(), contentDescription = "Page ${pageIndex + 1}", contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth().background(Color.White))
    } else {
        Box(modifier = Modifier.fillMaxWidth().height(420.dp).background(Color(0xFF1F242D)), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp))
        }
    }
}
