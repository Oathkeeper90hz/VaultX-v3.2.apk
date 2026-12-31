package com.raju.vaultx.ui.browser

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.raju.vaultx.data.db.ArchivedFolderEntity
import com.raju.vaultx.data.db.CustomIconEntity
import com.raju.vaultx.data.fs.AnalyzerEntry
import com.raju.vaultx.data.fs.BatchRenameSpec
import com.raju.vaultx.data.fs.CategoryFolderGroup
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.data.fs.RenamePreviewItem
import com.raju.vaultx.data.fs.SearchFilter
import com.raju.vaultx.data.fs.SortConfig
import com.raju.vaultx.data.fs.StorageVolumeInfo
import com.raju.vaultx.data.fs.formatSize
import com.raju.vaultx.data.prefs.IconPackStyle
import com.raju.vaultx.data.prefs.ViewLayoutMode
import com.raju.vaultx.ui.components.FileThumbnailOrIcon
import com.raju.vaultx.ui.dialogs.*
import com.raju.vaultx.ui.theme.LocalVxColors
import com.raju.vaultx.ui.theme.rememberAdjustableFlingBehavior
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive
import java.io.File
import kotlin.math.max
import kotlin.math.min

@Composable
fun DirectoryBrowserScreen(
    state: BrowserUiState,
    volumes: List<StorageVolumeInfo>,
    pinnedPaths: Set<String>,
    archivedFolders: List<ArchivedFolderEntity>,
    customIcons: Map<String, CustomIconEntity>,
    iconPack: IconPackStyle,
    showHidden: Boolean,
    scrollSensitivity: Float,
    savedSplitRatio: Float,
    onSaveSplitRatio: (Float) -> Unit,
    onOpenDrawer: () -> Unit,
    onNavigateHome: () -> Unit,
    onOpenDirectory: (String) -> Unit,
    onOpenCategoryFolder: (String) -> Unit,
    onOpenFile: (item: FileItem, siblings: List<FileItem>) -> Unit,
    onToggleAnalyzer: () -> Unit,
    onNavigateUp: () -> Unit,
    onToggleSearch: (Boolean) -> Unit,
    onRunSearch: (SearchFilter) -> Unit,
    onApplySortView: (SortConfig, Boolean, Boolean) -> Unit,
    onToggleSelect: (String) -> Unit,
    onSetSelection: (Set<String>) -> Unit,
    onSelectAll: () -> Unit,
    onInvertSelect: () -> Unit,
    onClearSelect: () -> Unit,
    onTogglePinPath: (path: String, name: String, isDir: Boolean) -> Unit,
    onArchiveSelectedFolders: () -> Unit,
    onUnarchiveFolder: (String) -> Unit,
    onDismissArchiveGuide: () -> Unit,
    onCopyOrCut: (isCut: Boolean) -> Unit,
    onPaste: () -> Unit,
    onDeleteSelected: () -> Unit,
    onMoveToVault: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onCreateFile: (String) -> Unit,
    onRenameSingle: (oldPath: String, newName: String) -> Unit,
    onPreviewBatchRename: (List<FileItem>, BatchRenameSpec) -> List<RenamePreviewItem>,
    onApplyBatchRename: (List<RenamePreviewItem>) -> Unit,
    onUndoBatchRename: () -> Unit,
    onCompressZipWithPassword: (String, String?) -> Unit,
    onAddTab: () -> Unit,
    onSwitchTab: (Int) -> Unit,
    onCloseTab: (Int) -> Unit,
    onToggleSplit: () -> Unit,
    onOpenSecondaryDir: (String) -> Unit,
    onNavigateSecondaryUp: () -> Unit,
    onToggleSecondarySelect: (String) -> Unit,
    onSendBetweenPanes: (fromPrimary: Boolean, isCut: Boolean) -> Unit,
    onSecurityScan: (FileItem, Boolean, String?) -> Unit,
    onDismissZipScanPrompt: () -> Unit,
    onProceedExtractZip: (String, String?) -> Unit,
    onDismissZipPassword: () -> Unit,
    onDismissSecurityReport: () -> Unit,
    onExtractAudio: (FileItem) -> Unit,
    onCutAudio: (FileItem, Long, Long, String) -> Unit,
    onConvertImagesToPdf: (List<FileItem>, String, com.raju.vaultx.data.media.PdfPageMode) -> Unit,
    onSaveCustomIcon: (path: String, glyph: String, tint: Long) -> Unit,
    onResetCustomIcon: (path: String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGlobalIconPack: () -> Unit
) {
    val vx = LocalVxColors.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val flingBehavior = rememberAdjustableFlingBehavior(scrollSensitivity)
    val selectionMode = state.selectedPaths.isNotEmpty()

    var overflowOpen by remember { mutableStateOf(false) }
    var showSortDialog by remember { mutableStateOf(false) }
    var showSearchFilterDialog by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var showRenameSingleDialog by remember { mutableStateOf<FileItem?>(null) }
    var showBatchRenameDialog by remember { mutableStateOf(false) }
    var showCompressDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showPropertiesItem by remember { mutableStateOf<FileItem?>(null) }
    var showCustomIconItem by remember { mutableStateOf<FileItem?>(null) }
    var showArchivedDrawer by remember { mutableStateOf(false) }
    var showImageToPdfDialog by remember { mutableStateOf(false) }
    var showAudioCutterItem by remember { mutableStateOf<FileItem?>(null) }

    // WhatsApp-style Pull-Down & Hold 2s state to open Archived Folders!
    var isHoldingPullDown by remember { mutableStateOf(false) }
    var holdProgress by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isHoldingPullDown) {
        if (isHoldingPullDown) {
            val start = System.currentTimeMillis()
            val targetMs = 2000L
            while (isActive && isHoldingPullDown) {
                val elapsed = System.currentTimeMillis() - start
                holdProgress = (elapsed.toFloat() / targetMs.toFloat()).coerceIn(0f, 1f)
                if (elapsed >= targetMs) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    showArchivedDrawer = true
                    isHoldingPullDown = false
                    holdProgress = 0f
                    break
                }
                delay(32L)
            }
        } else {
            holdProgress = 0f
        }
    }

    val displayedItems: List<FileItem> = remember(state.items, state.analyzerEntries, state.analyzerMode) {
        if (state.analyzerMode) state.analyzerEntries.map { it.item } else state.items
    }
    val selectedItems = remember(displayedItems, state.selectedPaths) {
        displayedItems.filter { it.path in state.selectedPaths }
    }

    // Fast selected size calculation (instant for files; async recursive sum for folders!)
    val selectedDirectBytes = remember(selectedItems) {
        selectedItems.sumOf { if (!it.isDirectory || state.analyzerMode) it.sizeBytes.coerceAtLeast(0L) else 0L }
    }
    val hasUncalculatedFolder = remember(selectedItems, state.analyzerMode) {
        !state.analyzerMode && selectedItems.any { it.isDirectory }
    }
    var selectedTotalBytes by remember(selectedDirectBytes) { mutableLongStateOf(selectedDirectBytes) }
    var calculatingSelectedSize by remember { mutableStateOf(false) }

    LaunchedEffect(selectedItems, state.analyzerMode) {
        if (selectedItems.isEmpty()) {
            selectedTotalBytes = 0L
            calculatingSelectedSize = false
            return@LaunchedEffect
        }
        if (!hasUncalculatedFolder) {
            selectedTotalBytes = selectedDirectBytes
            calculatingSelectedSize = false
            return@LaunchedEffect
        }
        calculatingSelectedSize = true
        val total = withContext(Dispatchers.IO) {
            var sum = 0L
            val stack = java.util.ArrayDeque<File>()
            for (it in selectedItems) {
                val f = File(it.path)
                if (f.isDirectory) stack.push(f)
                else sum += it.sizeBytes.coerceAtLeast(0L)
            }
            var visited = 0
            while (stack.isNotEmpty() && visited < 40000) {
                val cur = stack.pop()
                val children = cur.listFiles() ?: continue
                for (c in children) {
                    visited++
                    if (c.isDirectory) stack.push(c)
                    else sum += c.length()
                    if (visited >= 40000) break
                }
            }
            sum
        }
        selectedTotalBytes = total
        calculatingSelectedSize = false
    }

    val secondarySelectedItems = remember(state.secondaryItems, state.secondarySelectedPaths) {
        state.secondaryItems.filter { it.path in state.secondarySelectedPaths }
    }
    val secondarySelectedBytes = remember(secondarySelectedItems) {
        secondarySelectedItems.sumOf { if (it.isDirectory) 0L else it.sizeBytes.coerceAtLeast(0L) }
    }

    // Movable split-screen compartment ratio (0.22..0.78), remembers last dragged position!
    var splitRatio by remember(savedSplitRatio) { mutableFloatStateOf(savedSplitRatio.coerceIn(0.22f, 0.78f)) }
    var totalSplitHeightPx by remember { mutableFloatStateOf(0f) }

    val matchingVolume = remember(state.currentPath, volumes) {
        volumes.firstOrNull { state.currentPath.startsWith(it.rootPath) }
    }
    val topTitle = when {
        state.categorySelectedFolder != null -> File(state.categorySelectedFolder).name.ifBlank { state.categoryTitle ?: "Media" }
        state.categoryTitle != null -> state.categoryTitle
        matchingVolume != null && state.currentPath == matchingVolume.rootPath -> matchingVolume.label
        state.currentPath.isNotBlank() -> File(state.currentPath).name.ifBlank { "Storage" }
        else -> "Files"
    }
    val isInSubfolder = matchingVolume != null && state.currentPath != matchingVolume.rootPath

    val normalListState = rememberLazyListState()
    val analyzerListState = rememberLazyListState()
    val gridState = rememberLazyGridState()

    LaunchedEffect(state.analyzerSessionId, state.analyzerEntries.isNotEmpty()) {
        if (state.analyzerMode && state.analyzerEntries.isNotEmpty() && !analyzerListState.isScrollInProgress) {
            analyzerListState.scrollToItem(0)
        }
    }
    LaunchedEffect(state.currentPath, state.categoryKey, state.categorySelectedFolder) {
        normalListState.scrollToItem(0)
        gridState.scrollToItem(0)
    }

    val activeAtTop by remember {
        derivedStateOf {
            when {
                state.analyzerMode -> analyzerListState.firstVisibleItemIndex == 0 && analyzerListState.firstVisibleItemScrollOffset == 0
                state.sortConfig.viewMode.columns > 1 -> gridState.firstVisibleItemIndex == 0 && gridState.firstVisibleItemScrollOffset == 0
                else -> normalListState.firstVisibleItemIndex == 0 && normalListState.firstVisibleItemScrollOffset == 0
            }
        }
    }

    // Detects drag-down while scrolled at top & holds for 2 seconds to open Archived Folders!
    val pullDownArchiveModifier = if (state.currentPath.isNotBlank() && !selectionMode) {
        Modifier.pointerInput(state.currentPath, activeAtTop) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val startY = down.position.y
                var pulledEnough = false
                do {
                    val event = awaitPointerEvent()
                    val first = event.changes.firstOrNull() ?: break
                    val dy = first.position.y - startY
                    if (activeAtTop && dy > 70f) {
                        if (!pulledEnough) {
                            pulledEnough = true
                            isHoldingPullDown = true
                        }
                    } else if (dy < 30f && pulledEnough) {
                        pulledEnough = false
                        isHoldingPullDown = false
                    }
                } while (event.changes.any { it.pressed })
                isHoldingPullDown = false
            }
        }
    } else Modifier

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 1. Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(vx.topBarBg)
                .statusBarsPadding()
                .height(56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                IconButton(onClick = onClearSelect) {
                    Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${state.selectedPaths.size} selected",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    val sizeLine = when {
                        calculatingSelectedSize -> "${formatSize(selectedTotalBytes)} + calculating..."
                        state.selectedPaths.size > 1 -> "${formatSize(selectedTotalBytes)} total"
                        else -> formatSize(selectedTotalBytes)
                    }
                    Text(
                        sizeLine,
                        color = Color(0xFF7DD3FC),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onSelectAll) {
                    Icon(Icons.Filled.SelectAll, contentDescription = "Select All", tint = Color.White)
                }
                IconButton(onClick = onInvertSelect) {
                    Icon(Icons.Filled.FlipToFront, contentDescription = "Invert", tint = Color.White)
                }
            } else if (state.searchActive) {
                IconButton(onClick = { onToggleSearch(false) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Close Search", tint = Color.White)
                }
                TextField(
                    value = state.searchFilter.query,
                    onValueChange = { q -> onRunSearch(state.searchFilter.copy(query = q)) },
                    placeholder = {
                        Text(
                            if (state.searchFilter.globalRecursive) "Global search..." else "Search in folder...",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 14.sp
                        )
                    },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = Color.White,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { showSearchFilterDialog = true }) {
                    Icon(Icons.Filled.FilterList, contentDescription = "Filters", tint = Color(0xFF38BDF8))
                }
            } else {
                if (state.categorySelectedFolder != null) {
                    IconButton(onClick = onNavigateUp) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                } else {
                    IconButton(onClick = onOpenDrawer) {
                        Icon(Icons.Filled.Menu, contentDescription = "Menu", tint = Color.White)
                    }
                }
                Text(
                    topTitle,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 4.dp)
                )
                IconButton(onClick = { onToggleSearch(true) }) {
                    Icon(Icons.Filled.Search, contentDescription = "Search", tint = Color.White)
                }
                IconButton(onClick = onToggleSplit) {
                    Icon(Icons.Filled.Splitscreen, contentDescription = "Split Screen", tint = if (state.splitEnabled) Color(0xFF38BDF8) else Color.White)
                }
                IconButton(onClick = onAddTab) {
                    Icon(Icons.Filled.AddBox, contentDescription = "New Tab", tint = Color.White)
                }
                if (!state.isShowingCategoryFolders) {
                    IconButton(onClick = { showSortDialog = true }) {
                        Icon(Icons.Filled.Tune, contentDescription = "Sort & View", tint = Color.White)
                    }
                }
                Box {
                    IconButton(onClick = { overflowOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = Color.White)
                    }
                    DropdownMenu(expanded = overflowOpen, onDismissRequest = { overflowOpen = false }) {
                        if (state.currentPath.isNotBlank()) {
                            DropdownMenuItem(
                                text = { Text("New Folder") },
                                leadingIcon = { Icon(Icons.Filled.CreateNewFolder, null) },
                                onClick = { overflowOpen = false; showNewFolderDialog = true }
                            )
                            DropdownMenuItem(
                                text = { Text("New File") },
                                leadingIcon = { Icon(Icons.Filled.NoteAdd, null) },
                                onClick = { overflowOpen = false; showNewFileDialog = true }
                            )
                        }
                        if (!state.isShowingCategoryFolders) {
                            DropdownMenuItem(
                                text = { Text("Select All") },
                                leadingIcon = { Icon(Icons.Filled.SelectAll, null) },
                                onClick = { overflowOpen = false; onSelectAll() }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(if (showHidden) "Hide Dotfiles" else "Show Dotfiles") },
                            leadingIcon = { Icon(Icons.Filled.Visibility, null) },
                            onClick = { overflowOpen = false; onApplySortView(state.sortConfig, false, !showHidden) }
                        )
                        DropdownMenuItem(
                            text = { Text("Change Icon Pack") },
                            leadingIcon = { Icon(Icons.Filled.Palette, null) },
                            onClick = { overflowOpen = false; onOpenGlobalIconPack() }
                        )
                        DropdownMenuItem(
                            text = { Text("Settings") },
                            leadingIcon = { Icon(Icons.Filled.Settings, null) },
                            onClick = { overflowOpen = false; onOpenSettings() }
                        )
                    }
                }
            }
        }

        if (state.tabs.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(vx.topBarBg.copy(alpha = 0.94f))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                state.tabs.forEachIndexed { idx, tab ->
                    val active = idx == state.activeTabIndex
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (active) Color(0xFF0284C7) else Color(0xFF232934))
                            .clickable { onSwitchTab(idx) }
                            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tab.title, color = Color.White, fontSize = 11.5.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Filled.Close, contentDescription = "Close tab", tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(14.dp).clickable { onCloseTab(idx) })
                    }
                }
                IconButton(onClick = onAddTab, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Filled.Add, contentDescription = "Add tab", tint = Color(0xFF38BDF8), modifier = Modifier.size(16.dp))
                }
            }
        }

        // 2. Breadcrumb + Storage Analyzer Pill
        if (state.currentPath.isNotBlank()) {
            BreadcrumbAnalyzerBar(
                currentPath = state.currentPath,
                volume = matchingVolume,
                usedPercent = matchingVolume?.usedPercent ?: state.volumeUsedPercent,
                analyzerMode = state.analyzerMode,
                analyzerCalculating = state.analyzerCalculating,
                showUpArrow = isInSubfolder,
                onHome = onNavigateHome,
                onOpenPath = onOpenDirectory,
                onToggleAnalyzer = onToggleAnalyzer,
                onUp = onNavigateUp
            )
            HorizontalDivider(color = vx.dividerColor, thickness = 0.75.dp)
        } else if (state.categoryKey != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(vx.breadcrumbBg)
                    .height(38.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Home, null, tint = vx.subtitleText, modifier = Modifier.size(18.dp).clickable(onClick = onNavigateHome))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = vx.subtitleText, modifier = Modifier.size(16.dp))
                Text(
                    state.categoryTitle ?: "",
                    fontSize = 12.5.sp,
                    color = if (state.categorySelectedFolder == null) vx.primaryText else vx.subtitleText,
                    fontWeight = if (state.categorySelectedFolder == null) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.clickable { if (state.categorySelectedFolder != null) onNavigateUp() }
                )
                if (state.categorySelectedFolder != null) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = vx.subtitleText, modifier = Modifier.size(16.dp))
                    Text(
                        File(state.categorySelectedFolder).name,
                        fontSize = 12.5.sp,
                        color = vx.primaryText,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            HorizontalDivider(color = vx.dividerColor, thickness = 0.75.dp)
        }

        // Pull-down 2-Second Hold Progress Indicator for Archived Folders!
        if (isHoldingPullDown || holdProgress > 0.01f) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF132C2A))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Archive, null, tint = Color(0xFF2DD4BF), modifier = Modifier.size(18.dp))
                    Text(
                        "Keep holding to open Archived Folders (${archivedFolders.size})...",
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { holdProgress },
                    color = Color(0xFF2DD4BF),
                    trackColor = Color(0x33FFFFFF),
                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                )
            }
        }

        // Clipboard Paste Banner
        if (state.clipboard != null && state.currentPath.isNotBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("${state.clipboard.paths.size} item(s) ready to ${if (state.clipboard.isCut) "Move" else "Copy"}", color = vx.primaryText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Button(onClick = onPaste, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                    Text("Paste Here", fontSize = 12.sp)
                }
            }
        }

        if (state.lastRenameUndo != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0x2814B8A6))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Batch rename applied (${state.lastRenameUndo.pairs.size} files)", color = vx.primaryText, fontSize = 12.sp)
                TextButton(onClick = onUndoBatchRename) { Text("UNDO", fontWeight = FontWeight.Bold) }
            }
        }

        // 3. Main File/Folder List + Movable Split-Screen Compartment
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onSizeChanged { sz -> if (sz.height > 0) totalSplitHeightPx = sz.height.toFloat() }
        ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(if (state.splitEnabled) splitRatio.coerceIn(0.22f, 0.78f) else 1f)
                .then(pullDownArchiveModifier)
        ) {
            if (state.loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            } else if (state.isShowingCategoryFolders) {
                if (state.categoryFolders.isEmpty()) {
                    EmptyPlaceholder("No ${state.categoryTitle?.lowercase() ?: "media"} folders found")
                } else {
                    LazyColumn(Modifier.fillMaxSize(), flingBehavior = flingBehavior) {
                        items(state.categoryFolders, key = { it.folderPath }) { group ->
                            CategoryFolderRow(group = group, iconPack = iconPack, onClick = { onOpenCategoryFolder(group.folderPath) })
                            HorizontalDivider(color = vx.dividerColor, thickness = 0.5.dp)
                        }
                    }
                }
            } else if (state.analyzerMode) {
                if (state.analyzerEntries.isEmpty() && !state.analyzerCalculating) {
                    EmptyPlaceholder("Folder is empty")
                } else {
                    val paths = remember(state.analyzerEntries) { state.analyzerEntries.map { it.item.path } }
                    val dragMod = rememberDragSelectModifierForList(
                        listState = analyzerListState,
                        itemPaths = paths,
                        currentSelection = state.selectedPaths,
                        onSelectionChanged = onSetSelection,
                        onHaptic = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                    )
                    LazyColumn(
                        state = analyzerListState,
                        flingBehavior = flingBehavior,
                        modifier = Modifier.fillMaxSize().then(dragMod)
                    ) {
                        items(items = state.analyzerEntries, key = { it.item.path }, contentType = { "analyzer_row" }) { entry ->
                            val selected = entry.item.path in state.selectedPaths
                            val isPinned = entry.item.path in pinnedPaths
                            AnalyzerFileRow(
                                entry = entry,
                                selected = selected,
                                isPinned = isPinned,
                                iconPack = iconPack,
                                customIcon = customIcons[entry.item.path],
                                onClick = {
                                    if (selectionMode) onToggleSelect(entry.item.path)
                                    else if (entry.item.isDirectory) onOpenDirectory(entry.item.path)
                                    else onOpenFile(entry.item, displayedItems)
                                },
                                onLongClick = { onToggleSelect(entry.item.path) }
                            )
                            HorizontalDivider(color = vx.dividerColor, thickness = 0.5.dp)
                        }
                    }
                }
            } else if (state.items.isEmpty()) {
                EmptyPlaceholder("Folder is empty")
            } else if (state.sortConfig.viewMode.columns > 1) {
                val paths = remember(state.items) { state.items.map { it.path } }
                val dragMod = rememberDragSelectModifierForGrid(
                    gridState = gridState,
                    itemPaths = paths,
                    currentSelection = state.selectedPaths,
                    onSelectionChanged = onSetSelection,
                    onHaptic = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                )
                LazyVerticalGrid(
                    state = gridState,
                    flingBehavior = flingBehavior,
                    columns = GridCells.Fixed(state.sortConfig.viewMode.columns),
                    modifier = Modifier.fillMaxSize().padding(8.dp).then(dragMod),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(items = state.items, key = { it.path }, contentType = { "grid_cell" }) { item ->
                        val selected = item.path in state.selectedPaths
                        val isPinned = item.path in pinnedPaths
                        GridFileCell(
                            item = item,
                            selected = selected,
                            isPinned = isPinned,
                            iconPack = iconPack,
                            customIcon = customIcons[item.path],
                            onClick = {
                                if (selectionMode) onToggleSelect(item.path)
                                else if (item.isDirectory) onOpenDirectory(item.path)
                                else onOpenFile(item, state.items)
                            },
                            onLongClick = { onToggleSelect(item.path) }
                        )
                    }
                }
            } else {
                val compact = state.sortConfig.viewMode == ViewLayoutMode.COMPACT_LIST
                val paths = remember(state.items) { state.items.map { it.path } }
                val dragMod = rememberDragSelectModifierForList(
                    listState = normalListState,
                    itemPaths = paths,
                    currentSelection = state.selectedPaths,
                    onSelectionChanged = onSetSelection,
                    onHaptic = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                )
                LazyColumn(
                    state = normalListState,
                    flingBehavior = flingBehavior,
                    modifier = Modifier.fillMaxSize().then(dragMod)
                ) {
                    items(items = state.items, key = { it.path }, contentType = { "file_row" }) { item ->
                        val selected = item.path in state.selectedPaths
                        val isPinned = item.path in pinnedPaths
                        StandardFileRow(
                            item = item,
                            compact = compact,
                            selected = selected,
                            isPinned = isPinned,
                            iconPack = iconPack,
                            customIcon = customIcons[item.path],
                            onClick = {
                                if (selectionMode) onToggleSelect(item.path)
                                else if (item.isDirectory) onOpenDirectory(item.path)
                                else onOpenFile(item, state.items)
                            },
                            onLongClick = { onToggleSelect(item.path) }
                        )
                        HorizontalDivider(color = vx.dividerColor, thickness = 0.5.dp)
                    }
                }
            }
        }

        if (state.splitEnabled) {
            val latestRatio by rememberUpdatedState(splitRatio)
            // Draggable Split Compartment Handle (drag up/down smoothly; double-tap to center 50/50!)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .background(Color(0xFF0E1726))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                splitRatio = 0.50f
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSaveSplitRatio(0.50f)
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                            onDragEnd = { onSaveSplitRatio(latestRatio) },
                            onDragCancel = { onSaveSplitRatio(latestRatio) },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                val totalH = totalSplitHeightPx.coerceAtLeast(320f)
                                splitRatio = (splitRatio + dragAmount / totalH).coerceIn(0.22f, 0.78f)
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                HorizontalDivider(color = Color(0x5538BDF8), thickness = 1.dp)
                Box(
                    modifier = Modifier
                        .width(54.dp)
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xFF38BDF8))
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight((1f - splitRatio).coerceIn(0.22f, 0.78f))
                    .background(MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().background(Color(0xFF132234)).padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onNavigateSecondaryUp, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardReturn, "Up", tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(
                            File(state.secondaryPath).name.ifBlank { state.secondaryPath },
                            color = Color(0xFF7DD3FC), fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        if (state.secondarySelectedPaths.isNotEmpty()) {
                            Text(
                                "${state.secondarySelectedPaths.size} sel • ${formatSize(secondarySelectedBytes)}",
                                color = Color(0xFFCBD5E1), fontSize = 10.sp, maxLines = 1
                            )
                        }
                    }
                    volumes.forEach { vol ->
                        TextButton(onClick = { onOpenSecondaryDir(vol.rootPath) }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp), modifier = Modifier.height(26.dp)) {
                            Text(if (vol.isUsbOtg) "USB" else if (vol.isRemovable) "SD" else "Int", color = Color.White, fontSize = 10.5.sp)
                        }
                    }
                    if (state.selectedPaths.isNotEmpty()) {
                        TextButton(onClick = { onSendBetweenPanes(true, false) }, contentPadding = PaddingValues(horizontal = 5.dp), modifier = Modifier.height(26.dp)) {
                            Text("↓Copy", color = Color(0xFF4ADE80), fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = { onSendBetweenPanes(true, true) }, contentPadding = PaddingValues(horizontal = 5.dp), modifier = Modifier.height(26.dp)) {
                            Text("↓Move", color = Color(0xFFF59E0B), fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (state.secondarySelectedPaths.isNotEmpty()) {
                        TextButton(onClick = { onSendBetweenPanes(false, false) }, contentPadding = PaddingValues(horizontal = 5.dp), modifier = Modifier.height(26.dp)) {
                            Text("↑Copy", color = Color(0xFF4ADE80), fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = { onSendBetweenPanes(false, true) }, contentPadding = PaddingValues(horizontal = 5.dp), modifier = Modifier.height(26.dp)) {
                            Text("↑Move", color = Color(0xFFF59E0B), fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(onClick = onToggleSplit, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Filled.Close, "Close Split", tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                }
                LazyColumn(modifier = Modifier.weight(1f), flingBehavior = flingBehavior) {
                    items(state.secondaryItems, key = { "sec_${it.path}" }) { sItem ->
                        val sChecked = sItem.path in state.secondarySelectedPaths
                        StandardFileRow(
                            item = sItem, compact = true, selected = sChecked, isPinned = false,
                            iconPack = iconPack, customIcon = customIcons[sItem.path],
                            onClick = {
                                if (state.secondarySelectedPaths.isNotEmpty()) onToggleSecondarySelect(sItem.path)
                                else if (sItem.isDirectory) onOpenSecondaryDir(sItem.path)
                                else onOpenFile(sItem, state.secondaryItems)
                            },
                            onLongClick = { onToggleSecondarySelect(sItem.path) }
                        )
                        HorizontalDivider(color = vx.dividerColor, thickness = 0.5.dp)
                    }
                }
            }
        }
        } // end split-capable pane Column

        // 4. Multi-Select Bottom Action Bar (now includes Archive for Folders!)
        if (selectionMode) {
            MultiSelectBottomBar(
                selectedItems = selectedItems,
                pinnedPaths = pinnedPaths,
                onCopy = { onCopyOrCut(false) },
                onMove = { onCopyOrCut(true) },
                onRename = {
                    if (selectedItems.size == 1) showRenameSingleDialog = selectedItems.first()
                    else showBatchRenameDialog = true
                },
                onDelete = { showDeleteConfirm = true },
                onMoveToVault = onMoveToVault,
                onArchiveFolders = onArchiveSelectedFolders,
                onPinToggle = {
                    selectedItems.forEach { onTogglePinPath(it.path, it.name, it.isDirectory) }
                    onClearSelect()
                },
                onShare = { shareFiles(context, selectedItems); onClearSelect() },
                onCompress = { showCompressDialog = true },
                onSecurityScan = { selectedItems.firstOrNull()?.let { onSecurityScan(it, false, null) } },
                onExtractAudio = { selectedItems.firstOrNull()?.let { onExtractAudio(it) } },
                onCutAudio = { selectedItems.firstOrNull()?.let { showAudioCutterItem = it } },
                onImagesToPdf = { showImageToPdfDialog = true },
                onChangeIcon = { selectedItems.firstOrNull()?.let { showCustomIconItem = it } },
                onProperties = { selectedItems.firstOrNull()?.let { showPropertiesItem = it } }
            )
        }
    }

    // Archive Guide Dialog (explicitly informs user how to open Archived Folders!)
    state.archiveGuideMessage?.let { guide ->
        AlertDialog(
            onDismissRequest = onDismissArchiveGuide,
            icon = { Icon(Icons.Filled.Archive, null, tint = Color(0xFF2DD4BF)) },
            title = { Text("Folder Archived", fontWeight = FontWeight.Bold) },
            text = { Text(guide, fontSize = 14.sp) },
            confirmButton = { Button(onClick = onDismissArchiveGuide) { Text("Got It") } }
        )
    }

    // Archived Folders Drawer Dialog (opened by Pull-Down & Hold 2s!)
    if (showArchivedDrawer) {
        AlertDialog(
            onDismissRequest = { showArchivedDrawer = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Archive, null, tint = Color(0xFF2DD4BF))
                    Text("Archived Folders (${archivedFolders.size})", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                if (archivedFolders.isEmpty()) {
                    Text(
                        "No archived folders yet.\n\nLong-press any folder → More → Archive Folder to hide clutter from your main list.",
                        fontSize = 13.5.sp,
                        color = vx.subtitleText
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(archivedFolders, key = { it.path }) { arch ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(vx.cardBg)
                                    .clickable {
                                        showArchivedDrawer = false
                                        onOpenDirectory(arch.path)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Folder, null, tint = vx.folderClassicGold, modifier = Modifier.size(28.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(arch.displayName, color = vx.primaryText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(arch.path, color = vx.subtitleText, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                TextButton(onClick = { onUnarchiveFolder(arch.path) }) {
                                    Text("Unarchive", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { showArchivedDrawer = false }) { Text("Close") } }
        )
    }

    if (showSortDialog) SortAndViewDialog(state.sortConfig, showHidden, onApplySortView) { showSortDialog = false }
    if (showSearchFilterDialog) SearchFilterDialog(state.searchFilter, onRunSearch) { showSearchFilterDialog = false }
    if (showNewFolderDialog) SingleTextInputDialog("New Folder", "Folder name", onConfirm = onCreateFolder) { showNewFolderDialog = false }
    if (showNewFileDialog) SingleTextInputDialog("New File", "File name (e.g. notes.txt)", onConfirm = onCreateFile) { showNewFileDialog = false }
    showRenameSingleDialog?.let { item ->
        SingleTextInputDialog("Rename", "New name", item.name, "Rename", { onRenameSingle(item.path, it) }) { showRenameSingleDialog = null }
    }
    if (showBatchRenameDialog && selectedItems.size >= 2) {
        BatchRenameDialog(selectedItems, { spec -> onPreviewBatchRename(selectedItems, spec) }, { p -> showBatchRenameDialog = false; onApplyBatchRename(p) }) {
            showBatchRenameDialog = false
        }
    }
    if (showCompressDialog) {
        CompressZipDialog(
            defaultName = (selectedItems.firstOrNull()?.name?.substringBeforeLast('.') ?: "archive") + ".zip",
            onCreateZip = onCompressZipWithPassword,
            onDismiss = { showCompressDialog = false }
        )
    }
    if (showImageToPdfDialog) {
        val imgs = selectedItems.filter { it.isImage }
        if (imgs.isNotEmpty()) {
            ImageToPdfDialog(selectedImages = imgs, onGeneratePdf = onConvertImagesToPdf, onDismiss = { showImageToPdfDialog = false })
        } else showImageToPdfDialog = false
    }
    showAudioCutterItem?.let { aud ->
        AudioCutterDialog(audioItem = aud, onCut = { s, e, nm -> onCutAudio(aud, s, e, nm) }, onDismiss = { showAudioCutterItem = null })
    }
    state.pendingZipScanPrompt?.let { zipItem ->
        ZipScanPromptDialog(
            archiveName = zipItem.name,
            onScanFirst = { onDismissZipScanPrompt(); onSecurityScan(zipItem, true, null) },
            onExtractWithoutScan = { onDismissZipScanPrompt(); onProceedExtractZip(zipItem.path, null) },
            onDismiss = onDismissZipScanPrompt
        )
    }
    state.pendingZipPassword?.let { req ->
        ZipPasswordPromptDialog(
            archiveName = File(req.zipPath).name,
            errorText = req.errorText,
            onSubmitPassword = { pwd ->
                onDismissZipPassword()
                if (req.scanFirst) onSecurityScan(FileItem(File(req.zipPath).name, req.zipPath, false, 0L, 0L, extension = "zip"), true, pwd)
                else onProceedExtractZip(req.zipPath, pwd)
            },
            onDismiss = onDismissZipPassword
        )
    }
    if (state.scanningMessage != null || state.securityScanResult != null) {
        SecurityReportDialog(
            result = state.securityScanResult,
            scanningMessage = state.scanningMessage,
            showExtractAfterScan = state.showExtractAfterScanForZip != null,
            onProceedExtract = { state.showExtractAfterScanForZip?.let { zp -> onProceedExtractZip(zp, null) } },
            onDismiss = onDismissSecurityReport
        )
    }
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete ${selectedItems.size} item(s)?", fontWeight = FontWeight.Bold) },
            text = { Text("Selected files/folders will be permanently removed from storage.") },
            confirmButton = {
                Button(colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)), onClick = { showDeleteConfirm = false; onDeleteSelected() }) {
                    Text("Delete", color = Color.White)
                }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } }
        )
    }
    showPropertiesItem?.let { FilePropertiesDialog(it) { showPropertiesItem = null } }
    showCustomIconItem?.let { item ->
        CustomItemIconDialog(
            itemName = item.name,
            existing = customIcons[item.path],
            onSave = { g, t -> showCustomIconItem = null; onSaveCustomIcon(item.path, g, t) },
            onReset = { showCustomIconItem = null; onResetCustomIcon(item.path) },
            onDismiss = { showCustomIconItem = null }
        )
    }
}

@Composable
private fun rememberDragSelectModifierForList(
    listState: LazyListState,
    itemPaths: List<String>,
    currentSelection: Set<String>,
    onSelectionChanged: (Set<String>) -> Unit,
    onHaptic: () -> Unit
): Modifier {
    val latestPaths by rememberUpdatedState(itemPaths)
    val latestSel by rememberUpdatedState(currentSelection)
    val latestCallback by rememberUpdatedState(onSelectionChanged)
    var autoScrollSpeed by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(autoScrollSpeed) {
        while (isActive && autoScrollSpeed != 0f) {
            listState.scrollBy(autoScrollSpeed)
            delay(16L)
        }
    }

    return Modifier.pointerInput(listState) {
        var anchorIdx = -1
        var baseSelection = emptySet<String>()
        var lastIdx = -1

        fun hitIndexAtY(y: Float): Int {
            val hit = listState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                y >= info.offset && y <= (info.offset + info.size)
            }
            return hit?.index ?: -1
        }

        detectDragGesturesAfterLongPress(
            onDragStart = { startOffset ->
                val idx = hitIndexAtY(startOffset.y)
                if (idx in latestPaths.indices) {
                    anchorIdx = idx
                    lastIdx = idx
                    baseSelection = latestSel
                    latestCallback(baseSelection + latestPaths[idx])
                    onHaptic()
                }
            },
            onDragEnd = { anchorIdx = -1; lastIdx = -1; autoScrollSpeed = 0f },
            onDragCancel = { anchorIdx = -1; lastIdx = -1; autoScrollSpeed = 0f },
            onDrag = { change, _ ->
                if (anchorIdx < 0) return@detectDragGesturesAfterLongPress
                change.consume()
                val y = change.position.y
                val vpHeight = listState.layoutInfo.viewportSize.height.toFloat()
                autoScrollSpeed = when {
                    y < 110f -> -24f
                    y > vpHeight - 110f -> 24f
                    else -> 0f
                }
                val curIdx = hitIndexAtY(y)
                if (curIdx in latestPaths.indices && curIdx != lastIdx) {
                    lastIdx = curIdx
                    val lo = min(anchorIdx, curIdx)
                    val hi = max(anchorIdx, curIdx)
                    latestCallback(baseSelection + latestPaths.subList(lo, hi + 1).toSet())
                }
            }
        )
    }
}

@Composable
private fun rememberDragSelectModifierForGrid(
    gridState: LazyGridState,
    itemPaths: List<String>,
    currentSelection: Set<String>,
    onSelectionChanged: (Set<String>) -> Unit,
    onHaptic: () -> Unit
): Modifier {
    val latestPaths by rememberUpdatedState(itemPaths)
    val latestSel by rememberUpdatedState(currentSelection)
    val latestCallback by rememberUpdatedState(onSelectionChanged)
    var autoScrollSpeed by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(autoScrollSpeed) {
        while (isActive && autoScrollSpeed != 0f) {
            gridState.scrollBy(autoScrollSpeed)
            delay(16L)
        }
    }

    return Modifier.pointerInput(gridState) {
        var anchorIdx = -1
        var baseSelection = emptySet<String>()
        var lastIdx = -1

        fun hitIndexAt(x: Float, y: Float): Int {
            val hit = gridState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                x >= info.offset.x && x <= (info.offset.x + info.size.width) &&
                    y >= info.offset.y && y <= (info.offset.y + info.size.height)
            }
            return hit?.index ?: -1
        }

        detectDragGesturesAfterLongPress(
            onDragStart = { startOffset ->
                val idx = hitIndexAt(startOffset.x, startOffset.y)
                if (idx in latestPaths.indices) {
                    anchorIdx = idx
                    lastIdx = idx
                    baseSelection = latestSel
                    latestCallback(baseSelection + latestPaths[idx])
                    onHaptic()
                }
            },
            onDragEnd = { anchorIdx = -1; lastIdx = -1; autoScrollSpeed = 0f },
            onDragCancel = { anchorIdx = -1; lastIdx = -1; autoScrollSpeed = 0f },
            onDrag = { change, _ ->
                if (anchorIdx < 0) return@detectDragGesturesAfterLongPress
                change.consume()
                val y = change.position.y
                val vpHeight = gridState.layoutInfo.viewportSize.height.toFloat()
                autoScrollSpeed = when {
                    y < 110f -> -24f
                    y > vpHeight - 110f -> 24f
                    else -> 0f
                }
                val curIdx = hitIndexAt(change.position.x, y)
                if (curIdx in latestPaths.indices && curIdx != lastIdx) {
                    lastIdx = curIdx
                    val lo = min(anchorIdx, curIdx)
                    val hi = max(anchorIdx, curIdx)
                    latestCallback(baseSelection + latestPaths.subList(lo, hi + 1).toSet())
                }
            }
        )
    }
}

@Composable
private fun CategoryFolderRow(group: CategoryFolderGroup, iconPack: IconPackStyle, onClick: () -> Unit) {
    val vx = LocalVxColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (group.coverItem != null && (group.coverItem.isImage || group.coverItem.isVideo || group.coverItem.isAudio)) {
            Box(modifier = Modifier.size(50.dp)) {
                FileThumbnailOrIcon(group.coverItem, iconPack, null, size = 50.dp)
                Icon(
                    Icons.Filled.Folder,
                    contentDescription = null,
                    tint = vx.folderClassicGold,
                    modifier = Modifier.align(Alignment.BottomEnd).size(19.dp).background(Color(0xBB000000), RoundedCornerShape(4.dp)).padding(1.dp)
                )
            }
        } else {
            Icon(Icons.Filled.Folder, contentDescription = null, tint = vx.folderClassicGold, modifier = Modifier.size(48.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(group.folderName, color = vx.primaryText, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Text("${group.itemCount} items • ${group.formattedTotal}", color = vx.subtitleText, fontSize = 12.5.sp)
        }
        Spacer(Modifier.width(8.dp))
        Text(group.formattedDate, color = vx.subtitleText, fontSize = 12.sp)
    }
}

@Composable
private fun BreadcrumbAnalyzerBar(
    currentPath: String,
    volume: StorageVolumeInfo?,
    usedPercent: Int,
    analyzerMode: Boolean,
    analyzerCalculating: Boolean,
    showUpArrow: Boolean,
    onHome: () -> Unit,
    onOpenPath: (String) -> Unit,
    onToggleAnalyzer: () -> Unit,
    onUp: () -> Unit
) {
    val vx = LocalVxColors.current
    val scrollState = rememberScrollState()

    val crumbs = remember(currentPath, volume) {
        if (volume == null) emptyList()
        else {
            val rel = currentPath.removePrefix(volume.rootPath).trim('/')
            val segs = if (rel.isEmpty()) emptyList() else rel.split('/')
            val list = mutableListOf(volume.label to volume.rootPath)
            var acc = volume.rootPath
            for (s in segs) {
                acc = "$acc/$s"
                list.add(s to acc)
            }
            list
        }
    }

    LaunchedEffect(crumbs.size) { scrollState.animateScrollTo(scrollState.maxValue) }

    Row(
        modifier = Modifier.fillMaxWidth().background(vx.breadcrumbBg).height(42.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(modifier = Modifier.weight(1f).horizontalScroll(scrollState), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Home, "Home", tint = vx.subtitleText, modifier = Modifier.size(20.dp).clickable(onClick = onHome))
            crumbs.forEachIndexed { idx, (label, path) ->
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = vx.subtitleText, modifier = Modifier.size(16.dp))
                if (idx == 0) {
                    Icon(
                        if (volume?.isUsbOtg == true) Icons.Filled.Usb else if (volume?.isRemovable == true) Icons.Filled.SdCard else Icons.Filled.Storage,
                        null, tint = vx.subtitleText, modifier = Modifier.size(15.dp).padding(end = 3.dp)
                    )
                }
                Text(
                    label,
                    fontSize = 13.sp,
                    fontWeight = if (idx == crumbs.lastIndex) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (idx == crumbs.lastIndex) vx.primaryText else vx.subtitleText,
                    modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { onOpenPath(path) }.padding(horizontal = 4.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(if (analyzerMode) MaterialTheme.colorScheme.primary else Color.Transparent)
                .border(1.dp, if (analyzerMode) MaterialTheme.colorScheme.primary else vx.subtitleText.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                .clickable(onClick = onToggleAnalyzer)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (analyzerCalculating) {
                CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.6.dp, color = if (analyzerMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary)
            } else {
                Icon(Icons.Filled.PieChart, "Analyzer", tint = if (analyzerMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
            }
            Text("$usedPercent% USED", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = if (analyzerMode) MaterialTheme.colorScheme.onPrimary else vx.primaryText)
        }
        if (showUpArrow) {
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = onUp, modifier = Modifier.size(30.dp)) {
                Icon(Icons.AutoMirrored.Filled.KeyboardReturn, "Up", tint = vx.primaryText, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/**
 * Bigger, clearer Play-Store File Manager+ matched folder & file rows (48dp icons, 16sp names, ~10 rows per screen).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StandardFileRow(
    item: FileItem,
    compact: Boolean,
    selected: Boolean,
    isPinned: Boolean,
    iconPack: IconPackStyle,
    customIcon: CustomIconEntity?,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val vx = LocalVxColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = if (compact) 7.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FileThumbnailOrIcon(item, iconPack, customIcon, size = if (compact) 38.dp else 48.dp)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    item.name,
                    color = vx.primaryText,
                    fontSize = if (compact) 14.5.sp else 16.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (isPinned) {
                    Spacer(Modifier.width(5.dp))
                    Icon(Icons.Filled.PushPin, "Pinned", tint = vx.pinTeal, modifier = Modifier.size(14.dp))
                }
            }
            Spacer(Modifier.height(3.dp))
            Text(item.formattedSize, fontSize = 12.5.sp, color = vx.subtitleText, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        if (selected) {
            Icon(Icons.Filled.CheckCircle, "Selected", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
        } else {
            Text(item.formattedDate, fontSize = 12.sp, color = vx.subtitleText)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AnalyzerFileRow(
    entry: AnalyzerEntry,
    selected: Boolean,
    isPinned: Boolean,
    iconPack: IconPackStyle,
    customIcon: CustomIconEntity?,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val vx = LocalVxColors.current
    val totalSafe = entry.totalSizeBytes.coerceAtLeast(1L).toFloat()
    val directFraction = (entry.directFilesBytes / totalSafe).coerceIn(0f, 1f) * entry.ratioInCurrentDir
    val subFraction = (entry.subfolderBytes / totalSafe).coerceIn(0f, 1f) * entry.ratioInCurrentDir

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(modifier = Modifier.fillMaxSize().padding(vertical = 3.dp)) {
            if (directFraction > 0.002f) {
                Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(directFraction.coerceIn(0f, 1f)).background(vx.analyzerDirectBlue))
            }
            if (subFraction > 0.002f) {
                val remSpace = (1f - directFraction).coerceAtLeast(0.001f)
                val relSub = (subFraction / remSpace).coerceIn(0f, 1f)
                Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(relSub).background(vx.analyzerSubGreen))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FileThumbnailOrIcon(entry.item, iconPack, customIcon, size = 46.dp)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(entry.item.name, color = vx.primaryText, fontSize = 15.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (isPinned) {
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Filled.PushPin, null, tint = vx.pinTeal, modifier = Modifier.size(14.dp))
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    if (entry.item.isDirectory) "${entry.recursiveFileCount} items (${entry.formattedTotal})" else entry.formattedTotal,
                    fontSize = 12.sp,
                    color = vx.subtitleText
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(entry.formattedPercent, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = vx.primaryText)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridFileCell(
    item: FileItem,
    selected: Boolean,
    isPinned: Boolean,
    iconPack: IconPackStyle,
    customIcon: CustomIconEntity?,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val vx = LocalVxColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.20f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box {
            FileThumbnailOrIcon(item, iconPack, customIcon, size = 62.dp)
            if (isPinned) Icon(Icons.Filled.PushPin, null, tint = vx.pinTeal, modifier = Modifier.align(Alignment.TopEnd).size(15.dp))
            if (selected) Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.BottomEnd).size(20.dp))
        }
        Spacer(Modifier.height(5.dp))
        Text(item.name, color = vx.primaryText, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(item.formattedSize, fontSize = 10.5.sp, color = vx.subtitleText, maxLines = 1)
    }
}

@Composable
private fun MultiSelectBottomBar(
    selectedItems: List<FileItem>,
    pinnedPaths: Set<String>,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onMoveToVault: () -> Unit,
    onArchiveFolders: () -> Unit,
    onPinToggle: () -> Unit,
    onShare: () -> Unit,
    onCompress: () -> Unit,
    onSecurityScan: () -> Unit,
    onExtractAudio: () -> Unit,
    onCutAudio: () -> Unit,
    onImagesToPdf: () -> Unit,
    onChangeIcon: () -> Unit,
    onProperties: () -> Unit
) {
    val vx = LocalVxColors.current
    var moreMenu by remember { mutableStateOf(false) }
    val hasFolders = selectedItems.any { it.isDirectory }

    Surface(color = vx.topBarBg, tonalElevation = 8.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().height(60.dp).padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ActionBarBtn(Icons.Filled.ContentCopy, "Copy", onCopy)
            @Suppress("DEPRECATION")
            ActionBarBtn(Icons.Filled.DriveFileMove, "Move", onMove)
            ActionBarBtn(Icons.Filled.DriveFileRenameOutline, if (selectedItems.size >= 2) "Bulk Ren" else "Rename", onRename)
            ActionBarBtn(Icons.Filled.Lock, "Vault", onMoveToVault)
            ActionBarBtn(Icons.Filled.Delete, "Delete", onDelete)
            Box {
                ActionBarBtn(Icons.Filled.MoreHoriz, "More") { moreMenu = true }
                DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                    val single = selectedItems.singleOrNull()
                    val canScan = single != null && !single.isDirectory && (single.isApk || single.isArchive)
                    val isSingleVideo = single != null && single.isVideo
                    val isSingleAudio = single != null && single.isAudio
                    val allImages = selectedItems.isNotEmpty() && selectedItems.all { it.isImage }

                    if (canScan) {
                        DropdownMenuItem(
                            text = { Text("Security Scan (AI Report)") },
                            leadingIcon = { Icon(Icons.Filled.Shield, null, tint = Color(0xFF38BDF8)) },
                            onClick = { moreMenu = false; onSecurityScan() }
                        )
                    }
                    if (isSingleVideo) {
                        DropdownMenuItem(
                            text = { Text("Extract Audio (.m4a)") },
                            leadingIcon = { Icon(Icons.Filled.Audiotrack, null, tint = Color(0xFF22C55E)) },
                            onClick = { moreMenu = false; onExtractAudio() }
                        )
                    }
                    if (isSingleAudio) {
                        DropdownMenuItem(
                            text = { Text("Cut Audio Clip") },
                            leadingIcon = { Icon(Icons.Filled.ContentCut, null, tint = Color(0xFFF59E0B)) },
                            onClick = { moreMenu = false; onCutAudio() }
                        )
                    }
                    if (allImages) {
                        DropdownMenuItem(
                            text = { Text("Images to PDF") },
                            leadingIcon = { Icon(Icons.Filled.PictureAsPdf, null, tint = Color(0xFFEF4444)) },
                            onClick = { moreMenu = false; onImagesToPdf() }
                        )
                    }
                    if (hasFolders) {
                        DropdownMenuItem(
                            text = { Text("Archive Folder (Hide)") },
                            leadingIcon = { Icon(Icons.Filled.Archive, null, tint = Color(0xFF2DD4BF)) },
                            onClick = { moreMenu = false; onArchiveFolders() }
                        )
                    }
                    val allPinned = selectedItems.isNotEmpty() && selectedItems.all { it.path in pinnedPaths }
                    DropdownMenuItem(
                        text = { Text(if (allPinned) "Unpin" else "Pin Forever") },
                        leadingIcon = { Icon(Icons.Filled.PushPin, null) },
                        onClick = { moreMenu = false; onPinToggle() }
                    )
                    DropdownMenuItem(
                        text = { Text("Share") },
                        leadingIcon = { Icon(Icons.Filled.Share, null) },
                        onClick = { moreMenu = false; onShare() }
                    )
                    DropdownMenuItem(
                        text = { Text("Compress (ZIP)") },
                        leadingIcon = { Icon(Icons.Filled.FolderZip, null) },
                        onClick = { moreMenu = false; onCompress() }
                    )
                    if (selectedItems.size == 1) {
                        DropdownMenuItem(
                            text = { Text("Change Icon") },
                            leadingIcon = { Icon(Icons.Filled.Palette, null) },
                            onClick = { moreMenu = false; onChangeIcon() }
                        )
                        DropdownMenuItem(
                            text = { Text("Properties") },
                            leadingIcon = { Icon(Icons.Filled.Info, null) },
                            onClick = { moreMenu = false; onProperties() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionBarBtn(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(21.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, color = Color.White, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun EmptyPlaceholder(msg: String) {
    val vx = LocalVxColors.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.FolderOpen, null, tint = vx.subtitleText, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(8.dp))
            Text(msg, color = vx.subtitleText, fontSize = 14.sp)
        }
    }
}

private fun shareFiles(context: android.content.Context, items: List<FileItem>) {
    val files = items.filter { !it.isDirectory && it.vaultId == null }.map { File(it.path) }
    if (files.isEmpty()) {
        Toast.makeText(context, "Select non-folder public files to share", Toast.LENGTH_SHORT).show()
        return
    }
    runCatching {
        val uris = ArrayList(files.map { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) })
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = items.first().mimeType
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        context.startActivity(Intent.createChooser(intent, "Share files"))
    }
}
