package com.raju.vaultx.ui.dialogs

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raju.vaultx.VaultXApp
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.data.media.MediaMetadataHelper
import com.raju.vaultx.data.media.PdfPageMode
import com.raju.vaultx.data.security.ApkForensicScanner
import com.raju.vaultx.data.security.SecurityScanResult
import com.raju.vaultx.ui.player.formatDuration
import com.raju.vaultx.ui.theme.LocalVxColors

@Composable
fun CompressZipDialog(
    defaultName: String,
    onCreateZip: (zipName: String, password: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(defaultName) }
    var usePassword by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Compress to ZIP", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Archive name (.zip)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Password-Protect (AES-256)", fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                        Text("Encrypt files before sharing outside VaultX", fontSize = 11.sp)
                    }
                    Switch(checked = usePassword, onCheckedChange = { usePassword = it })
                }
                if (usePassword) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("ZIP Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && (!usePassword || password.isNotEmpty()),
                onClick = {
                    val pw = if (usePassword && password.isNotEmpty()) password else null
                    onCreateZip(name.trim(), pw)
                    onDismiss()
                }
            ) { Text("Create ZIP") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ZipPasswordPromptDialog(
    archiveName: String,
    errorText: String? = null,
    onSubmitPassword: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var pwd by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Lock, null, tint = Color(0xFFF59E0B)) },
        title = { Text("Encrypted Archive", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Enter password for \"$archiveName\":", fontSize = 13.sp)
                if (!errorText.isNullOrBlank()) Text(errorText, color = Color(0xFFEF4444), fontSize = 12.sp)
                OutlinedTextField(value = pwd, onValueChange = { pwd = it }, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button(enabled = pwd.isNotEmpty(), onClick = { onSubmitPassword(pwd); onDismiss() }) { Text("Unlock") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ZipScanPromptDialog(
    archiveName: String,
    onScanFirst: () -> Unit,
    onExtractWithoutScan: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Security, null, tint = Color(0xFF38BDF8)) },
        title = { Text("Scan Before Unzipping?", fontWeight = FontWeight.Bold) },
        text = {
            Text(
                "Would you like VaultX to scan \"$archiveName\" first for Zip-Slip paths, disguised malware headers, zip bombs, and deep-inspect any APKs inside?",
                fontSize = 13.5.sp
            )
        },
        confirmButton = { Button(onClick = { onDismiss(); onScanFirst() }) { Text("Scan First") } },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onDismiss(); onExtractWithoutScan() }) { Text("Extract Only") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

@Composable
fun SecurityReportDialog(
    result: SecurityScanResult?,
    scanningMessage: String?,
    showExtractAfterScan: Boolean,
    onProceedExtract: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val vx = LocalVxColors.current

    if (scanningMessage != null && result == null) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Deep Security Scan...", fontWeight = FontWeight.Bold) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(30.dp))
                    Text(scanningMessage, fontSize = 13.sp)
                }
            },
            confirmButton = {}
        )
        return
    }

    if (result == null) return

    val title: String
    val riskScore: Int
    val riskLevel: com.raju.vaultx.data.security.RiskLevel
    val fullText: String
    when (result) {
        is SecurityScanResult.Apk -> {
            title = result.title; riskScore = result.score; riskLevel = result.level; fullText = result.text
        }
        is SecurityScanResult.Archive -> {
            title = result.title; riskScore = result.score; riskLevel = result.level; fullText = result.text
        }
    }
    val badgeColor = Color(riskLevel.colorHex)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Filled.Shield, null, tint = badgeColor, modifier = Modifier.size(26.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("Risk Score: $riskScore / 100 (${riskLevel.label})", color = badgeColor, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 310.dp).border(1.dp, vx.dividerColor, RoundedCornerShape(10.dp))
                ) {
                    Text(
                        fullText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.5.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier.verticalScroll(rememberScrollState()).padding(10.dp)
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("VaultX Security Report", fullText))
                            Toast.makeText(context, "Copied report! Paste into any AI to inspect.", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Copy for AI", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            val res = ApkForensicScanner.saveReportToDownloads(fullText, title)
                            val msg = res.fold(
                                onSuccess = { "Saved to Downloads/VaultX_Reports/${it.name}" },
                                onFailure = { "Save failed: ${it.message}" }
                            )
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Filled.Save, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Save .txt", fontSize = 12.sp)
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showExtractAfterScan) {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = if (riskScore >= 45) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary),
                        onClick = { onDismiss(); onProceedExtract() }
                    ) { Text(if (riskScore >= 45) "Extract Anyway" else "Extract Now", color = Color.White) }
                }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

@Composable
fun ImageToPdfDialog(
    selectedImages: List<FileItem>,
    onGeneratePdf: (orderedImages: List<FileItem>, fileName: String, pageMode: PdfPageMode) -> Unit,
    onDismiss: () -> Unit
) {
    val ordered = remember { mutableStateListOf<FileItem>().apply { addAll(selectedImages) } }
    var fileName by remember { mutableStateOf("VaultX_Images_${System.currentTimeMillis() % 10000}.pdf") }
    var pageMode by remember { mutableStateOf(PdfPageMode.A4_PORTRAIT) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Images to PDF (${ordered.size} pages)", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = fileName, onValueChange = { fileName = it }, label = { Text("PDF filename") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PdfPageMode.entries.forEach { m ->
                        FilterChip(selected = pageMode == m, onClick = { pageMode = m }, label = { Text(m.label, fontSize = 11.5.sp) })
                    }
                }
                Text("Page Order (use arrows to reorder):", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                LazyColumn(modifier = Modifier.heightIn(max = 200.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(ordered, key = { _, it -> it.path }) { idx, img ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${idx + 1}. ${img.name}", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (idx > 0) {
                                IconButton(onClick = { val itm = ordered.removeAt(idx); ordered.add(idx - 1, itm) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Filled.ArrowUpward, null, modifier = Modifier.size(16.dp))
                                }
                            }
                            if (idx < ordered.lastIndex) {
                                IconButton(onClick = { val itm = ordered.removeAt(idx); ordered.add(idx + 1, itm) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Filled.ArrowDownward, null, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = ordered.isNotEmpty() && fileName.isNotBlank(), onClick = {
                val nm = if (fileName.trim().endsWith(".pdf", true)) fileName.trim() else "${fileName.trim()}.pdf"
                onGeneratePdf(ordered.toList(), nm, pageMode)
                onDismiss()
            }) { Text("Create PDF") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioCutterDialog(
    audioItem: FileItem,
    onCut: (startMs: Long, endMs: Long, outputName: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as VaultXApp
    var durationMs by remember { mutableLongStateOf(0L) }
    var loading by remember { mutableStateOf(true) }
    var rangeValues by remember { mutableStateOf(0f..1f) }
    val ext = audioItem.extension.ifBlank { "m4a" }.lowercase()
    var outName by remember { mutableStateOf("${audioItem.name.substringBeforeLast('.')}_cut.$ext") }

    LaunchedEffect(audioItem.path) {
        val info = MediaMetadataHelper.inspect(audioItem.path, audioItem.sizeBytes, audioItem.vaultBlobPath, audioItem.isVaultEncrypted, app.vaultCrypto)
        durationMs = info.durationMs.coerceAtLeast(1000L)
        loading = false
    }

    val startMs = (rangeValues.start * durationMs).toLong()
    val endMs = (rangeValues.endInclusive * durationMs).toLong()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Audio Cutter", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(audioItem.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                if (loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Start: ${formatDuration(startMs)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                        Text("Clip: ${formatDuration((endMs - startMs).coerceAtLeast(0L))}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Text("End: ${formatDuration(endMs)}", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    RangeSlider(
                        value = rangeValues,
                        onValueChange = { r -> if (r.endInclusive - r.start >= 0.01f) rangeValues = r },
                        valueRange = 0f..1f
                    )
                    Text("Total duration: ${formatDuration(durationMs)}", fontSize = 11.5.sp)
                }
                OutlinedTextField(value = outName, onValueChange = { outName = it }, label = { Text("Output filename") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(enabled = !loading && endMs > startMs + 250L && outName.isNotBlank(), onClick = {
                onCut(startMs, endMs, outName.trim())
                onDismiss()
            }) { Text("Cut & Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
