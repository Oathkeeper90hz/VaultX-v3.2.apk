package com.raju.vaultx.ui.home

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.raju.vaultx.VaultXApp
import com.raju.vaultx.data.fs.CategoryStats
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.data.fs.StorageRefreshBus
import com.raju.vaultx.data.fs.StorageVolumeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeUiState(
    val volumes: List<StorageVolumeInfo> = emptyList(),
    val stats: Map<String, CategoryStats> = emptyMap(),
    val tempFiles: List<FileItem> = emptyList(),
    val scanningTemp: Boolean = false
) {
    val mainVolume: StorageVolumeInfo? get() = volumes.firstOrNull { !it.isRemovable }
    val sdVolume: StorageVolumeInfo? get() = volumes.firstOrNull { it.isRemovable && !it.isUsbOtg }
    val otgVolume: StorageVolumeInfo? get() = volumes.firstOrNull { it.isUsbOtg }
}

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as VaultXApp

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state

    init {
        refreshVolumesOnly()
        viewModelScope.launch {
            // Defer media stats slightly so first frame paints instantaneously on cold launch!
            delay(180L)
            refreshCategoryStats()
        }
    }

    fun refreshVolumesOnly() {
        viewModelScope.launch {
            val vols = withContext(Dispatchers.IO) { app.fsRepo.getStorageVolumes() }
            _state.update { it.copy(volumes = vols) }
        }
    }

    fun refreshDashboard() {
        refreshVolumesOnly()
        viewModelScope.launch { refreshCategoryStats() }
    }

    private suspend fun refreshCategoryStats() {
        val fastKeys = listOf("images", "audio", "videos", "documents", "temp_files")
        // Refresh media stats in parallel so UI updates instantaneously
        kotlinx.coroutines.coroutineScope {
            for (k in fastKeys) {
                launch {
                    val st = app.fsRepo.computeCategoryStatsFast(k)
                    _state.update { cur -> cur.copy(stats = cur.stats + (k to st)) }
                }
            }
        }
    }

    fun scanTempFiles() {
        viewModelScope.launch {
            _state.update { it.copy(scanningTemp = true) }
            val list = withContext(Dispatchers.IO) { app.fsRepo.scanTempFiles(1500) }
            val total = list.sumOf { it.sizeBytes }
            _state.update {
                it.copy(
                    tempFiles = list,
                    scanningTemp = false,
                    stats = it.stats + ("temp_files" to CategoryStats("temp_files", total, list.size, true))
                )
            }
        }
    }

    fun deleteTempFiles(paths: List<String>, onDone: (Int) -> Unit) {
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val sdUri = app.prefs.prefsFlow.first().sdCardTreeUri
            val deleted = withContext(Dispatchers.IO) {
                var cnt = 0
                for (p in paths) {
                    if (app.fsRepo.deletePathWithSafFallback(p, sdUri)) cnt++
                }
                cnt
            }
            StorageRefreshBus.notifyChanged()
            onDone(deleted)
            scanTempFiles()
            refreshVolumesOnly()
        }
    }
}
