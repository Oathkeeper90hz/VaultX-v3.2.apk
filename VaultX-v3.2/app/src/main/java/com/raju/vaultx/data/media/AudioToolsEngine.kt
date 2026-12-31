package com.raju.vaultx.data.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer

object AudioToolsEngine {

    suspend fun extractAudioFromVideo(videoFile: File, outputFile: File): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val extractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            try {
                extractor.setDataSource(videoFile.absolutePath)
                val audioTrackIdx = findAudioTrack(extractor)
                    ?: throw IllegalStateException("No audio track found inside ${videoFile.name}")
                val fmt = extractor.getTrackFormat(audioTrackIdx)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()

                if (mime == MediaFormat.MIMETYPE_AUDIO_MPEG) {
                    extractor.selectTrack(audioTrackIdx)
                    val targetMp3 = File(outputFile.parentFile, "${outputFile.nameWithoutExtension}.mp3")
                    writeRawSamples(extractor, targetMp3, 0L, Long.MAX_VALUE)
                    return@runCatching targetMp3
                }

                extractor.selectTrack(audioTrackIdx)
                val maxBufSize = if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(256 * 1024)
                } else 512 * 1024

                if (outputFile.exists()) outputFile.delete()
                muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val dstTrack = muxer.addTrack(fmt)
                muxer.start()

                val buf = ByteBuffer.allocateDirect(maxBufSize)
                val info = MediaCodec.BufferInfo()
                while (true) {
                    info.offset = 0
                    val size = extractor.readSampleData(buf, 0)
                    if (size < 0) break
                    info.size = size
                    info.presentationTimeUs = extractor.sampleTime
                    info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    muxer.writeSampleData(dstTrack, buf, info)
                    extractor.advance()
                }
                muxer.stop()
                outputFile
            } finally {
                runCatching { muxer?.release() }
                runCatching { extractor.release() }
            }
        }
    }

    suspend fun cutAudio(sourceFile: File, outputFile: File, startMs: Long, endMs: Long): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(endMs > startMs + 200L) { "End time must be after start time" }
            val startUs = startMs * 1000L
            val endUs = endMs * 1000L

            val extractor = MediaExtractor()
            var muxer: MediaMuxer? = null
            try {
                extractor.setDataSource(sourceFile.absolutePath)
                val audioTrackIdx = findAudioTrack(extractor)
                    ?: throw IllegalStateException("No readable audio stream in ${sourceFile.name}")
                val fmt = extractor.getTrackFormat(audioTrackIdx)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                val durationUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L

                if (mime == MediaFormat.MIMETYPE_AUDIO_MPEG || sourceFile.extension.equals("mp3", ignoreCase = true)) {
                    val mp3Out = if (outputFile.extension.equals("mp3", true)) outputFile
                    else File(outputFile.parentFile, "${outputFile.nameWithoutExtension}.mp3")
                    extractor.selectTrack(audioTrackIdx)
                    val wrote = writeRawSamples(extractor, mp3Out, startUs, endUs)
                    if (wrote == 0L && durationUs > 0L) {
                        cutMp3ByDurationFallback(sourceFile, mp3Out, startMs, endMs, durationUs / 1000L)
                    }
                    return@runCatching mp3Out
                }

                extractor.selectTrack(audioTrackIdx)
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                val maxBufSize = if (fmt.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    fmt.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(256 * 1024)
                } else 512 * 1024

                if (outputFile.exists()) outputFile.delete()
                muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val dstTrack = muxer.addTrack(fmt)
                muxer.start()

                val buf = ByteBuffer.allocateDirect(maxBufSize)
                val info = MediaCodec.BufferInfo()
                var baseTimeUs = -1L
                while (true) {
                    val sampleTime = extractor.sampleTime
                    if (sampleTime < 0 || sampleTime > endUs) break
                    val size = extractor.readSampleData(buf, 0)
                    if (size < 0) break
                    if (sampleTime >= startUs) {
                        if (baseTimeUs < 0L) baseTimeUs = sampleTime
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = (sampleTime - baseTimeUs).coerceAtLeast(0L)
                        info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                        muxer.writeSampleData(dstTrack, buf, info)
                    }
                    extractor.advance()
                }
                muxer.stop()
                outputFile
            } finally {
                runCatching { muxer?.release() }
                runCatching { extractor.release() }
            }
        }
    }

    private fun writeRawSamples(extractor: MediaExtractor, outFile: File, startUs: Long, endUs: Long): Long {
        if (outFile.exists()) outFile.delete()
        if (startUs > 0L) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        val buf = ByteBuffer.allocate(256 * 1024)
        var written = 0L
        FileOutputStream(outFile).use { fos ->
            val tmp = ByteArray(256 * 1024)
            while (true) {
                val ts = extractor.sampleTime
                if (ts < 0 || ts > endUs) break
                buf.clear()
                val sz = extractor.readSampleData(buf, 0)
                if (sz < 0) break
                if (ts >= startUs) {
                    buf.rewind()
                    if (sz <= tmp.size) {
                        buf.get(tmp, 0, sz)
                        fos.write(tmp, 0, sz)
                    } else {
                        val big = ByteArray(sz)
                        buf.get(big)
                        fos.write(big)
                    }
                    written += sz
                }
                extractor.advance()
            }
            fos.flush()
        }
        return written
    }

    private fun cutMp3ByDurationFallback(src: File, dst: File, startMs: Long, endMs: Long, totalMs: Long) {
        val len = src.length()
        if (totalMs <= 0L || len <= 0L) return
        val startByte = ((startMs.toDouble() / totalMs.toDouble()) * len).toLong().coerceIn(0L, len)
        val endByte = ((endMs.toDouble() / totalMs.toDouble()) * len).toLong().coerceIn(startByte, len)
        RandomAccessFile(src, "r").use { raf ->
            FileOutputStream(dst).use { out ->
                raf.seek(startByte)
                val buf = ByteArray(64 * 1024)
                var rem = endByte - startByte
                while (rem > 0L) {
                    val r = raf.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                    if (r <= 0) break
                    out.write(buf, 0, r)
                    rem -= r
                }
            }
        }
    }

    private fun findAudioTrack(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return null
    }
}
