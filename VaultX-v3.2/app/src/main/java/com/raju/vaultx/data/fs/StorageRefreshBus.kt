package com.raju.vaultx.data.fs

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * Single lightweight process-wide bus triggered after ANY file/storage mutation:
 * Delete, Cut, Copy, Paste, Zip Create/Extract, Move to Vault, Unhide, Vault Delete,
 * Temp Files Clean, Audio Extract/Cut, Image->PDF, Video/Image Delete.
 *
 * Ensures Main storage, SD card, External USB free/used space, breadcrumb "% USED",
 * category sizes/counts, and open folder panes all update immediately without restarting VaultX.
 */
object StorageRefreshBus {
    private val counter = AtomicLong(0L)
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version

    fun notifyChanged() {
        _version.value = counter.incrementAndGet()
    }
}
