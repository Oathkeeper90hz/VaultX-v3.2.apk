package com.raju.vaultx.data.vault

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class VaultCryptoEngine {

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    fun encryptFile(sourceFile: File, destBlobFile: File) {
        val key = getOrCreateKey()
        val totalLen = sourceFile.length()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        BufferedInputStream(FileInputStream(sourceFile), CHUNK_SIZE).use { input ->
            BufferedOutputStream(FileOutputStream(destBlobFile), CHUNK_SIZE + 4096).use { output ->
                writeHeader(output, CHUNK_SIZE, totalLen)
                val plainBuf = ByteArray(CHUNK_SIZE)
                var chunkIndex = 0L
                while (true) {
                    val read = readFully(input, plainBuf)
                    if (read <= 0) break
                    cipher.init(Cipher.ENCRYPT_MODE, key)
                    val iv = cipher.iv
                    cipher.updateAAD(longToBytes(chunkIndex))
                    val encrypted = cipher.doFinal(plainBuf, 0, read)
                    output.write(iv)
                    output.write(encrypted)
                    chunkIndex++
                }
                output.flush()
            }
        }
    }

    fun encryptBytes(plainBytes: ByteArray, destBlobFile: File) {
        val key = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        BufferedOutputStream(FileOutputStream(destBlobFile), CHUNK_SIZE + 4096).use { output ->
            writeHeader(output, CHUNK_SIZE, plainBytes.size.toLong())
            var offset = 0
            var chunkIndex = 0L
            while (offset < plainBytes.size) {
                val len = minOf(CHUNK_SIZE, plainBytes.size - offset)
                cipher.init(Cipher.ENCRYPT_MODE, key)
                val iv = cipher.iv
                cipher.updateAAD(longToBytes(chunkIndex))
                val encrypted = cipher.doFinal(plainBytes, offset, len)
                output.write(iv)
                output.write(encrypted)
                offset += len
                chunkIndex++
            }
            output.flush()
        }
    }

    fun decryptFile(sourceBlobFile: File, destFile: File) {
        openSeekableReader(sourceBlobFile, encrypted = true).use { reader ->
            BufferedOutputStream(FileOutputStream(destFile), CHUNK_SIZE).use { out ->
                val buf = ByteArray(CHUNK_SIZE)
                var pos = 0L
                val total = reader.plainLength
                while (pos < total) {
                    val r = reader.readAt(pos, buf, 0, minOf(buf.size.toLong(), total - pos).toInt())
                    if (r <= 0) break
                    out.write(buf, 0, r)
                    pos += r
                }
                out.flush()
            }
        }
    }

    fun decryptAllToMemory(blobFile: File, encrypted: Boolean, maxBytes: Int = 16 * 1024 * 1024): ByteArray {
        openSeekableReader(blobFile, encrypted).use { reader ->
            val len = minOf(reader.plainLength, maxBytes.toLong()).toInt()
            val out = ByteArrayOutputStream(len)
            val buf = ByteArray(CHUNK_SIZE)
            var pos = 0L
            while (pos < len) {
                val r = reader.readAt(pos, buf, 0, minOf(buf.size.toLong(), len - pos).toInt())
                if (r <= 0) break
                out.write(buf, 0, r)
                pos += r
            }
            return out.toByteArray()
        }
    }

    fun openSeekableReader(blobFile: File, encrypted: Boolean): SeekableVaultReader {
        return if (!encrypted) PlainSeekableReader(blobFile)
        else EncryptedSeekableReader(blobFile, getOrCreateKey())
    }

    private fun writeHeader(out: OutputStream, chunkSize: Int, totalPlainLen: Long) {
        val hdr = ByteBuffer.allocate(HEADER_LEN)
            .put(MAGIC)
            .putInt(chunkSize)
            .putLong(totalPlainLen)
            .putInt(0)
            .array()
        out.write(hdr)
    }

    private fun readFully(input: InputStream, buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val r = input.read(buf, total, buf.size - total)
            if (r == -1) break
            total += r
        }
        return total
    }

    interface SeekableVaultReader : Closeable {
        val plainLength: Long
        fun readAt(plainOffset: Long, dest: ByteArray, destOffset: Int, length: Int): Int
    }

    private class PlainSeekableReader(file: File) : SeekableVaultReader {
        private val raf = RandomAccessFile(file, "r")
        override val plainLength: Long = file.length()

        override fun readAt(plainOffset: Long, dest: ByteArray, destOffset: Int, length: Int): Int {
            if (plainOffset >= plainLength) return -1
            raf.seek(plainOffset)
            val toRead = minOf(length.toLong(), plainLength - plainOffset).toInt()
            return raf.read(dest, destOffset, toRead)
        }

        override fun close() = raf.close()
    }

    private class EncryptedSeekableReader(
        file: File,
        private val key: SecretKey
    ) : SeekableVaultReader {
        private val raf = RandomAccessFile(file, "r")
        private val cipher = Cipher.getInstance(TRANSFORMATION)
        private val chunkSize: Int
        override val plainLength: Long
        private var cachedChunkIndex: Long = -1L
        private var cachedPlainChunk: ByteArray = ByteArray(0)

        init {
            val hdr = ByteArray(HEADER_LEN)
            raf.seek(0)
            raf.readFully(hdr)
            val bb = ByteBuffer.wrap(hdr)
            val magic = ByteArray(4)
            bb.get(magic)
            require(magic.contentEquals(MAGIC)) { "Corrupt or invalid Vault blob header" }
            chunkSize = bb.int
            plainLength = bb.long
        }

        override fun readAt(plainOffset: Long, dest: ByteArray, destOffset: Int, length: Int): Int {
            if (plainOffset >= plainLength) return -1
            val chunkIndex = plainOffset / chunkSize
            val offsetInChunk = (plainOffset % chunkSize).toInt()

            if (chunkIndex != cachedChunkIndex) {
                cachedPlainChunk = decryptChunk(chunkIndex)
                cachedChunkIndex = chunkIndex
            }
            val available = cachedPlainChunk.size - offsetInChunk
            if (available <= 0) return -1
            val copyLen = minOf(length, available)
            System.arraycopy(cachedPlainChunk, offsetInChunk, dest, destOffset, copyLen)
            return copyLen
        }

        private fun decryptChunk(chunkIndex: Long): ByteArray {
            val encryptedChunkStride = IV_LEN.toLong() + chunkSize.toLong() + GCM_TAG_LEN.toLong()
            val filePos = HEADER_LEN.toLong() + chunkIndex * encryptedChunkStride
            val expectedPlainLen = minOf(chunkSize.toLong(), plainLength - chunkIndex * chunkSize).toInt()
            val cipherLen = expectedPlainLen + GCM_TAG_LEN

            raf.seek(filePos)
            val iv = ByteArray(IV_LEN)
            raf.readFully(iv)
            val cipherBytes = ByteArray(cipherLen)
            raf.readFully(cipherBytes)

            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LEN * 8, iv))
            cipher.updateAAD(longToBytes(chunkIndex))
            return cipher.doFinal(cipherBytes)
        }

        override fun close() {
            cachedPlainChunk.fill(0)
            raf.close()
        }
    }

    companion object {
        private val MAGIC = byteArrayOf('V'.code.toByte(), 'X'.code.toByte(), 'V'.code.toByte(), '1'.code.toByte())
        private const val HEADER_LEN = 20
        private const val CHUNK_SIZE = 262_144 // 256 KB fast streaming chunks
        private const val IV_LEN = 12
        private const val GCM_TAG_LEN = 16
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "VaultX_Vault_AES256"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        private fun longToBytes(v: Long): ByteArray = ByteBuffer.allocate(8).putLong(v).array()
    }
}
