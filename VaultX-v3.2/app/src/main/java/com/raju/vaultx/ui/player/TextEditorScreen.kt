package com.raju.vaultx.ui.player

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.raju.vaultx.VaultXApp
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.ui.theme.LocalVxColors
import com.raju.vaultx.ui.vault.EnforceFlagSecureEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private fun findMatchOffsets(text: String, query: String): List<Int> {
    if (query.isBlank()) return emptyList()
    val out = mutableListOf<Int>()
    var idx = 0
    while (idx < text.length && out.size < 500) {
        val hit = text.indexOf(query, idx, ignoreCase = true)
        if (hit < 0) break
        out.add(hit)
        idx = hit + query.length.coerceAtLeast(1)
    }
    return out
}

@Composable
fun TextEditorScreen(item: FileItem, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as VaultXApp
    val vx = LocalVxColors.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    if (item.vaultId != null) EnforceFlagSecureEffect()

    var textContent by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var dirty by remember { mutableStateOf(false) }

    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var matchIdx by remember { mutableIntStateOf(0) }

    val matchOffsets = remember(textContent, searchQuery, searchOpen) {
        if (searchOpen && searchQuery.isNotBlank()) findMatchOffsets(textContent, searchQuery) else emptyList()
    }

    LaunchedEffect(matchOffsets, matchIdx) {
        if (matchOffsets.isNotEmpty() && textContent.isNotEmpty()) {
            val safePos = matchOffsets[matchIdx.coerceIn(0, matchOffsets.lastIndex)]
            val frac = safePos.toFloat() / textContent.length.toFloat()
            scrollState.animateScrollTo((frac * scrollState.maxValue).toInt())
        }
    }

    LaunchedEffect(item.path, item.vaultId) {
        loading = true
        textContent = if (item.vaultId != null) {
            app.vaultRepo.readVaultText(item.vaultId).getOrDefault("")
        } else {
            withContext(Dispatchers.IO) { runCatching { File(item.path).readText(Charsets.UTF_8) }.getOrDefault("") }
        }
        loading = false
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier.fillMaxWidth().background(if (item.vaultId != null) Color(0xFF0E2927) else vx.topBarBg).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (searchOpen) {
                IconButton(onClick = { searchOpen = false; searchQuery = "" }) {
                    Icon(Icons.Filled.Close, contentDescription = "Close Search", tint = Color.White)
                }
                TextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it; matchIdx = 0 },
                    placeholder = { Text("Search inside file...", color = Color.White.copy(alpha = 0.65f), fontSize = 14.sp) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                    ),
                    modifier = Modifier.weight(1f)
                )
                if (matchOffsets.isNotEmpty()) {
                    Text("${matchIdx + 1}/${matchOffsets.size}", color = Color(0xFF38BDF8), fontSize = 12.sp)
                    IconButton(onClick = { matchIdx = if (matchIdx > 0) matchIdx - 1 else matchOffsets.lastIndex }) {
                        Icon(Icons.Filled.KeyboardArrowUp, "Prev", tint = Color.White)
                    }
                    IconButton(onClick = { matchIdx = (matchIdx + 1) % matchOffsets.size }) {
                        Icon(Icons.Filled.KeyboardArrowDown, "Next", tint = Color.White)
                    }
                }
            } else {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(item.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (item.vaultId != null) "Private Vault Editor" else item.formattedSize, color = Color(0xFF94A3B8), fontSize = 11.sp)
                }
                IconButton(onClick = { searchOpen = true }) { Icon(Icons.Filled.Search, "Search in file", tint = Color.White) }
                IconButton(
                    enabled = dirty,
                    onClick = {
                        scope.launch {
                            val res = if (item.vaultId != null) app.vaultRepo.writeVaultText(item.vaultId, textContent)
                            else withContext(Dispatchers.IO) { runCatching { File(item.path).writeText(textContent, Charsets.UTF_8) } }
                            if (res.isSuccess) {
                                dirty = false
                                Toast.makeText(context, "Saved ${item.name}", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Save failed: ${res.exceptionOrNull()?.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                ) { Icon(Icons.Filled.Save, "Save", tint = if (dirty) Color(0xFF4ADE80) else Color.Gray) }
            }
        }

        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else {
            Box(modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().verticalScroll(scrollState).padding(14.dp)) {
                if (searchOpen && searchQuery.isNotBlank()) {
                    val annotated = remember(textContent, searchQuery, matchOffsets, matchIdx) {
                        buildAnnotatedString {
                            append(textContent)
                            val qLen = searchQuery.length
                            matchOffsets.forEachIndexed { i, start ->
                                val bg = if (i == matchIdx) Color(0xFFFF9800) else Color(0x66FFEB3B)
                                addStyle(SpanStyle(background = bg, color = Color.Black), start, (start + qLen).coerceAtMost(textContent.length))
                            }
                        }
                    }
                    Text(annotated, color = vx.primaryText, fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 21.sp)
                } else {
                    BasicTextField(
                        value = textContent,
                        onValueChange = { textContent = it; dirty = true },
                        textStyle = TextStyle(color = vx.primaryText, fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 21.sp),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxSize().defaultMinSize(minHeight = 400.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun GenericFileViewerScreen(item: FileItem, onBack: () -> Unit) {
    val context = LocalContext.current
    val vx = LocalVxColors.current
    val scrollState = rememberScrollState()
    var previewText by remember { mutableStateOf("Loading file preview...") }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var matchIdx by remember { mutableIntStateOf(0) }

    val matchOffsets = remember(previewText, searchQuery, searchOpen) {
        if (searchOpen && searchQuery.isNotBlank()) findMatchOffsets(previewText, searchQuery) else emptyList()
    }

    LaunchedEffect(matchOffsets, matchIdx) {
        if (matchOffsets.isNotEmpty() && previewText.isNotEmpty()) {
            val safePos = matchOffsets[matchIdx.coerceIn(0, matchOffsets.lastIndex)]
            val frac = safePos.toFloat() / previewText.length.toFloat()
            scrollState.animateScrollTo((frac * scrollState.maxValue).toInt())
        }
    }

    LaunchedEffect(item.path) {
        previewText = withContext(Dispatchers.IO) {
            runCatching {
                val f = File(item.path)
                val maxRead = minOf(f.length(), 65_536L).toInt()
                val buf = ByteArray(maxRead)
                f.inputStream().use { it.read(buf) }
                val printable = buf.count { b ->
                    val c = b.toInt() and 0xFF
                    c == 9 || c == 10 || c == 13 || c in 32..126
                }
                if (maxRead > 0 && printable.toFloat() / maxRead.toFloat() >= 0.70f) {
                    String(buf, Charsets.UTF_8)
                } else {
                    val sb = StringBuilder("Binary File Preview (first ${minOf(maxRead, 512)} bytes):\n\n")
                    val show = minOf(maxRead, 512)
                    for (offset in 0 until show step 16) {
                        val end = minOf(offset + 16, show)
                        sb.append(String.format("%04X: ", offset))
                        for (i in offset until end) sb.append(String.format("%02X ", buf[i]))
                        sb.append("\n")
                    }
                    sb.toString()
                }
            }.getOrElse { "Unable to inspect file: ${it.message}" }
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier.fillMaxWidth().background(vx.topBarBg).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (searchOpen) {
                IconButton(onClick = { searchOpen = false; searchQuery = "" }) {
                    Icon(Icons.Filled.Close, "Close Search", tint = Color.White)
                }
                TextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it; matchIdx = 0 },
                    placeholder = { Text("Search preview...", color = Color.White.copy(alpha = 0.65f), fontSize = 14.sp) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent
                    ),
                    modifier = Modifier.weight(1f)
                )
                if (matchOffsets.isNotEmpty()) {
                    Text("${matchIdx + 1}/${matchOffsets.size}", color = Color(0xFF38BDF8), fontSize = 12.sp)
                    IconButton(onClick = { matchIdx = if (matchIdx > 0) matchIdx - 1 else matchOffsets.lastIndex }) {
                        Icon(Icons.Filled.KeyboardArrowUp, "Prev", tint = Color.White)
                    }
                    IconButton(onClick = { matchIdx = (matchIdx + 1) % matchOffsets.size }) {
                        Icon(Icons.Filled.KeyboardArrowDown, "Next", tint = Color.White)
                    }
                }
            } else {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                Column(Modifier.weight(1f)) {
                    Text(item.name, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${item.formattedSize} • ${item.mimeType}", color = Color(0xFF94A3B8), fontSize = 11.sp, maxLines = 1)
                }
                IconButton(onClick = { searchOpen = true }) { Icon(Icons.Filled.Search, "Search", tint = Color.White) }
                if (item.vaultId == null) {
                    IconButton(onClick = {
                        runCatching {
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(item.path))
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, item.mimeType)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Open ${item.name}"))
                        }.onFailure {
                            Toast.makeText(context, "No external app installed for this format", Toast.LENGTH_SHORT).show()
                        }
                    }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "Open externally", tint = Color(0xFF38BDF8)) }
                }
            }
        }

        Column(modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().verticalScroll(scrollState).padding(14.dp)) {
            if (searchOpen && searchQuery.isNotBlank()) {
                val annotated = remember(previewText, searchQuery, matchOffsets, matchIdx) {
                    buildAnnotatedString {
                        append(previewText)
                        val qLen = searchQuery.length
                        matchOffsets.forEachIndexed { i, start ->
                            val bg = if (i == matchIdx) Color(0xFFFF9800) else Color(0x66FFEB3B)
                            addStyle(SpanStyle(background = bg, color = Color.Black), start, (start + qLen).coerceAtMost(previewText.length))
                        }
                    }
                }
                Text(annotated, color = vx.primaryText, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, lineHeight = 19.sp)
            } else {
                Text(previewText, color = vx.primaryText, fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, lineHeight = 19.sp)
            }
        }
    }
}
