package com.raju.vaultx.ui.browser

import android.app.Application
import android.os.Environment
import android.os.StatFs
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.raju.vaultx.VaultXApp
import com.raju.vaultx.data.archive.ZipManager
import com.raju.vaultx.data.db.ArchivedFolderEntity
import com.raju.vaultx.data.db.CustomIconEntity
import com.raju.vaultx.data.db.FolderSortEntity
import com.raju.vaultx.data.db.PinnedItemEntity
import com.raju.vaultx.data.fs.AnalyzerEntry
import com.raju.vaultx.data.fs.BatchRenameSpec
import com.raju.vaultx.data.fs.BatchRenameUndoRecord
import com.raju.vaultx.data.fs.CategoryFolderGroup
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.data.fs.RenamePreviewItem
import com.raju.vaultx.data.fs.SearchFilter
import com.raju.vaultx.data.fs.SortConfig
import com.raju.vaultx.data.fs.StorageRefreshBus
import com.raju.vaultx.data.media.AudioToolsEngine
import com.raju.vaultx.data.media.ImageToPdfConverter
import com.raju.vaultx.data.media.PdfPageMode
import com.raju.vaultx.data.prefs.SortField
import com.raju.vaultx.data.prefs.ViewLayoutMode
import com.raju.vaultx.data.security.ApkForensicScanner
import com.raju.vaultx.data.security.SecurityScanResult
import com.raju.vaultx.service.transfer.TransferForegroundService
import com.raju.vaultx.service.transfer.TransferOpType
import com.raju.vaultx.service.transfer.TransferRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.lingala.zip4j.exception.ZipException
import java.io.File
import java.util.UUID

data class ClipboardTransfer(
    val paths: List<String>,
    val isCut: Boolean
)

@Immutable
data class BrowserTabInfo(
    val id: String,
    val title: String,
    val path: String,
    val categoryKey: String? = null,
    val categoryTitle: String? = null,
    val categorySelectedFolder: String? = null
)

data class ZipPasswordRequest(
    val zipPath: String,
    val destDirPath: String,
    val scanFirst: Boolean,
    val errorText: String? = null
)

data class BrowserUiState(
    val currentPath: String = "",
    val categoryKey: String? = null,
    val categoryTitle: String? = null,
    val categoryFolders: List<CategoryFolderGroup> = emptyList(),
    val categoryFolderFilesMap: Map<String, List<FileItem>> = emptyMap(),
    val categorySelectedFolder: String? = null,
    val volumeUsedPercent: Int = 0,
    val items: List<FileItem> = emptyList(),
    val analyzerMode: Boolean = false,
    val analyzerCalculating: Boolean = false,
    val analyzerEntries: List<AnalyzerEntry> = emptyList(),
    val analyzerSessionId: Long = 0L,
    val loading: Boolean = false,
    val sortConfig: SortConfig = SortConfig(),
    val searchActive: Boolean = false,
    val searchFilter: SearchFilter = SearchFilter(),
    val selectedPaths: Set<String> = emptySet(),
    val clipboard: ClipboardTransfer? = null,
    val lastRenameUndo: BatchRenameUndoRecord? = null,
    val archiveGuideMessage: String? = null,
    val message: String? = null,
    val tabs: List<BrowserTabInfo> = emptyList(),
    val activeTabIndex: Int = 0,
    val splitEnabled: Boolean = false,
    val secondaryPath: String = "",
    val secondaryItems: List<FileItem> = emptyList(),
    val secondarySelectedPaths: Set<String> = emptySet(),
    val pendingZipScanPrompt: FileItem? = null,
    val pendingZipPassword: ZipPasswordRequest? = null,
    val scanningMessage: String? = null,
    val securityScanResult: SecurityScanResult? = null,
    val showExtractAfterScanForZip: String? = null
) {
    val isShowingCategoryFolders: Boolean
        get() = categoryKey in setOf("images", "videos", "audio", "documents") && categorySelectedFolder == null && !searchActive

    val activePinCandidatePath: String
        get() = categorySelectedFolder ?: currentPath
}

class BrowserViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as VaultXApp
    private val fsRepo = app.fsRepo
    private val db = app.db
    private val prefs = app.prefs
    private val analyzerUseCase = app.analyzerUseCase

    private val _state = MutableStateFlow(BrowserUiState())
    val state: StateFlow<BrowserUiState> = _state

    private var analyzerJob: Job? = null
    private var loadJob: Job? = null

    private fun syncActiveTab(title: String, path: String, catKey: String?, catTitle: String?, catFolder: String?) {
        _state.update { s ->
            if (s.tabs.isEmpty()) {
                val tab = BrowserTabInfo(UUID.randomUUID().toString(), title, path, catKey, catTitle, catFolder)
                s.copy(tabs = listOf(tab), activeTabIndex = 0)
            } else {
                val idx = s.activeTabIndex.coerceIn(0, s.tabs.lastIndex)
                val updated = s.tabs.toMutableList()
                updated[idx] = updated[idx].copy(title = title, path = path, categoryKey = catKey, categoryTitle = catTitle, categorySelectedFolder = catFolder)
                s.copy(tabs = updated, activeTabIndex = idx)
            }
        }
    }

    fun addNewTab(defaultPath: String? = null) {
        val targetPath = defaultPath ?: _state.value.currentPath.ifBlank { Environment.getExternalStorageDirectory().absolutePath }
        val name = File(targetPath).name.ifBlank { "Storage" }
        val newTab = BrowserTabInfo(UUID.randomUUID().toString(), name, targetPath)
        _state.update { s ->
            val nextTabs = s.tabs + newTab
            s.copy(tabs = nextTabs, activeTabIndex = nextTabs.lastIndex)
        }
        openDirectory(targetPath, keepAnalyzerMode = false)
    }

    fun switchTab(index: Int) {
        val s = _state.value
        val tab = s.tabs.getOrNull(index) ?: return
        _state.update { it.copy(activeTabIndex = index) }
        if (tab.categoryKey != null) {
            openCategory(tab.categoryKey, tab.categoryTitle ?: tab.title)
            if (tab.categorySelectedFolder != null) {
                viewModelScope.launch {
                    val (groups, byFolder) = fsRepo.loadCategoryFolderGroups(tab.categoryKey)
                    val sorted = fsRepo.sortItems(byFolder[tab.categorySelectedFolder].orEmpty(), _state.value.sortConfig)
                    _state.update { it.copy(categoryFolders = groups, categoryFolderFilesMap = byFolder, categorySelectedFolder = tab.categorySelectedFolder, items = sorted) }
                }
            }
        } else {
            openDirectory(tab.path.ifBlank { Environment.getExternalStorageDirectory().absolutePath }, keepAnalyzerMode = false)
        }
    }

    fun closeTab(index: Int) {
        val s = _state.value
        if (s.tabs.size <= 1 || index !in s.tabs.indices) return
        val nextTabs = s.tabs.toMutableList().apply { removeAt(index) }
        val nextActive = index.coerceAtMost(nextTabs.lastIndex)
        _state.update { it.copy(tabs = nextTabs, activeTabIndex = nextActive) }
        switchTab(nextActive)
    }

    fun toggleSplitScreen() {
        val s = _state.value
        val next = !s.splitEnabled
        if (next) {
            val vols = fsRepo.getStorageVolumes()
            val secPath = vols.firstOrNull { it.isRemovable }?.rootPath
                ?: s.secondaryPath.ifBlank { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath }
            _state.update { it.copy(splitEnabled = true, secondaryPath = secPath, secondarySelectedPaths = emptySet()) }
            openSecondaryDirectory(secPath)
        } else {
            _state.update { it.copy(splitEnabled = false, secondarySelectedPaths = emptySet()) }
        }
    }

    fun openSecondaryDirectory(path: String) {
        val dir = File(path)
        if (!dir.isDirectory) return
        viewModelScope.launch {
            val userPrefs = prefs.prefsFlow.first()
            val archived = db.archivedFolderDao().getAllPaths().toSet()
            val cfg = SortConfig(userPrefs.sortField, userPrefs.sortAscending, userPrefs.foldersFirst, userPrefs.viewMode)
            val list = fsRepo.listDirectory(path, userPrefs.showHiddenFiles, cfg, archived)
            _state.update { it.copy(secondaryPath = path, secondaryItems = list, secondarySelectedPaths = emptySet()) }
        }
    }

    fun navigateSecondaryUp() {
        val cur = _state.value.secondaryPath
        val roots = fsRepo.getStorageVolumes().map { it.rootPath }.toSet()
        if (cur in roots) return
        File(cur).parentFile?.absolutePath?.let { openSecondaryDirectory(it) }
    }

    fun toggleSecondarySelection(path: String) {
        _state.update { s ->
            val next = if (path in s.secondarySelectedPaths) s.secondarySelectedPaths - path else s.secondarySelectedPaths + path
            s.copy(secondarySelectedPaths = next)
        }
    }

    fun sendBetweenPanes(fromPrimaryToSecondary: Boolean, isCut: Boolean) {
        val s = _state.value
        val sources = if (fromPrimaryToSecondary) s.selectedPaths.toList() else s.secondarySelectedPaths.toList()
        val dest = if (fromPrimaryToSecondary) s.secondaryPath else s.currentPath
        if (sources.isEmpty() || dest.isBlank()) {
            _state.update { it.copy(message = "Select files and open a valid destination folder") }
            return
        }
        viewModelScope.launch {
            val sdUri = prefs.prefsFlow.first().sdCardTreeUri
            TransferForegroundService.enqueue(app, TransferRequest(if (isCut) TransferOpType.MOVE else TransferOpType.COPY, sources, dest, sdUri))
            _state.update {
                if (fromPrimaryToSecondary) it.copy(selectedPaths = emptySet())
                else it.copy(secondarySelectedPaths = emptySet())
            }
        }
    }

    fun openDirectory(path: String, keepAnalyzerMode: Boolean = _state.value.analyzerMode) {
        val dir = File(path)
        if (!dir.exists()) return
        analyzerJob?.cancel()
        loadJob?.cancel()

        loadJob = viewModelScope.launch {
            val userPrefs = prefs.prefsFlow.first()
            val folderOverride = db.folderSortDao().getForFolder(path)
            val archivedSet = db.archivedFolderDao().getAllPaths().toSet()
            val sortCfg = if (folderOverride != null) {
                SortConfig(
                    field = runCatching { SortField.valueOf(folderOverride.sortBy) }.getOrDefault(userPrefs.sortField),
                    ascending = folderOverride.ascending,
                    foldersFirst = folderOverride.foldersFirst,
                    viewMode = runCatching { ViewLayoutMode.valueOf(folderOverride.viewMode) }.getOrDefault(userPrefs.viewMode)
                )
            } else {
                SortConfig(userPrefs.sortField, userPrefs.sortAscending, userPrefs.foldersFirst, userPrefs.viewMode)
            }

            val pct = computeVolumePercent(path)
            val tabTitle = fsRepo.getStorageVolumes().firstOrNull { it.rootPath == path }?.label ?: dir.name.ifBlank { "Storage" }
            _state.update {
                it.copy(
                    currentPath = path, categoryKey = null, categoryTitle = null,
                    categoryFolders = emptyList(), categoryFolderFilesMap = emptyMap(), categorySelectedFolder = null,
                    volumeUsedPercent = pct, sortConfig = sortCfg, selectedPaths = emptySet(),
                    searchActive = false, searchFilter = SearchFilter(), analyzerMode = keepAnalyzerMode, loading = !keepAnalyzerMode
                )
            }
            syncActiveTab(tabTitle, path, null, null, null)

            if (keepAnalyzerMode) startAnalyzer(path, userPrefs.showHiddenFiles, archivedSet)
            else {
                val list = fsRepo.listDirectory(path, userPrefs.showHiddenFiles, sortCfg, archivedSet)
                _state.update { it.copy(items = list, loading = false) }
            }
        }
    }

    fun openCategory(categoryKey: String, title: String) {
        analyzerJob?.cancel()
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val userPrefs = prefs.prefsFlow.first()
            val sortCfg = SortConfig(userPrefs.sortField, userPrefs.sortAscending, userPrefs.foldersFirst, userPrefs.viewMode)
            _state.update {
                it.copy(
                    currentPath = "", categoryKey = categoryKey, categoryTitle = title,
                    categoryFolders = emptyList(), categoryFolderFilesMap = emptyMap(), categorySelectedFolder = null,
                    analyzerMode = false, selectedPaths = emptySet(), searchActive = false, searchFilter = SearchFilter(),
                    sortConfig = sortCfg, loading = true
                )
            }
            syncActiveTab(title, "", categoryKey, title, null)

            if (categoryKey in setOf("images", "videos", "audio", "documents")) {
                val (groups, byFolder) = fsRepo.loadCategoryFolderGroups(categoryKey)
                _state.update { it.copy(categoryFolders = groups, categoryFolderFilesMap = byFolder, items = emptyList(), loading = false) }
            } else {
                val list = fsRepo.sortItems(fsRepo.loadCategoryFiles(categoryKey), sortCfg)
                _state.update { it.copy(items = list, loading = false) }
            }
        }
    }

    fun openCategoryFolder(folderPath: String) {
        val st = _state.value
        val files = st.categoryFolderFilesMap[folderPath].orEmpty()
        val sorted = fsRepo.sortItems(files, st.sortConfig)
        _state.update { it.copy(categorySelectedFolder = folderPath, items = sorted, selectedPaths = emptySet()) }
        syncActiveTab(File(folderPath).name.ifBlank { st.categoryTitle ?: "Media" }, "", st.categoryKey, st.categoryTitle, folderPath)
    }

    fun refresh() {
        val st = _state.value
        if (st.splitEnabled && st.secondaryPath.isNotBlank()) openSecondaryDirectory(st.secondaryPath)
        if (st.categoryKey != null) {
            val chosenFolder = st.categorySelectedFolder
            if (chosenFolder != null && st.categoryKey in setOf("images", "videos", "audio", "documents")) {
                loadJob?.cancel()
                loadJob = viewModelScope.launch {
                    val (groups, byFolder) = fsRepo.loadCategoryFolderGroups(st.categoryKey)
                    val sorted = fsRepo.sortItems(byFolder[chosenFolder].orEmpty(), _state.value.sortConfig)
                    _state.update { it.copy(categoryFolders = groups, categoryFolderFilesMap = byFolder, items = sorted) }
                }
            } else openCategory(st.categoryKey, st.categoryTitle ?: "")
        } else if (st.currentPath.isNotBlank()) {
            if (st.searchActive) runSearch(st.searchFilter)
            else openDirectory(st.currentPath, st.analyzerMode)
        }
    }

    fun toggleAnalyzerMode() {
        val st = _state.value
        if (st.currentPath.isBlank()) return
        val next = !st.analyzerMode
        _state.update { it.copy(analyzerMode = next, selectedPaths = emptySet(), analyzerSessionId = if (next) System.currentTimeMillis() else it.analyzerSessionId) }
        if (next) {
            viewModelScope.launch {
                val showHidden = prefs.prefsFlow.first().showHiddenFiles
                val archived = db.archivedFolderDao().getAllPaths().toSet()
                startAnalyzer(st.currentPath, showHidden, archived)
            }
        } else {
            analyzerJob?.cancel()
            openDirectory(st.currentPath, keepAnalyzerMode = false)
        }
    }

    private fun startAnalyzer(dirPath: String, showHidden: Boolean, archived: Set<String>) {
        analyzerJob?.cancel()
        _state.update { it.copy(analyzerCalculating = true, analyzerEntries = emptyList(), analyzerSessionId = System.currentTimeMillis()) }
        analyzerJob = viewModelScope.launch {
            analyzerUseCase.analyzeDirectory(dirPath, showHidden, archived).collect { snapshot ->
                _state.update { it.copy(analyzerEntries = snapshot) }
            }
            _state.update { it.copy(analyzerCalculating = false) }
        }
    }

    fun navigateUp(): Boolean {
        val st = _state.value
        if (st.categoryKey != null) {
            if (st.categorySelectedFolder != null) {
                _state.update { it.copy(categorySelectedFolder = null, items = emptyList(), selectedPaths = emptySet()) }
                return true
            }
            return false
        }
        val volumes = fsRepo.getStorageVolumes().map { it.rootPath }.toSet()
        if (st.currentPath in volumes) return false
        val parent = File(st.currentPath).parentFile?.absolutePath ?: return false
        openDirectory(parent, keepAnalyzerMode = st.analyzerMode)
        return true
    }

    fun toggleSearchBar(active: Boolean) {
        _state.update { it.copy(searchActive = active, searchFilter = if (active) it.searchFilter else SearchFilter()) }
        if (!active) refresh()
    }

    fun runSearch(filter: SearchFilter) {
        val st = _state.value
        _state.update { it.copy(searchFilter = filter, loading = true) }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val showHidden = prefs.prefsFlow.first().showHiddenFiles
            val results = if (st.categoryKey != null) {
                val baseList = if (st.categorySelectedFolder != null) st.categoryFolderFilesMap[st.categorySelectedFolder].orEmpty()
                else fsRepo.loadCategoryFiles(st.categoryKey)
                val q = filter.query.trim().lowercase()
                fsRepo.sortItems(baseList.filter { q.isEmpty() || it.name.lowercase().contains(q) }, st.sortConfig)
            } else fsRepo.searchFiles(st.currentPath, filter, showHidden, st.sortConfig)
            _state.update { it.copy(items = results, loading = false) }
        }
    }

    fun applySortAndView(config: SortConfig, thisFolderOnly: Boolean, showHidden: Boolean) {
        viewModelScope.launch {
            prefs.setShowHiddenFiles(showHidden)
            if (thisFolderOnly && _state.value.currentPath.isNotBlank()) {
                db.folderSortDao().upsert(FolderSortEntity(_state.value.currentPath, config.field.name, config.ascending, config.foldersFirst, config.viewMode.name))
            } else {
                prefs.setGlobalSort(config.field, config.ascending, config.foldersFirst, config.viewMode)
                if (_state.value.currentPath.isNotBlank()) db.folderSortDao().deleteForFolder(_state.value.currentPath)
            }
            _state.update { it.copy(sortConfig = config) }
            refresh()
        }
    }

    fun toggleSelection(path: String) {
        _state.update { s ->
            val next = if (path in s.selectedPaths) s.selectedPaths - path else s.selectedPaths + path
            s.copy(selectedPaths = next)
        }
    }
    fun setSelection(paths: Set<String>) { _state.update { it.copy(selectedPaths = paths) } }
    fun selectAll() {
        val all = if (_state.value.analyzerMode) _state.value.analyzerEntries.map { it.item.path } else _state.value.items.map { it.path }
        _state.update { it.copy(selectedPaths = all.toSet()) }
    }
    fun invertSelection() {
        val all = (if (_state.value.analyzerMode) _state.value.analyzerEntries.map { it.item.path } else _state.value.items.map { it.path }).toSet()
        _state.update { it.copy(selectedPaths = all - it.selectedPaths) }
    }
    fun clearSelection() { _state.update { it.copy(selectedPaths = emptySet()) } }

    fun archiveSelectedFolders() {
        val st = _state.value
        val allDisplayed = if (st.analyzerMode) st.analyzerEntries.map { it.item } else st.items
        val folders = allDisplayed.filter { it.isDirectory && it.path in st.selectedPaths }
        if (folders.isEmpty()) { _state.update { it.copy(message = "Select folder(s) to archive") }; return }
        viewModelScope.launch {
            for (f in folders) db.archivedFolderDao().upsert(ArchivedFolderEntity(f.path, f.name, File(f.path).parentFile?.absolutePath ?: ""))
            _state.update {
                it.copy(
                    selectedPaths = emptySet(),
                    archiveGuideMessage = "Archived ${folders.size} folder(s)!\n\nHow to open Archived Folders:\nScroll to the top of your folder list, drag DOWN, and HOLD for 2 seconds. You can open or unarchive folders anytime from the Archived Drawer."
                )
            }
            refresh()
        }
    }
    fun unarchiveFolder(path: String) {
        viewModelScope.launch { db.archivedFolderDao().deleteByPath(path); _state.update { it.copy(message = "Folder unarchived") }; refresh() }
    }
    fun dismissArchiveGuide() { _state.update { it.copy(archiveGuideMessage = null) } }

    fun copySelectedToClipboard(isCut: Boolean) {
        val paths = _state.value.selectedPaths.toList()
        if (paths.isEmpty()) return
        _state.update {
            it.copy(clipboard = ClipboardTransfer(paths, isCut), selectedPaths = emptySet(), message = "${paths.size} item(s) ready to ${if (isCut) "Move" else "Copy"}. Open folder & tap Paste.")
        }
    }
    fun pasteIntoCurrentDir() {
        val clip = _state.value.clipboard ?: return
        val dest = _state.value.currentPath
        if (dest.isBlank()) return
        viewModelScope.launch {
            val sdUri = prefs.prefsFlow.first().sdCardTreeUri
            TransferForegroundService.enqueue(app, TransferRequest(if (clip.isCut) TransferOpType.MOVE else TransferOpType.COPY, clip.paths, dest, sdUri))
            _state.update { it.copy(clipboard = null) }
        }
    }
    fun deleteSelected() {
        val paths = _state.value.selectedPaths.toList()
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val sdUri = prefs.prefsFlow.first().sdCardTreeUri
            TransferForegroundService.enqueue(app, TransferRequest(TransferOpType.DELETE, paths, "", sdUri))
            _state.update { it.copy(selectedPaths = emptySet()) }
        }
    }

    fun compressSelectedWithPassword(zipName: String, password: String?) {
        val paths = _state.value.selectedPaths.toList()
        val destDir = _state.value.currentPath.ifBlank { _state.value.categorySelectedFolder.orEmpty() }
        if (paths.isEmpty() || destDir.isBlank()) return
        val finalName = if (zipName.endsWith(".zip", true)) zipName else "$zipName.zip"
        val outZip = File(destDir, finalName).absolutePath
        viewModelScope.launch {
            _state.update { it.copy(selectedPaths = emptySet(), message = "Creating $finalName...") }
            val res = ZipManager.createZip(paths, outZip, password)
            if (res.isSuccess) { fsRepo.scanPublicFiles(listOf(outZip)); StorageRefreshBus.notifyChanged() }
            _state.update {
                it.copy(message = res.fold(
                    onSuccess = { f -> if (!password.isNullOrEmpty()) "Created encrypted AES-256 ZIP: ${f.name}" else "Created ${f.name}" },
                    onFailure = { e -> "ZIP failed: ${e.message}" }
                ))
            }
            refresh()
        }
    }

    fun requestUnzipPrompt(zipItem: FileItem) { _state.update { it.copy(pendingZipScanPrompt = zipItem) } }
    fun dismissZipScanPrompt() { _state.update { it.copy(pendingZipScanPrompt = null) } }

    fun proceedExtractZip(zipPath: String, password: String? = null) {
        val dest = File(File(zipPath).parentFile, File(zipPath).nameWithoutExtension).absolutePath
        viewModelScope.launch {
            val encrypted = ZipManager.isEncryptedZip(zipPath)
            if (encrypted && password.isNullOrEmpty()) {
                _state.update { it.copy(pendingZipPassword = ZipPasswordRequest(zipPath, dest, scanFirst = false)) }
                return@launch
            }
            val res = ZipManager.extractZipSafely(zipPath, dest, password)
            res.onSuccess {
                fsRepo.scanPublicFiles(listOf(it.absolutePath))
                StorageRefreshBus.notifyChanged()
                _state.update { s -> s.copy(message = "Extracted to ${it.name}") }
                refresh()
            }.onFailure { err ->
                if (err is ZipException && err.type == ZipException.Type.WRONG_PASSWORD) {
                    _state.update { s -> s.copy(pendingZipPassword = ZipPasswordRequest(zipPath, dest, scanFirst = false, errorText = "Wrong password. Try again.")) }
                } else {
                    _state.update { s -> s.copy(message = "Extract blocked/failed: ${err.message}") }
                }
            }
        }
    }

    fun dismissZipPasswordDialog() { _state.update { it.copy(pendingZipPassword = null) } }

    fun runSecurityScan(item: FileItem, showExtractAfter: Boolean = false, password: String? = null) {
        val file = File(item.path)
        if (!file.isFile) return
        val lowerExt = item.extension.lowercase()
        viewModelScope.launch {
            if (lowerExt == "apk") {
                _state.update { it.copy(scanningMessage = "Deep-scanning APK manifest, certs & DEX bytecode...", securityScanResult = null, showExtractAfterScanForZip = null, selectedPaths = emptySet()) }
                val report = ApkForensicScanner.inspectApk(app, file)
                _state.update { it.copy(scanningMessage = null, securityScanResult = SecurityScanResult.Apk(report), showExtractAfterScanForZip = null) }
            } else {
                _state.update { it.copy(scanningMessage = "Scanning archive entries, headers & nested APKs...", securityScanResult = null, showExtractAfterScanForZip = null, selectedPaths = emptySet()) }
                val report = ApkForensicScanner.inspectArchive(app, file, password)
                _state.update {
                    it.copy(
                        scanningMessage = null,
                        securityScanResult = SecurityScanResult.Archive(report),
                        showExtractAfterScanForZip = if (showExtractAfter) item.path else null
                    )
                }
                if (report.isEncrypted && password.isNullOrEmpty()) {
                    _state.update { it.copy(message = "Note: archive is encrypted — unlock to inspect contents") }
                }
            }
        }
    }

    fun dismissSecurityReport() {
        _state.update { it.copy(scanningMessage = null, securityScanResult = null, showExtractAfterScanForZip = null) }
    }

    fun extractAudioFromVideo(videoItem: FileItem) {
        val src = File(videoItem.path)
        val out = File(src.parentFile, "${src.nameWithoutExtension}_audio.m4a")
        viewModelScope.launch {
            _state.update { it.copy(selectedPaths = emptySet(), message = "Extracting audio from ${src.name}...") }
            val res = AudioToolsEngine.extractAudioFromVideo(src, out)
            res.onSuccess { f ->
                fsRepo.scanPublicFiles(listOf(f.absolutePath))
                StorageRefreshBus.notifyChanged()
                _state.update { it.copy(message = "Saved audio: ${f.name}") }
                refresh()
            }.onFailure { e -> _state.update { it.copy(message = "Extract failed: ${e.message}") } }
        }
    }

    fun cutAudioFile(audioItem: FileItem, startMs: Long, endMs: Long, outName: String) {
        val src = File(audioItem.path)
        val out = File(src.parentFile, outName)
        viewModelScope.launch {
            _state.update { it.copy(selectedPaths = emptySet(), message = "Cutting audio clip...") }
            val res = AudioToolsEngine.cutAudio(src, out, startMs, endMs)
            res.onSuccess { f ->
                fsRepo.scanPublicFiles(listOf(f.absolutePath))
                StorageRefreshBus.notifyChanged()
                _state.update { it.copy(message = "Saved clip: ${f.name}") }
                refresh()
            }.onFailure { e -> _state.update { it.copy(message = "Cut failed: ${e.message}") } }
        }
    }

    fun convertImagesToPdf(orderedImages: List<FileItem>, pdfFileName: String, pageMode: PdfPageMode) {
        val destDir = _state.value.currentPath
            .ifBlank { _state.value.categorySelectedFolder.orEmpty() }
            .ifBlank { orderedImages.firstOrNull()?.let { File(it.path).parent }.orEmpty() }
        val outPdf = File(destDir, pdfFileName)
        viewModelScope.launch {
            _state.update { it.copy(selectedPaths = emptySet(), message = "Generating PDF (${orderedImages.size} pages)...") }
            val res = ImageToPdfConverter.convert(orderedImages.map { File(it.path) }, outPdf, pageMode)
            res.onSuccess { f ->
                fsRepo.scanPublicFiles(listOf(f.absolutePath))
                StorageRefreshBus.notifyChanged()
                _state.update { it.copy(message = "Created PDF: ${f.name}") }
                refresh()
            }.onFailure { e -> _state.update { it.copy(message = "PDF error: ${e.message}") } }
        }
    }

    fun createNewFolder(name: String) {
        val parent = _state.value.currentPath
        if (parent.isBlank()) return
        viewModelScope.launch {
            val sdUri = prefs.prefsFlow.first().sdCardTreeUri
            val res = fsRepo.createFolder(parent, name, sdUri)
            _state.update { s -> s.copy(message = res.exceptionOrNull()?.message ?: "Folder created") }
            refresh()
        }
    }
    fun createNewFile(name: String) {
        val parent = _state.value.currentPath
        if (parent.isBlank()) return
        viewModelScope.launch {
            val sdUri = prefs.prefsFlow.first().sdCardTreeUri
            val res = fsRepo.createEmptyFile(parent, name, "", sdUri)
            _state.update { s -> s.copy(message = res.exceptionOrNull()?.message ?: "File created") }
            refresh()
        }
    }
    fun renameSingle(oldPath: String, newName: String) {
        viewModelScope.launch {
            val sdUri = prefs.prefsFlow.first().sdCardTreeUri
            val res = fsRepo.renameSingle(oldPath, newName, sdUri)
            _state.update { it.copy(selectedPaths = emptySet(), message = res.exceptionOrNull()?.message ?: "Renamed to $newName") }
            refresh()
        }
    }
    fun previewBatchRename(items: List<FileItem>, spec: BatchRenameSpec): List<RenamePreviewItem> = fsRepo.previewBatchRename(items, spec)
    fun applyBatchRename(previews: List<RenamePreviewItem>) {
        viewModelScope.launch {
            val sdUri = prefs.prefsFlow.first().sdCardTreeUri
            val res = fsRepo.applyBatchRename(previews, sdUri)
            res.onSuccess { undo ->
                _state.update { it.copy(selectedPaths = emptySet(), lastRenameUndo = undo, message = "Renamed ${undo.pairs.size} item(s). Tap Undo to revert.") }
                refresh()
            }.onFailure { err -> _state.update { it.copy(message = "Batch rename failed: ${err.message}") } }
        }
    }
    fun undoLastBatchRename() {
        val undo = _state.value.lastRenameUndo ?: return
        viewModelScope.launch {
            val res = fsRepo.undoBatchRename(undo)
            _state.update { it.copy(lastRenameUndo = null, message = "Reverted ${res.getOrDefault(0)} item(s)") }
            refresh()
        }
    }
    fun togglePinPath(path: String, displayName: String, isDir: Boolean, onFeedback: (String) -> Unit = {}) {
        viewModelScope.launch {
            val existing = db.pinnedDao().getByPath(path)
            if (existing != null) { db.pinnedDao().deleteByPath(path); onFeedback("Unpinned $displayName") }
            else {
                val order = db.pinnedDao().nextSortOrder()
                db.pinnedDao().upsert(PinnedItemEntity(path, displayName, isDir, order))
                onFeedback("Pinned $displayName")
            }
        }
    }
    fun moveSelectedToVault(onDone: (Int) -> Unit) {
        val paths = _state.value.selectedPaths.toList()
        if (paths.isEmpty()) return
        val pathSet = paths.toSet()
        _state.update { s ->
            s.copy(selectedPaths = emptySet(), items = s.items.filterNot { it.path in pathSet }, analyzerEntries = s.analyzerEntries.filterNot { it.item.path in pathSet })
        }
        viewModelScope.launch {
            val encrypt = prefs.prefsFlow.first().vaultEncryptFiles
            val res = app.vaultRepo.movePublicItemsToVault(paths, "/", encrypt)
            _state.update { it.copy(message = "Moved ${res.getOrDefault(0)} file(s) to VaultX Private Vault") }
            refresh()
            onDone(res.getOrDefault(0))
        }
    }
    fun saveCustomIcon(path: String, glyphKey: String, tintArgb: Long) {
        viewModelScope.launch { db.customIconDao().upsert(CustomIconEntity(path, glyphKey, tintArgb)); _state.update { it.copy(selectedPaths = emptySet(), message = "Custom icon saved") } }
    }
    fun resetCustomIcon(path: String) {
        viewModelScope.launch { db.customIconDao().deleteByPath(path); _state.update { it.copy(selectedPaths = emptySet(), message = "Reset to default icon") } }
    }
    fun clearMessage() { _state.update { it.copy(message = null) } }

    fun refreshVolumePercentOnly() {
        val st = _state.value
        if (st.currentPath.isNotBlank()) {
            val pct = computeVolumePercent(st.currentPath)
            _state.update { it.copy(volumeUsedPercent = pct) }
        }
        if (st.splitEnabled && st.secondaryPath.isNotBlank()) {
            openSecondaryDirectory(st.secondaryPath)
        }
    }

    private fun computeVolumePercent(path: String): Int {
        return runCatching {
            val sf = StatFs(path)
            val total = sf.totalBytes.coerceAtLeast(1L)
            val used = (total - sf.availableBytes).coerceAtLeast(0L)
            ((used.toDouble() / total.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        }.getOrDefault(0)
    }
}
