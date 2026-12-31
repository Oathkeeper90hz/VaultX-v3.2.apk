package com.raju.vaultx.ui.vault

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.data.prefs.IconPackStyle
import com.raju.vaultx.data.prefs.UserPreferences
import com.raju.vaultx.ui.components.FileThumbnailOrIcon
import com.raju.vaultx.ui.dialogs.BatchRenameDialog
import com.raju.vaultx.ui.dialogs.FilePropertiesDialog
import com.raju.vaultx.ui.dialogs.SingleTextInputDialog
import com.raju.vaultx.ui.dialogs.SortAndViewDialog
import com.raju.vaultx.ui.theme.LocalVxColors
import java.io.File

@Composable
fun EnforceFlagSecureEffect() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PrivateVaultScreen(
    vm: VaultViewModel,
    state: VaultUiState,
    prefs: UserPreferences,
    iconPack: IconPackStyle,
    onSetVaultEncrypt: (Boolean) -> Unit,
    onSetVaultStealth: (Boolean) -> Unit,
    onSetHidePatternLine: (Boolean) -> Unit,
    onOpenVaultFile: (item: FileItem, siblings: List<FileItem>) -> Unit,
    onExitVault: () -> Unit
) {
    EnforceFlagSecureEffect()

    val vx = LocalVxColors.current
    var showReconfigureLock by remember { mutableStateOf(false) }

    if (!state.unlocked || showReconfigureLock) {
        VaultLockScreen(
            auth = vm.auth,
            isConfigured = if (showReconfigureLock) false else state.isConfigured,
            configuredLockType = state.lockType,
            biometricEnabled = state.biometricEnabled,
            hidePatternLine = prefs.vaultHidePatternLine,
            onSetupComplete = { type, secret, bio ->
                showReconfigureLock = false
                vm.setupCredential(type, secret, bio)
            },
            onVerifyFallback = { secret -> vm.verifyFallbackSecret(secret) },
            onBiometricUnlocked = { vm.onUnlockSuccess() },
            onClose = {
                if (showReconfigureLock) showReconfigureLock = false
                else onExitVault()
            }
        )
        return
    }

    val selectionMode = state.selectedIds.isNotEmpty()
    val selectedItems = remember(state.items, state.selectedIds) {
        state.items.filter { it.vaultId != null && it.vaultId in state.selectedIds }
    }

    var menuExpanded by remember { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    var showNewNote by remember { mutableStateOf(false) }
    var showRenameItem by remember { mutableStateOf<FileItem?>(null) }
    var showBatchRename by remember { mutableStateOf(false) }
    var showSortDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showUnhideDialog by remember { mutableStateOf(false) }
    var showVaultSettings by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showPropertiesItem by remember { mutableStateOf<FileItem?>(null) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0E2927))
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                IconButton(onClick = { vm.clearSelection() }) {
                    Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = Color.White)
                }
                val selectedTotalBytes = remember(selectedItems) { selectedItems.sumOf { it.sizeBytes.coerceAtLeast(0L) } }
                val selFolderCount = remember(selectedItems) { selectedItems.count { it.isDirectory } }
                Column(modifier = Modifier.weight(1f)) {
                    Text("${state.selectedIds.size} selected", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    val sizeSub = when {
                        selectedItems.size == 1 && selectedItems.first().isDirectory -> "Vault folder"
                        selFolderCount > 0 -> "${com.raju.vaultx.data.fs.formatSize(selectedTotalBytes)} + $selFolderCount folder(s)"
                        else -> com.raju.vaultx.data.fs.formatSize(selectedTotalBytes)
                    }
                    Text(sizeSub, color = Color(0xFF99F6E4), fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
                IconButton(onClick = { vm.selectAll() }) {
                    Icon(Icons.Filled.SelectAll, contentDescription = "Select All", tint = Color.White)
                }
            } else if (state.searchActive) {
                IconButton(onClick = { vm.closeSearch() }) {
                    Icon(Icons.Filled.Close, contentDescription = "Close Search", tint = Color.White)
                }
                TextField(
                    value = state.searchQuery,
                    onValueChange = { vm.searchVault(it) },
                    placeholder = { Text("Search inside Vault...", color = Color.White.copy(alpha = 0.65f)) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    modifier = Modifier.weight(1f)
                )
            } else {
                IconButton(onClick = {
                    // Navigating back out keeps Vault unlocked for the session!
                    if (!vm.navigateUp()) onExitVault()
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Icon(Icons.Filled.LockOpen, contentDescription = null, tint = Color(0xFF2DD4BF), modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("Private Vault", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(state.currentVirtualPath, color = Color(0xFF99F6E4), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { vm.searchVault("") }) {
                    Icon(Icons.Filled.Search, contentDescription = "Search Vault", tint = Color.White)
                }
                IconButton(onClick = { showSortDialog = true }) {
                    Icon(Icons.Filled.Tune, contentDescription = "Sort", tint = Color.White)
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = Color.White)
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text("New Vault Folder") },
                            leadingIcon = { Icon(Icons.Filled.CreateNewFolder, null) },
                            onClick = { menuExpanded = false; showNewFolder = true }
                        )
                        DropdownMenuItem(
                            text = { Text("New Private Note (.txt)") },
                            leadingIcon = { Icon(Icons.Filled.NoteAdd, null) },
                            onClick = { menuExpanded = false; showNewNote = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Import File from Storage") },
                            leadingIcon = { Icon(Icons.Filled.FileUpload, null) },
                            onClick = { menuExpanded = false; showImportDialog = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Vault Security Settings") },
                            leadingIcon = { Icon(Icons.Filled.Security, null) },
                            onClick = { menuExpanded = false; showVaultSettings = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Lock Vault Now") },
                            leadingIcon = { Icon(Icons.Filled.Lock, null) },
                            onClick = { menuExpanded = false; vm.lockVaultManually(); onExitVault() }
                        )
                    }
                }
            }
        }

        state.busyMessage?.let { msg ->
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(msg, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp), color = vx.vaultAccent)
        }

        if (state.clipboard != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(vx.vaultAccent.copy(alpha = 0.16f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("${state.clipboard.vaultIds.size} item(s) ready to ${if (state.clipboard.isCut) "Move" else "Copy"}", color = vx.primaryText, fontSize = 13.sp)
                Button(onClick = { vm.pasteClipboardHere() }) { Text("Paste Here", fontSize = 12.sp) }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.items.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Filled.Shield, null, tint = vx.vaultAccent, modifier = Modifier.size(64.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("Private Vault is Empty", color = vx.primaryText, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Files moved here are isolated inside app-private storage, obfuscated with random UUIDs, and purged from Gallery, WhatsApp & Instagram.",
                        fontSize = 12.5.sp,
                        color = vx.subtitleText
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { showNewFolder = true }) { Text("+ Folder") }
                        Button(onClick = { showNewNote = true }) { Text("+ Private Note") }
                    }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(state.items, key = { it.vaultId ?: it.path }) { item ->
                        val vid = item.vaultId ?: return@items
                        val selected = vid in state.selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (selected) vx.vaultAccent.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surface)
                                .combinedClickable(
                                    onClick = {
                                        if (selectionMode) vm.toggleSelect(vid)
                                        else if (item.isDirectory) vm.openVirtualFolder(item.path)
                                        else onOpenVaultFile(item, state.items)
                                    },
                                    onLongClick = { vm.toggleSelect(vid) }
                                )
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FileThumbnailOrIcon(item, iconPack, null, size = 42.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.name, color = vx.primaryText, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    if (item.isDirectory) "Vault folder"
                                    else "${item.formattedSize} • ${if (item.isVaultEncrypted) "AES-256" else "Isolated"}",
                                    fontSize = 11.5.sp,
                                    color = vx.subtitleText
                                )
                            }
                            if (selected) {
                                Icon(Icons.Filled.CheckCircle, null, tint = vx.vaultAccent, modifier = Modifier.size(22.dp))
                            } else {
                                Text(item.formattedDate, fontSize = 11.sp, color = vx.subtitleText)
                            }
                        }
                        HorizontalDivider(color = vx.dividerColor, thickness = 0.5.dp)
                    }
                }
            }
        }

        if (selectionMode) {
            Surface(color = Color(0xFF0E2927), modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .height(60.dp)
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VaultActionBtn(Icons.Filled.LockOpen, "Unhide") { showUnhideDialog = true }
                    VaultActionBtn(Icons.Filled.ContentCopy, "Copy") { vm.setClipboard(false) }
                    @Suppress("DEPRECATION")
                    VaultActionBtn(Icons.Filled.DriveFileMove, "Move") { vm.setClipboard(true) }
                    VaultActionBtn(
                        Icons.Filled.DriveFileRenameOutline,
                        if (selectedItems.size >= 2) "Bulk Ren" else "Rename"
                    ) {
                        if (selectedItems.size == 1) showRenameItem = selectedItems.first()
                        else showBatchRename = true
                    }
                    VaultActionBtn(Icons.Filled.Delete, "Delete") { showDeleteConfirm = true }
                    if (selectedItems.size == 1) {
                        VaultActionBtn(Icons.Filled.Info, "Info") { showPropertiesItem = selectedItems.first() }
                    }
                }
            }
        }
    }

    if (showNewFolder) SingleTextInputDialog("New Vault Folder", "Folder name", onConfirm = { vm.createFolder(it) }) { showNewFolder = false }
    if (showNewNote) SingleTextInputDialog("New Private Note", "Note name (e.g. secret.txt)", onConfirm = { vm.createNote(it, "") }) { showNewNote = false }
    showRenameItem?.let { item ->
        SingleTextInputDialog("Rename Vault Item", "New name", item.name, "Rename", { n -> item.vaultId?.let { vm.renameItem(it, n) } }) { showRenameItem = null }
    }
    if (showBatchRename && selectedItems.size >= 2) {
        BatchRenameDialog(
            selectedItems = selectedItems,
            previewBuilder = { spec -> vm.previewBatchRename(selectedItems, spec) },
            onApply = { p -> showBatchRename = false; vm.applyBatchRename(p) },
            onDismiss = { showBatchRename = false }
        )
    }
    if (showSortDialog) {
        SortAndViewDialog(state.sortConfig, false, { cfg, _, _ -> vm.updateSort(cfg) }) { showSortDialog = false }
    }
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Permanently?", fontWeight = FontWeight.Bold) },
            text = { Text("Permanently wipe ${selectedItems.size} item(s) from Private Vault?") },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)), onClick = { showDeleteConfirm = false; vm.deleteSelected() }) {
                    Text("Delete", color = Color.White)
                }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } }
        )
    }
    if (showUnhideDialog) {
        var customPath by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showUnhideDialog = false },
            title = { Text("Unhide / Restore (${selectedItems.size} items)", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Leave blank to restore each file to its original path, or enter a custom destination folder.", fontSize = 13.sp)
                    OutlinedTextField(value = customPath, onValueChange = { customPath = it }, label = { Text("Custom folder (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = { val d = customPath.trim().ifBlank { null }; showUnhideDialog = false; vm.unhideSelected(d) }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { showUnhideDialog = false }) { Text("Cancel") } }
        )
    }
    if (showImportDialog) {
        var pathInput by remember { mutableStateOf("/storage/emulated/0/Download/") }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import Public File/Folder into Vault") },
            text = { OutlinedTextField(value = pathInput, onValueChange = { pathInput = it }, label = { Text("Path") }, singleLine = true) },
            confirmButton = {
                Button(enabled = File(pathInput.trim()).exists(), onClick = { showImportDialog = false; vm.importPublicPaths(listOf(pathInput.trim())) }) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { showImportDialog = false }) { Text("Cancel") } }
        )
    }
    if (showVaultSettings) {
        AlertDialog(
            onDismissRequest = { showVaultSettings = false },
            title = { Text("Private Vault Settings", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("AES-256-GCM Encryption", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Off = Instant Fast Sandboxed Hide for multi-GB videos", fontSize = 11.sp, color = vx.subtitleText)
                        }
                        Switch(checked = prefs.vaultEncryptFiles, onCheckedChange = onSetVaultEncrypt)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("Stealth Mode (Hide Vault Icons)", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Enter only via right-edge swipe left", fontSize = 11.sp, color = vx.subtitleText)
                        }
                        Switch(checked = prefs.vaultStealthHideShortcut, onCheckedChange = onSetVaultStealth)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Hide 3×3 Pattern Line While Drawing", modifier = Modifier.weight(1f), fontSize = 13.sp)
                        Switch(checked = prefs.vaultHidePatternLine, onCheckedChange = onSetHidePatternLine)
                    }
                    OutlinedButton(onClick = { showVaultSettings = false; showReconfigureLock = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Change Fallback Lock (PIN / Password / Pattern)")
                    }
                }
            },
            confirmButton = { Button(onClick = { showVaultSettings = false }) { Text("Done") } }
        )
    }
    showPropertiesItem?.let { FilePropertiesDialog(it) { showPropertiesItem = null } }
}

@Composable
private fun VaultActionBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconButton(onClick = onClick, modifier = Modifier.size(28.dp)) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Text(label, color = Color.White, fontSize = 10.sp)
    }
}
