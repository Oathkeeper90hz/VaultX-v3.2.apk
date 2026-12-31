package com.raju.vaultx.data.media

import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import com.raju.vaultx.data.vault.VaultCryptoEngine
import com.raju.vaultx.service.media.MediaCodecGuard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

data class DetailedMediaProps(
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val fps: Int = 0,
    val videoCodec: String = "",
    val videoKbps: Int = 0,
    val audioCodec: String = "",
    val audioKbps: Int = 0,
    val sampleRateHz: Int = 0,
    val channels: Int = 0,
    val overallKbps: Int = 0,
    val isEstimatedVideoBitrate: Boolean = false
)

object MediaMetadataHelper {

    suspend fun inspect(
        filePath: String,
        fileSizeBytes: Long,
        vaultBlobPath: String?,
        isVaultEncrypted: Boolean,
        crypto: VaultCryptoEngine
    ): DetailedMediaProps = withContext(Dispatchers.IO) {
        MediaCodecGuard.retrieverSemaphore.withPermit {
            var durationMs = 0L
            var width = 0
            var height = 0
            var fps = 0
            var videoCodec = ""
            var videoKbps = 0
            var audioCodec = ""
            var audioKbps = 0
            var sampleRate = 0
            var channels = 0
            var overallKbps = 0
            var estVideo = false

            val extractor = MediaExtractor()
            val retriever = MediaMetadataRetriever()
            var readerForExt: VaultCryptoEngine.SeekableVaultReader? = null
            var readerForRet: VaultCryptoEngine.SeekableVaultReader? = null
            var fisExt: FileInputStream? = null
            var fisRet: FileInputStream? = null

            try {
                if (vaultBlobPath != null) {
                    val r1 = crypto.openSeekableReader(File(vaultBlobPath), isVaultEncrypted)
                    readerForExt = r1
                    extractor.setDataSource(object : MediaDataSource() {
                        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int = r1.readAt(position, buffer, offset, size)
                        override fun getSize(): Long = r1.plainLength
                        override fun close() = r1.close()
                    })
                    val r2 = crypto.openSeekableReader(File(vaultBlobPath), isVaultEncrypted)
                    readerForRet = r2
                    retriever.setDataSource(object : MediaDataSource() {
                        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int = r2.readAt(position, buffer, offset, size)
                        override fun getSize(): Long = r2.plainLength
                        override fun close() = r2.close()
                    })
                } else {
                    val f = File(filePath)
                    if (!f.isFile || f.length() == 0L) return@withPermit DetailedMediaProps()
                    fisExt = FileInputStream(f)
                    extractor.setDataSource(fisExt!!.fd)
                    fisRet = FileInputStream(f)
                    retriever.setDataSource(fisRet!!.fd)
                }

                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                overallKbps = ((retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L) / 1000L).toInt()
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0

                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/") && videoCodec.isEmpty()) {
                        videoCodec = mime.substringAfter('/')
                        if (width == 0 && fmt.containsKey(MediaFormat.KEY_WIDTH)) width = fmt.getInteger(MediaFormat.KEY_WIDTH)
                        if (height == 0 && fmt.containsKey(MediaFormat.KEY_HEIGHT)) height = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                        if (fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) fps = fmt.getInteger(MediaFormat.KEY_FRAME_RATE)
                        if (fmt.containsKey(MediaFormat.KEY_BIT_RATE)) videoKbps = fmt.getInteger(MediaFormat.KEY_BIT_RATE) / 1000
                        if (durationMs == 0L && fmt.containsKey(MediaFormat.KEY_DURATION)) durationMs = fmt.getLong(MediaFormat.KEY_DURATION) / 1000L
                    } else if (mime.startsWith("audio/") && audioCodec.isEmpty()) {
                        audioCodec = mime.substringAfter('/')
                        if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        if (fmt.containsKey(MediaFormat.KEY_BIT_RATE)) audioKbps = fmt.getInteger(MediaFormat.KEY_BIT_RATE) / 1000
                        if (durationMs == 0L && fmt.containsKey(MediaFormat.KEY_DURATION)) durationMs = fmt.getLong(MediaFormat.KEY_DURATION) / 1000L
                    }
                }

                if (overallKbps == 0 && durationMs > 0L && fileSizeBytes > 0L) {
                    overallKbps = ((fileSizeBytes * 8.0) / (durationMs / 1000.0) / 1000.0).toInt()
                }
                if (audioCodec.isNotEmpty() && audioKbps == 0 && videoCodec.isEmpty() && overallKbps > 0) {
                    audioKbps = overallKbps
                }
                if (videoCodec.isNotEmpty() && videoKbps == 0 && overallKbps > 0) {
                    videoKbps = (overallKbps - audioKbps).coerceAtLeast(1)
                    estVideo = true
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { extractor.release() }
                runCatching { retriever.release() }
                runCatching { readerForExt?.close() }
                runCatching { readerForRet?.close() }
                runCatching { fisExt?.close() }
                runCatching { fisRet?.close() }
            }

            DetailedMediaProps(
                durationMs = durationMs, width = width, height = height, fps = fps,
                videoCodec = videoCodec, videoKbps = videoKbps,
                audioCodec = audioCodec, audioKbps = audioKbps,
                sampleRateHz = sampleRate, channels = channels,
                overallKbps = overallKbps, isEstimatedVideoBitrate = estVideo
            )
        }
    }
}
