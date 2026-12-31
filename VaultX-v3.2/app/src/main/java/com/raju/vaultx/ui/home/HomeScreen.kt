package com.raju.vaultx.ui.home

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.data.fs.formatCompactRatioGb
import com.raju.vaultx.data.fs.formatSize
import com.raju.vaultx.data.prefs.AppThemeMode
import com.raju.vaultx.ui.theme.LocalVxColors

@Composable
fun HomeDashboardScreen(
    homeState: HomeUiState,
    themeMode: AppThemeMode,
    hideVaultShortcut: Boolean,
    onOpenDrawer: () -> Unit,
    onCycleTheme: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenIconPack: () -> Unit,
    onRequestStoragePerms: () -> Unit,
    onOpenDirectory: (String) -> Unit,
    onOpenTempFiles: () -> Unit,
    onOpenCategory: (key: String, title: String) -> Unit
) {
    val vx = LocalVxColors.current
    var menuExpanded by remember { mutableStateOf(false) }

    val mainVol = homeState.mainVolume
    val sdVol = homeState.sdVolume
    val otgVol = homeState.otgVolume
    val tempStat = homeState.stats["temp_files"]

    fun mediaStatLine(key: String): String {
        val s = homeState.stats[key] ?: return "..."
        return if (!s.loaded) "..." else formatSize(s.totalBytes)
    }

    fun mediaCountLine(key: String): String {
        val s = homeState.stats[key] ?: return ""
        return if (!s.loaded) "" else "${s.itemCount} files"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(vx.topBarBg)
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onOpenDrawer) {
                Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = vx.topBarContent)
            }
            Text(
                "VaultX",
                color = vx.topBarContent,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(start = 6.dp)
            )
            IconButton(onClick = onCycleTheme) {
                Icon(
                    imageVector = when (themeMode) {
                        AppThemeMode.LIGHT -> Icons.Filled.LightMode
                        AppThemeMode.DARK -> Icons.Filled.DarkMode
                        AppThemeMode.AMOLED -> Icons.Filled.Brightness2
                        AppThemeMode.SYSTEM -> Icons.Filled.BrightnessAuto
                    },
                    contentDescription = "Theme",
                    tint = vx.topBarContent
                )
            }
            if (!hideVaultShortcut) {
                IconButton(onClick = onOpenVault) {
                    Icon(Icons.Filled.Lock, contentDescription = "Private Vault", tint = vx.vaultAccent)
                }
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = vx.topBarContent)
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(
                        text = { Text("Settings & Smoothness") },
                        leadingIcon = { Icon(Icons.Filled.Settings, null) },
                        onClick = { menuExpanded = false; onOpenSettings() }
                    )
                    DropdownMenuItem(
                        text = { Text("Customize Icons") },
                        leadingIcon = { Icon(Icons.Filled.Palette, null) },
                        onClick = { menuExpanded = false; onOpenIconPack() }
                    )
                    DropdownMenuItem(
                        text = { Text("Storage Permissions") },
                        leadingIcon = { Icon(Icons.Filled.Security, null) },
                        onClick = { menuExpanded = false; onRequestStoragePerms() }
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // ROW 1: Main Storage | SD Card | Temp Files (dynamically swaps to External USB OTG when plugged in!)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StorageTileCard(
                    title = "Main storage",
                    usageLine = mainVol?.let { formatCompactRatioGb(it.usedBytes, it.totalBytes) } ?: "Internal",
                    freeLine = mainVol?.let { "${formatSize(it.freeBytes)} free" } ?: "",
                    icon = Icons.Filled.Storage,
                    iconColor = Color(0xFF38BDF8),
                    lightBg = Color(0xFFE0F2FE),
                    modifier = Modifier.weight(1f),
                    onClick = { mainVol?.let { onOpenDirectory(it.rootPath) } }
                )

                StorageTileCard(
                    title = "SD card",
                    usageLine = sdVol?.let { formatCompactRatioGb(it.usedBytes, it.totalBytes) } ?: "Not inserted",
                    freeLine = sdVol?.let { "${formatSize(it.freeBytes)} free" } ?: "Tap to setup",
                    icon = Icons.Filled.SdCard,
                    iconColor = Color(0xFF14B8A6),
                    lightBg = Color(0xFFCCFBF1),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (sdVol != null) onOpenDirectory(sdVol.rootPath) else onOpenSettings()
                    }
                )

                if (otgVol != null) {
                    StorageTileCard(
                        title = "External USB",
                        usageLine = formatCompactRatioGb(otgVol.usedBytes, otgVol.totalBytes),
                        freeLine = "${formatSize(otgVol.freeBytes)} free",
                        icon = Icons.Filled.Usb,
                        iconColor = Color(0xFFF59E0B),
                        lightBg = Color(0xFFFEF3C7),
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenDirectory(otgVol.rootPath) }
                    )
                } else {
                    StorageTileCard(
                        title = "Temp files",
                        usageLine = if (tempStat?.loaded == true) formatSize(tempStat.totalBytes) else "Tap to scan",
                        freeLine = if (tempStat?.loaded == true) "${tempStat.itemCount} junk files" else "Clean cache",
                        icon = Icons.Filled.CleaningServices,
                        iconColor = Color(0xFFF97316),
                        lightBg = Color(0xFFFFEDD5),
                        modifier = Modifier.weight(1f),
                        onClick = onOpenTempFiles
                    )
                }
            }

            // ROW 2: 4 Clean Media & Docs Tiles — Images | Audio | Videos | Documents
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MediaTileCard(
                    title = "Images",
                    sizeText = mediaStatLine("images"),
                    countText = mediaCountLine("images"),
                    icon = Icons.Filled.Image,
                    iconColor = Color(0xFFA855F7),
                    lightBg = Color(0xFFF3E8FF),
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenCategory("images", "Images") }
                )
                MediaTileCard(
                    title = "Audio",
                    sizeText = mediaStatLine("audio"),
                    countText = mediaCountLine("audio"),
                    icon = Icons.Filled.MusicNote,
                    iconColor = Color(0xFF22C55E),
                    lightBg = Color(0xFFDCFCE7),
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenCategory("audio", "Audio") }
                )
                MediaTileCard(
                    title = "Videos",
                    sizeText = mediaStatLine("videos"),
                    countText = mediaCountLine("videos"),
                    icon = Icons.Filled.Movie,
                    iconColor = Color(0xFFEF4444),
                    lightBg = Color(0xFFFEE2E2),
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenCategory("videos", "Videos") }
                )
                MediaTileCard(
                    title = "Docs",
                    sizeText = mediaStatLine("documents"),
                    countText = mediaCountLine("documents"),
                    icon = Icons.Filled.Description,
                    iconColor = Color(0xFF3B82F6),
                    lightBg = Color(0xFFDBEAFE),
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenCategory("documents", "Documents") }
                )
            }
        }
    }
}

@Composable
private fun StorageTileCard(
    title: String,
    usageLine: String,
    freeLine: String,
    icon: ImageVector,
    iconColor: Color,
    lightBg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val vx = LocalVxColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(vx.cardBg)
            .border(0.75.dp, vx.dividerColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (vx.isDark) iconColor.copy(alpha = 0.18f) else lightBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = title, tint = iconColor, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(2.dp))
        Text(
            title,
            color = vx.primaryText,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            usageLine,
            color = vx.subtitleText,
            fontSize = 10.sp,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        if (freeLine.isNotEmpty()) {
            Text(
                freeLine,
                color = Color(0xFF2DD4BF),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun MediaTileCard(
    title: String,
    sizeText: String,
    countText: String,
    icon: ImageVector,
    iconColor: Color,
    lightBg: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val vx = LocalVxColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(vx.cardBg)
            .border(0.75.dp, vx.dividerColor, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 13.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (vx.isDark) iconColor.copy(alpha = 0.18f) else lightBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = title, tint = iconColor, modifier = Modifier.size(24.dp))
        }
        Text(
            title,
            color = vx.primaryText,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            sizeText,
            color = vx.subtitleText,
            fontSize = 9.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (countText.isNotEmpty()) {
            Text(
                countText,
                color = vx.subtitleText.copy(alpha = 0.85f),
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun TempFilesCleanerScreen(
    state: HomeUiState,
    onRescan: () -> Unit,
    onDeleteSelected: (List<String>) -> Unit,
    onBack: () -> Unit
) {
    val vx = LocalVxColors.current
    val context = LocalContext.current
    var selected by remember(state.tempFiles) { mutableStateOf(state.tempFiles.map { it.path }.toSet()) }
    var showConfirm by remember { mutableStateOf(false) }

    val selectedBytes = remember(selected, state.tempFiles) {
        state.tempFiles.filter { it.path in selected }.sumOf { it.sizeBytes }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(vx.topBarBg)
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Column(Modifier.weight(1f)) {
                Text("Temp Files Cleaner", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("${state.tempFiles.size} files • ${formatSize(state.tempFiles.sumOf { it.sizeBytes })}", color = Color(0xFF94A3B8), fontSize = 11.sp)
            }
            IconButton(onClick = onRescan) {
                Icon(Icons.Filled.Refresh, contentDescription = "Rescan", tint = Color.White)
            }
            TextButton(onClick = {
                selected = if (selected.size == state.tempFiles.size) emptySet()
                else state.tempFiles.map { it.path }.toSet()
            }) {
                Text(if (selected.size == state.tempFiles.size) "None" else "All", color = Color(0xFF38BDF8))
            }
        }

        if (state.scanningTemp) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(10.dp))
                    Text("Scanning temp, log, cache & thumbnail junk...", color = vx.subtitleText, fontSize = 13.sp)
                }
            }
        } else if (state.tempFiles.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.CheckCircle, null, tint = Color(0xFF22C55E), modifier = Modifier.size(64.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("All Clean! No unwanted temp files found.", color = vx.primaryText, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(state.tempFiles, key = { it.path }) { item ->
                    val checked = item.path in selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selected = if (checked) selected - item.path else selected + item.path
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = checked, onCheckedChange = {
                            selected = if (checked) selected - item.path else selected + item.path
                        })
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text(item.name, color = vx.primaryText, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(item.path, color = vx.subtitleText, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(item.formattedSize, color = Color(0xFFF97316), fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                    HorizontalDivider(color = vx.dividerColor, thickness = 0.5.dp)
                }
            }

            Surface(color = vx.topBarBg, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("${selected.size} selected (${formatSize(selectedBytes)})", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Button(
                        enabled = selected.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                        onClick = { showConfirm = true }
                    ) {
                        Icon(Icons.Filled.DeleteSweep, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clean Now", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("Clean ${selected.size} Temp Files?", fontWeight = FontWeight.Bold) },
            text = { Text("This will free up ${formatSize(selectedBytes)} by permanently deleting the selected temporary/cache files.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444)),
                    onClick = {
                        val toDel = selected.toList()
                        showConfirm = false
                        onDeleteSelected(toDel)
                        Toast.makeText(context, "Cleaning temp files...", Toast.LENGTH_SHORT).show()
                    }
                ) { Text("Delete", color = Color.White) }
            },
            dismissButton = { TextButton(onClick = { showConfirm = false }) { Text("Cancel") } }
        )
    }
}
