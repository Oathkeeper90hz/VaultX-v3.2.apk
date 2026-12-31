package com.raju.vaultx

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.raju.vaultx.data.db.AppDatabase
import com.raju.vaultx.data.fs.FileSystemRepository
import com.raju.vaultx.data.fs.StorageAnalyzerUseCase
import com.raju.vaultx.data.prefs.PreferencesManager
import com.raju.vaultx.data.vault.VaultAuthManager
import com.raju.vaultx.data.vault.VaultCryptoEngine
import com.raju.vaultx.data.vault.VaultRepository
import com.raju.vaultx.service.media.AudioArtFetcher
import com.raju.vaultx.service.media.VaultThumbFetcher
import com.raju.vaultx.service.transfer.HighSpeedTransferEngine
import java.io.File

class VaultXApp : Application(), ImageLoaderFactory {

    val db: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val prefs: PreferencesManager by lazy { PreferencesManager(this) }
    val fsRepo: FileSystemRepository by lazy { FileSystemRepository(this, db) }
    val analyzerUseCase: StorageAnalyzerUseCase by lazy { StorageAnalyzerUseCase() }
    val vaultCrypto: VaultCryptoEngine by lazy { VaultCryptoEngine() }
    val vaultAuth: VaultAuthManager by lazy { VaultAuthManager(this) }
    val vaultRepo: VaultRepository by lazy { VaultRepository(this, db, vaultCrypto) }
    val transferEngine: HighSpeedTransferEngine by lazy { HighSpeedTransferEngine(this, fsRepo) }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.18)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(cacheDir, "coil_thumb_cache"))
                    .maxSizeBytes(80L * 1024L * 1024L)
                    .build()
            }
            .components {
                add(VideoFrameDecoder.Factory())
                add(VaultThumbFetcher.Factory(this@VaultXApp, vaultCrypto))
                add(AudioArtFetcher.Factory(this@VaultXApp, vaultCrypto))
            }
            .crossfade(false)
            .build()
    }
}
