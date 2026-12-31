package com.raju.vaultx.ui.dialogs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.data.fs.MediaCategoryFilter
import com.raju.vaultx.data.fs.SearchFilter
import com.raju.vaultx.data.fs.SortConfig
import com.raju.vaultx.data.fs.formatCompactDate
import com.raju.vaultx.data.fs.formatSize
import com.raju.vaultx.data.prefs.AppThemeMode
import com.raju.vaultx.data.prefs.IconPackStyle
import com.raju.vaultx.data.prefs.SortField
import com.raju.vaultx.data.prefs.UserPreferences
import com.raju.vaultx.data.prefs.ViewLayoutMode
import com.raju.vaultx.service.transfer.ConflictAction
import com.raju.vaultx.service.transfer.TransferProgressState
import java.util.Locale

@Composable
fun SortAndViewDialog(
    current: SortConfig,
    showHidden: Boolean,
    onApply: (SortConfig, applyToThisFolderOnly: Boolean, showHidden: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var field by remember { mutableStateOf(current.field) }
    var ascending by remember { mutableStateOf(current.ascending) }
    var foldersFirst by remember { mutableStateOf(current.foldersFirst) }
    var viewMode by remember { mutableStateOf(current.viewMode) }
    var thisFolderOnly by remember { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(showHidden) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sort & View Options", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Sort By", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SortField.entries.forEach { sf ->
                        FilterChip(selected = field == sf, onClick = { field = sf }, label = { Text(sf.label, fontSize = 12.sp) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = ascending, onClick = { ascending = true }, label = { Text("Ascending") })
                    FilterChip(selected = !ascending, onClick = { ascending = false }, label = { Text("Descending") })
                }
                Text("View Layout", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ViewLayoutMode.entries.forEach { vm ->
                        FilterChip(selected = viewMode == vm, onClick = { viewMode = vm }, label = { Text(vm.label, fontSize = 12.sp) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = foldersFirst, onCheckedChange = { foldersFirst = it })
                    Text("Folders first", fontSize = 13.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = hidden, onCheckedChange = { hidden = it })
                    Text("Show hidden dotfiles", fontSize = 13.sp)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = thisFolderOnly, onCheckedChange = { thisFolderOnly = it })
                    Text("Apply to this folder only", fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(SortConfig(field, ascending, foldersFirst, viewMode), thisFolderOnly, hidden); onDismiss() }) {
                Text("Apply")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun SearchFilterDialog(
    current: SearchFilter,
    onApply: (SearchFilter) -> Unit,
    onDismiss: () -> Unit
) {
    var globalRec by remember { mutableStateOf(current.globalRecursive) }
    var category by remember { mutableStateOf(current.category) }
    var ext by remember { mutableStateOf(current.extensionFilter) }
    var minMb by remember { mutableStateOf(if (current.minSizeMb > 0L) current.minSizeMb.toString() else "") }
    var daysBack by remember { mutableIntStateOf(current.daysBack) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search Filters", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = globalRec, onCheckedChange = { globalRec = it })
                    Spacer(Modifier.width(10.dp))
                    Text("Global Recursive Search", fontSize = 13.sp)
                }
                Text("File Type", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MediaCategoryFilter.entries.forEach { cat ->
                        FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat.label, fontSize = 12.sp) })
                    }
                }
                OutlinedTextField(value = ext, onValueChange = { ext = it.trim() }, label = { Text("Extension (e.g. mp4, pdf)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = minMb, onValueChange = { minMb = it.filter { c -> c.isDigit() } }, label = { Text("Minimum Size (MB)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Modified Within", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "Any", 1 to "24h", 7 to "7d", 30 to "30d").forEach { (d, lbl) ->
                        FilterChip(selected = daysBack == d, onClick = { daysBack = d }, label = { Text(lbl, fontSize = 12.sp) })
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onApply(current.copy(globalRecursive = globalRec, category = category, extensionFilter = ext, minSizeMb = minMb.toLongOrNull() ?: 0L, daysBack = daysBack))
                onDismiss()
            }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun TransferProgressDialog(
    state: TransferProgressState,
    minimizedToBackground: Boolean,
    onMinimizeToBackground: () -> Unit,
    onPauseResume: () -> Unit,
    onCancel: () -> Unit,
    onResolveConflict: (ConflictAction, applyToAll: Boolean) -> Unit
) {
    if (!state.active) return

    // Always pop up conflict prompt even if running in background!
    val conflict = state.activeConflict
    if (conflict != null) {
        var applyAll by remember(conflict.destPath) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = {},
            title = { Text("File Already Exists", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("\"${conflict.sourceName}\" already exists at destination.", fontSize = 14.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = applyAll, onCheckedChange = { applyAll = it })
                        Text("Apply to all remaining conflicts", fontSize = 13.sp)
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { onResolveConflict(ConflictAction.SKIP, applyAll) }) { Text("Skip") }
                    OutlinedButton(onClick = { onResolveConflict(ConflictAction.AUTO_RENAME, applyAll) }) { Text("Rename") }
                    Button(onClick = { onResolveConflict(ConflictAction.OVERWRITE, applyAll) }) { Text("Overwrite") }
                }
            }
        )
        return
    }

    if (minimizedToBackground) return

    val pct = (state.progressFraction * 100f).toInt()
    AlertDialog(
        onDismissRequest = onMinimizeToBackground,
        title = { Text("${state.opType.label} (${state.filesDone} / ${state.filesTotal})", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(state.currentFileName.ifBlank { state.statusMessage }, maxLines = 2, fontSize = 13.sp)
                LinearProgressIndicator(progress = { state.progressFraction }, modifier = Modifier.fillMaxWidth().height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("$pct%", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(String.format(Locale.US, "%.1f MB/s • ETA %ds", state.speedMBps, state.etaSeconds), fontSize = 12.sp)
                }
                if (state.bytesTotal > 0L) Text("${formatSize(state.bytesDone)} / ${formatSize(state.bytesTotal)}", fontSize = 12.sp)
                OutlinedButton(onClick = onMinimizeToBackground, modifier = Modifier.fillMaxWidth()) {
                    Text("Run in Background")
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPauseResume) { Text(if (state.paused) "Resume" else "Pause") }
                Button(onClick = onCancel, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Cancel") }
            }
        }
    )
}

@Composable
fun SingleTextInputDialog(
    title: String,
    label: String,
    initialValue: String = "",
    confirmLabel: String = "Create",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { Button(onClick = { onConfirm(text.trim()); onDismiss() }, enabled = text.isNotBlank()) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun FilePropertiesDialog(item: FileItem, onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = context.applicationContext as com.raju.vaultx.VaultXApp
    var mediaProps by remember { mutableStateOf<com.raju.vaultx.data.media.DetailedMediaProps?>(null) }

    LaunchedEffect(item.path) {
        if (!item.isDirectory && (item.isVideo || item.isAudio)) {
            mediaProps = com.raju.vaultx.data.media.MediaMetadataHelper.inspect(
                filePath = item.path,
                fileSizeBytes = item.sizeBytes,
                vaultBlobPath = item.vaultBlobPath,
                isVaultEncrypted = item.isVaultEncrypted,
                crypto = app.vaultCrypto
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Properties", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PropRow("Name", item.name)
                PropRow("Type", if (item.isDirectory) "Folder" else item.mimeType)
                PropRow("Path", item.path)
                PropRow("Size", if (item.isDirectory) "${item.childCount} items" else formatSize(item.sizeBytes))
                PropRow("Modified", formatCompactDate(item.lastModifiedMs))
                mediaProps?.let { mp ->
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    if (mp.durationMs > 0L) PropRow("Duration", com.raju.vaultx.ui.player.formatDuration(mp.durationMs))
                    if (mp.width > 0 && mp.height > 0) PropRow("Resolution", "${mp.width} × ${mp.height}" + if (mp.fps > 0) " (${mp.fps} fps)" else "")
                    if (mp.videoKbps > 0) {
                        val est = if (mp.isEstimatedVideoBitrate) " (~est)" else ""
                        PropRow("Video Bitrate", "${mp.videoKbps} kbps$est" + if (mp.videoCodec.isNotEmpty()) " • ${mp.videoCodec}" else "")
                    }
                    if (mp.audioKbps > 0) {
                        val details = buildList {
                            add("${mp.audioKbps} kbps")
                            if (mp.audioCodec.isNotEmpty()) add(mp.audioCodec)
                            if (mp.sampleRateHz > 0) add("${mp.sampleRateHz} Hz")
                            if (mp.channels > 0) add("${mp.channels} ch")
                        }.joinToString(" • ")
                        PropRow("Audio Bitrate", details)
                    } else if (mp.audioCodec.isNotEmpty()) {
                        PropRow("Audio Stream", "${mp.audioCodec} • ${mp.sampleRateHz} Hz • ${mp.channels} ch")
                    }
                    if (mp.overallKbps > 0) PropRow("Overall Bitrate", "${mp.overallKbps} kbps")
                }
                if (item.vaultId != null) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    PropRow("Vault Security", if (item.isVaultEncrypted) "AES-256-GCM Encrypted" else "Fast Sandboxed Isolation")
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun PropRow(label: String, value: String) {
    Column {
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text(value, fontSize = 13.sp)
    }
}

@Composable
fun SettingsDialog(
    prefs: UserPreferences,
    onSetTheme: (AppThemeMode) -> Unit,
    onSetIconPack: (IconPackStyle) -> Unit,
    onSetShowHidden: (Boolean) -> Unit,
    onSetScrollSensitivity: (Float) -> Unit,
    onSetTargetRefreshHz: (Int) -> Unit,
    onSetVaultEncrypt: (Boolean) -> Unit,
    onSetVaultStealth: (Boolean) -> Unit,
    onGrantSdCard: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("VaultX Settings", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Theme", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppThemeMode.entries.forEach { m ->
                        FilterChip(selected = prefs.themeMode == m, onClick = { onSetTheme(m) }, label = { Text(m.label, fontSize = 12.sp) })
                    }
                }

                HorizontalDivider()
                Text("Smoothness & Screen Response", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(
                    String.format(Locale.US, "Scroll & Touch Sensitivity: %.2fx", prefs.scrollSensitivity),
                    fontSize = 12.sp
                )
                Slider(
                    value = prefs.scrollSensitivity,
                    onValueChange = onSetScrollSensitivity,
                    valueRange = 0.6f..2.0f,
                    steps = 6
                )
                Text("Refresh Rate Preference", fontSize = 12.sp)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "Auto Max", 60 to "60Hz", 90 to "90Hz", 120 to "120Hz").forEach { (hz, lbl) ->
                        FilterChip(selected = prefs.targetRefreshHz == hz, onClick = { onSetTargetRefreshHz(hz) }, label = { Text(lbl, fontSize = 11.5.sp) })
                    }
                }

                HorizontalDivider()
                Text("Global Icon Pack", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                IconPackStyle.entries.forEach { pack ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onSetIconPack(pack) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = prefs.iconPack == pack, onClick = { onSetIconPack(pack) })
                        Spacer(Modifier.width(6.dp))
                        Text(pack.label, fontSize = 13.sp)
                    }
                }

                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text("Show hidden dotfiles", modifier = Modifier.weight(1f), fontSize = 13.sp)
                    Switch(checked = prefs.showHiddenFiles, onCheckedChange = onSetShowHidden)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Vault AES-256-GCM Encryption", fontSize = 13.sp)
                        Text("Off = Instant Fast Hide (100% isolated)", fontSize = 11.sp)
                    }
                    Switch(checked = prefs.vaultEncryptFiles, onCheckedChange = onSetVaultEncrypt)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Stealth Vault (Hide Menu Icons)", fontSize = 13.sp)
                        Text("Enter Vault only via right-edge swipe left", fontSize = 11.sp)
                    }
                    Switch(checked = prefs.vaultStealthHideShortcut, onCheckedChange = onSetVaultStealth)
                }

                HorizontalDivider()
                OutlinedButton(onClick = onGrantSdCard, modifier = Modifier.fillMaxWidth()) {
                    Text(if (prefs.sdCardTreeUri.isBlank()) "Grant Removable SD Card Access (SAF)" else "SD Card SAF Connected ✓ (Change)")
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Done") } }
    )
}
