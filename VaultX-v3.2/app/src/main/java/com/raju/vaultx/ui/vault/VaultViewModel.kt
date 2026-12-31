package com.raju.vaultx.ui.vault

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.raju.vaultx.VaultXApp
import com.raju.vaultx.data.fs.BatchRenameSpec
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.data.fs.RenamePreviewItem
import com.raju.vaultx.data.fs.SortConfig
import com.raju.vaultx.data.vault.VaultLockType
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Holds process-scoped Vault unlock state: once unlocked, stays unlocked until the user
 * removes VaultX from background / Recents OR explicitly taps "Lock Vault".
 */
object VaultSessionState {
    @Volatile
    var isUnlockedForProcess: Boolean = false
}

data class VaultClipboard(
    val vaultIds: List<String>,
    val isCut: Boolean
)

data class VaultUiState(
    val unlocked: Boolean = VaultSessionState.isUnlockedForProcess,
    val isConfigured: Boolean = false,
    val lockType: VaultLockType = VaultLockType.PIN,
    val biometricEnabled: Boolean = true,
    val currentVirtualPath: String = "/",
    val items: List<FileItem> = emptyList(),
    val searchActive: Boolean = false,
    val searchQuery: String = "",
    val sortConfig: SortConfig = SortConfig(),
    val selectedIds: Set<String> = emptySet(),
    val clipboard: VaultClipboard? = null,
    val busyMessage: String? = null,
    val statusMessage: String? = null
)

class VaultViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as VaultXApp
    val auth = app.vaultAuth
    val vaultRepo = app.vaultRepo
    private val fsRepo = app.fsRepo
    private val prefs = app.prefs

    private val _state = MutableStateFlow(
        VaultUiState(
            unlocked = VaultSessionState.isUnlockedForProcess,
            isConfigured = auth.isVaultConfigured(),
            lockType = auth.getLockType(),
            biometricEnabled = auth.isBiometricEnabled()
        )
    )
    val state: StateFlow<VaultUiState> = _state

    private var observeJob: Job? = null

    init {
        if (VaultSessionState.isUnlockedForProcess) {
            openVirtualFolder("/")
        }
    }

    fun refreshAuthMeta() {
        val alreadyUnlocked = VaultSessionState.isUnlockedForProcess
        _state.update {
            it.copy(
                unlocked = alreadyUnlocked,
                isConfigured = auth.isVaultConfigured(),
                lockType = auth.getLockType(),
                biometricEnabled = auth.isBiometricEnabled()
            )
        }
        if (alreadyUnlocked) {
            openVirtualFolder(_state.value.currentVirtualPath.ifBlank { "/" })
        }
    }

    fun setupCredential(lockType: VaultLockType, secret: String, enableBiometric: Boolean) {
        auth.saveCredential(lockType, secret, enableBiometric)
        VaultSessionState.isUnlockedForProcess = true
        _state.update {
            it.copy(
                isConfigured = true,
                lockType = lockType,
                biometricEnabled = enableBiometric,
                unlocked = true
            )
        }
        openVirtualFolder("/")
    }

    fun onUnlockSuccess() {
        VaultSessionState.isUnlockedForProcess = true
        _state.update { it.copy(unlocked = true, statusMessage = null) }
        openVirtualFolder(_state.value.currentVirtualPath.ifBlank { "/" })
    }

    fun verifyFallbackSecret(secret: String): Boolean {
        val ok = auth.verifyCredential(secret)
        if (ok) onUnlockSuccess()
        return ok
    }

    fun lockVaultManually() {
        observeJob?.cancel()
        VaultSessionState.isUnlockedForProcess = false
        _state.update {
            it.copy(
                unlocked = false,
                selectedIds = emptySet(),
                items = emptyList(),
                searchActive = false,
                searchQuery = ""
            )
        }
    }

    fun openVirtualFolder(virtualPath: String) {
        val clean = if (virtualPath.isBlank()) "/" else virtualPath
        observeJob?.cancel()
        _state.update {
            it.copy(
                currentVirtualPath = clean,
                selectedIds = emptySet(),
                searchActive = false,
                searchQuery = ""
            )
        }
        observeJob = viewModelScope.launch {
            vaultRepo.observeFolder(clean).collect { list ->
                val sorted = fsRepo.sortItems(list, _state.value.sortConfig)
                _state.update { it.copy(items = sorted) }
            }
        }
    }

    fun navigateUp(): Boolean {
        val cur = _state.value.currentVirtualPath
        if (cur == "/" || cur.isBlank()) return false
        val parent = cur.substringBeforeLast('/').ifBlank { "/" }
        openVirtualFolder(parent)
        return true
    }

    fun searchVault(query: String) {
        _state.update { it.copy(searchActive = true, searchQuery = query) }
        if (query.isBlank()) {
            openVirtualFolder(_state.value.currentVirtualPath)
            return
        }
        observeJob?.cancel()
        viewModelScope.launch {
            val found = vaultRepo.searchVault(query)
            _state.update { it.copy(items = fsRepo.sortItems(found, it.sortConfig)) }
        }
    }

    fun closeSearch() {
        _state.update { it.copy(searchActive = false, searchQuery = "") }
        openVirtualFolder(_state.value.currentVirtualPath)
    }

    fun updateSort(config: SortConfig) {
        _state.update { it.copy(sortConfig = config, items = fsRepo.sortItems(it.items, config)) }
    }

    fun toggleSelect(vaultId: String) {
        _state.update { s ->
            val next = if (vaultId in s.selectedIds) s.selectedIds - vaultId else s.selectedIds + vaultId
            s.copy(selectedIds = next)
        }
    }

    fun selectAll() {
        _state.update { s -> s.copy(selectedIds = s.items.mapNotNull { it.vaultId }.toSet()) }
    }

    fun clearSelection() {
        _state.update { it.copy(selectedIds = emptySet()) }
    }

    fun createFolder(name: String) {
        viewModelScope.launch {
            val res = vaultRepo.createVaultFolder(_state.value.currentVirtualPath, name)
            _state.update { it.copy(statusMessage = res.exceptionOrNull()?.message ?: "Vault folder created") }
        }
    }

    fun createNote(fileName: String, content: String = "") {
        viewModelScope.launch {
            val encrypt = prefs.prefsFlow.first().vaultEncryptFiles
            val finalName = if (fileName.contains('.')) fileName else "$fileName.txt"
            val res = vaultRepo.createVaultTextFile(_state.value.currentVirtualPath, finalName, content, encrypt)
            _state.update { it.copy(statusMessage = res.exceptionOrNull()?.message ?: "Created $finalName in Vault") }
        }
    }

    fun importPublicPaths(paths: List<String>) {
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val encrypt = prefs.prefsFlow.first().vaultEncryptFiles
            _state.update { it.copy(busyMessage = "Moving files into Vault...") }
            val res = vaultRepo.movePublicItemsToVault(paths, _state.value.currentVirtualPath, encrypt) { done, total, name ->
                _state.update { it.copy(busyMessage = "Securing ($done/$total): $name") }
            }
            _state.update {
                it.copy(
                    busyMessage = null,
                    statusMessage = "Moved ${res.getOrDefault(0)} file(s) into Private Vault"
                )
            }
        }
    }

    fun unhideSelected(customDestDir: String? = null) {
        val ids = _state.value.selectedIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            _state.update { it.copy(busyMessage = "Restoring ${ids.size} item(s)...") }
            val res = vaultRepo.unhideItems(ids, customDestDir)
            _state.update {
                it.copy(
                    busyMessage = null,
                    selectedIds = emptySet(),
                    statusMessage = "Restored ${res.getOrDefault(0)} file(s) back to public storage"
                )
            }
        }
    }

    fun deleteSelected() {
        val ids = _state.value.selectedIds.toList()
        if (ids.isEmpty()) return
        viewModelScope.launch {
            vaultRepo.deleteVaultItems(ids)
            _state.update { it.copy(selectedIds = emptySet(), statusMessage = "Permanently deleted ${ids.size} item(s)") }
        }
    }

    fun renameItem(vaultId: String, newName: String) {
        viewModelScope.launch {
            vaultRepo.renameVaultItem(vaultId, newName)
            _state.update { it.copy(selectedIds = emptySet(), statusMessage = "Renamed to $newName") }
        }
    }

    fun previewBatchRename(items: List<FileItem>, spec: BatchRenameSpec): List<RenamePreviewItem> =
        fsRepo.previewBatchRename(items, spec)

    fun applyBatchRename(previews: List<RenamePreviewItem>) {
        viewModelScope.launch {
            var count = 0
            for (p in previews) {
                if (p.hasConflict || p.newName == p.originalName) continue
                val id = p.originalPath.removePrefix("vault://")
                if (id.isNotBlank()) {
                    vaultRepo.renameVaultItem(id, p.newName)
                    count++
                }
            }
            _state.update { it.copy(selectedIds = emptySet(), statusMessage = "Bulk renamed $count Vault item(s)") }
        }
    }

    fun setClipboard(isCut: Boolean) {
        val ids = _state.value.selectedIds.toList()
        if (ids.isEmpty()) return
        _state.update {
            it.copy(
                clipboard = VaultClipboard(ids, isCut),
                selectedIds = emptySet(),
                statusMessage = "${ids.size} Vault item(s) ready to ${if (isCut) "Move" else "Copy"}"
            )
        }
    }

    fun pasteClipboardHere() {
        val clip = _state.value.clipboard ?: return
        val dest = _state.value.currentVirtualPath
        viewModelScope.launch {
            if (clip.isCut) vaultRepo.moveVaultItems(clip.vaultIds, dest)
            else vaultRepo.copyVaultItems(clip.vaultIds, dest)
            _state.update { it.copy(clipboard = null, statusMessage = "Vault paste completed") }
        }
    }

    fun clearStatus() {
        _state.update { it.copy(statusMessage = null) }
    }
}
