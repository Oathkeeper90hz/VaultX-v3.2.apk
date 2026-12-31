package com.raju.vaultx.service.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import coil.ImageLoader
import coil.decode.DataSource as CoilDataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.request.Options
import com.raju.vaultx.data.vault.VaultCryptoEngine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * Shared guard capping concurrent native MediaMetadataRetriever / MediaExtractor binder calls.
 * Prevents starving Android's mediaserver/media.extractor thread pool when scrolling large media folders,
 * which otherwise causes ExoPlayer.prepare() to stall for both audio and video playback.
 */
object MediaCodecGuard {
    val retrieverSemaphore = Semaphore(2)
    private val noArtCache = LruCache<String, Boolean>(1024)

    fun isKnownMissingArt(key: String): Boolean = noArtCache.get(key) == true
    fun markMissingArt(key: String) { noArtCache.put(key, true) }
    fun clearMissingArt(key: String) { noArtCache.remove(key) }
}

@OptIn(UnstableApi::class)
class VaultDataSource(
    private val crypto: VaultCryptoEngine
) : BaseDataSource(false) {

    private var uri: Uri? = null
    private var reader: VaultCryptoEngine.SeekableVaultReader? = null
    private var readPosition: Long = 0L
    private var bytesRemaining: Long = 0L
    private var opened: Boolean = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)

        val blobPath = dataSpec.uri.getQueryParameter("path")
            ?: throw IOException("Missing Vault blob path")
        val encrypted = dataSpec.uri.getQueryParameter("enc")?.toBooleanStrictOrNull() ?: true
        val file = File(blobPath)
        if (!file.isFile) throw IOException("Vault blob missing")

        val r = crypto.openSeekableReader(file, encrypted)
        reader = r
        val totalLen = r.plainLength
        if (dataSpec.position > totalLen) {
            r.close()
            reader = null
            throw IOException("Seek position beyond EOF")
        }

        readPosition = dataSpec.position
        bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            minOf(dataSpec.length, totalLen - readPosition)
        } else {
            totalLen - readPosition
        }
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val r = reader ?: return C.RESULT_END_OF_INPUT
        val toRead = minOf(length.toLong(), bytesRemaining).toInt()
        val read = r.readAt(readPosition, buffer, offset, toRead)
        if (read <= 0) return C.RESULT_END_OF_INPUT
        readPosition += read
        bytesRemaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        runCatching { reader?.close() }
        reader = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class HybridFactory(
        private val context: Context,
        private val crypto: VaultCryptoEngine
    ) : DataSource.Factory {
        private val defaultFactory = DefaultDataSource.Factory(context)

        override fun createDataSource(): DataSource = RoutingDataSource(
            vaultSource = VaultDataSource(crypto),
            fallbackSource = defaultFactory.createDataSource()
        )
    }

    private class RoutingDataSource(
        private val vaultSource: VaultDataSource,
        private val fallbackSource: DataSource
    ) : DataSource {
        private var active: DataSource? = null

        override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
            vaultSource.addTransferListener(transferListener)
            fallbackSource.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val chosen = if (dataSpec.uri.scheme == SCHEME_VAULT_BLOB) vaultSource else fallbackSource
            active = chosen
            return chosen.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            active?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

        override fun getUri(): Uri? = active?.uri

        override fun close() {
            active?.close()
            active = null
        }
    }

    companion object {
        const val SCHEME_VAULT_BLOB = "vaultblob"

        fun buildVaultUri(blobPath: String, encrypted: Boolean): Uri =
            Uri.Builder()
                .scheme(SCHEME_VAULT_BLOB)
                .authority("local")
                .appendQueryParameter("path", blobPath)
                .appendQueryParameter("enc", encrypted.toString())
                .build()
    }
}

data class VaultThumbRequest(
    val blobPath: String,
    val encrypted: Boolean,
    val isVideo: Boolean
)

class VaultThumbFetcher(
    private val context: Context,
    private val crypto: VaultCryptoEngine,
    private val data: VaultThumbRequest
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val blobFile = File(data.blobPath)
        val bmp = if (data.isVideo) {
            MediaCodecGuard.retrieverSemaphore.withPermit {
                val retriever = MediaMetadataRetriever()
                val reader = crypto.openSeekableReader(blobFile, data.encrypted)
                try {
                    retriever.setDataSource(object : MediaDataSource() {
                        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int =
                            reader.readAt(position, buffer, offset, size)
                        override fun getSize(): Long = reader.plainLength
                        override fun close() = reader.close()
                    })
                    retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.frameAtTime
                } finally {
                    runCatching { retriever.release() }
                    runCatching { reader.close() }
                }
            }
        } else {
            val bytes = crypto.decryptAllToMemory(blobFile, data.encrypted, maxBytes = 12 * 1024 * 1024)
            decodeSampledBitmap(bytes, 512)
        } ?: throw IOException("Unable to decode Vault media thumbnail")

        return DrawableResult(
            drawable = BitmapDrawable(context.resources, bmp),
            isSampled = true,
            dataSource = CoilDataSource.DISK
        )
    }

    class Factory(
        private val context: Context,
        private val crypto: VaultCryptoEngine
    ) : Fetcher.Factory<VaultThumbRequest> {
        override fun create(data: VaultThumbRequest, options: Options, imageLoader: ImageLoader): Fetcher =
            VaultThumbFetcher(context, crypto, data)
    }
}

data class AudioArtRequest(
    val filePath: String,
    val vaultBlobPath: String? = null,
    val isVaultEncrypted: Boolean = false
)

suspend fun extractAudioArtBitmap(
    filePath: String,
    vaultBlobPath: String?,
    isVaultEncrypted: Boolean,
    crypto: VaultCryptoEngine,
    maxDim: Int = 512
): Bitmap? {
    val cacheKey = vaultBlobPath ?: filePath
    if (MediaCodecGuard.isKnownMissingArt(cacheKey)) return null

    return MediaCodecGuard.retrieverSemaphore.withPermit {
        if (MediaCodecGuard.isKnownMissingArt(cacheKey)) return@withPermit null
        val retriever = MediaMetadataRetriever()
        var reader: VaultCryptoEngine.SeekableVaultReader? = null
        var fis: FileInputStream? = null
        try {
            if (vaultBlobPath != null) {
                val r = crypto.openSeekableReader(File(vaultBlobPath), isVaultEncrypted)
                reader = r
                retriever.setDataSource(object : MediaDataSource() {
                    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int =
                        r.readAt(position, buffer, offset, size)
                    override fun getSize(): Long = r.plainLength
                    override fun close() = r.close()
                })
            } else {
                val f = File(filePath)
                if (!f.isFile || f.length() == 0L) {
                    MediaCodecGuard.markMissingArt(cacheKey)
                    return@withPermit null
                }
                val input = FileInputStream(f)
                fis = input
                try {
                    retriever.setDataSource(input.fd)
                } catch (_: Exception) {
                    retriever.setDataSource(filePath)
                }
            }
            val pic = retriever.embeddedPicture
            if (pic == null || pic.isEmpty()) {
                MediaCodecGuard.markMissingArt(cacheKey)
                return@withPermit null
            }
            val bmp = decodeSampledBitmap(pic, maxDim)
            if (bmp == null) MediaCodecGuard.markMissingArt(cacheKey)
            bmp
        } catch (_: Throwable) {
            MediaCodecGuard.markMissingArt(cacheKey)
            null
        } finally {
            runCatching { retriever.release() }
            runCatching { reader?.close() }
            runCatching { fis?.close() }
        }
    }
}

private fun decodeSampledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    if (opts.outWidth <= 0 || opts.outHeight <= 0) return null
    var sample = 1
    while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) sample *= 2
    val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
}

class AudioArtFetcher(
    private val context: Context,
    private val crypto: VaultCryptoEngine,
    private val data: AudioArtRequest
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val cacheKey = data.vaultBlobPath ?: data.filePath
        if (MediaCodecGuard.isKnownMissingArt(cacheKey)) {
            throw IOException("No embedded artwork (cached)")
        }
        val bmp = extractAudioArtBitmap(
            filePath = data.filePath,
            vaultBlobPath = data.vaultBlobPath,
            isVaultEncrypted = data.isVaultEncrypted,
            crypto = crypto,
            maxDim = 480
        ) ?: throw IOException("No embedded artwork")
        return DrawableResult(
            drawable = BitmapDrawable(context.resources, bmp),
            isSampled = true,
            dataSource = CoilDataSource.DISK
        )
    }

    class Factory(
        private val context: Context,
        private val crypto: VaultCryptoEngine
    ) : Fetcher.Factory<AudioArtRequest> {
        override fun create(data: AudioArtRequest, options: Options, imageLoader: ImageLoader): Fetcher =
            AudioArtFetcher(context, crypto, data)
    }
}
