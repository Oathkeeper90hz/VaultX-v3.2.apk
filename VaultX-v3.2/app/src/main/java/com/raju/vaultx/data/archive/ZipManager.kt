package com.raju.vaultx.data.archive

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesKeyStrength
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import java.io.File

object ZipManager {

    fun isEncryptedZip(zipPath: String): Boolean {
        return runCatching {
            val f = File(zipPath)
            if (!f.isFile) return false
            ZipFile(f).isEncrypted
        }.getOrDefault(false)
    }

    suspend fun createZip(
        sourcePaths: List<String>,
        destZipPath: String,
        password: String? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val outFile = File(destZipPath)
            if (outFile.exists()) outFile.delete()
            val usePass = !password.isNullOrEmpty()
            val zipFile = if (usePass) ZipFile(outFile, password!!.toCharArray()) else ZipFile(outFile)

            val params = ZipParameters().apply {
                compressionMethod = CompressionMethod.DEFLATE
                compressionLevel = CompressionLevel.NORMAL
                if (usePass) {
                    isEncryptFiles = true
                    encryptionMethod = EncryptionMethod.AES
                    aesKeyStrength = AesKeyStrength.KEY_STRENGTH_256
                }
            }

            for (raw in sourcePaths) {
                val f = File(raw)
                if (!f.exists()) continue
                if (f.isDirectory) zipFile.addFolder(f, params)
                else zipFile.addFile(f, params)
            }
            outFile
        }
    }

    suspend fun extractZipSafely(
        zipPath: String,
        destDirPath: String,
        password: String? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(zipPath)
            require(src.isFile) { "Archive not found" }
            val destDir = File(destDirPath).apply { mkdirs() }
            val canonicalDest = destDir.canonicalPath + File.separator

            val zipFile = if (!password.isNullOrEmpty()) ZipFile(src, password.toCharArray()) else ZipFile(src)

            if (zipFile.isEncrypted && password.isNullOrEmpty()) {
                throw ZipException("Password required", ZipException.Type.WRONG_PASSWORD)
            }

            val headers = zipFile.fileHeaders
            var totalUncompressed = 0L
            for (hdr in headers) {
                val entryName = hdr.fileName
                if (entryName.contains("..") || entryName.startsWith("/") || entryName.startsWith("\\")) {
                    throw SecurityException("Blocked unsafe path in ZIP: $entryName")
                }
                val resolved = File(destDir, entryName).canonicalPath
                if (resolved != destDir.canonicalPath && !resolved.startsWith(canonicalDest)) {
                    throw SecurityException("Blocked Zip-Slip attempt: $entryName")
                }
                if (hdr.uncompressedSize > 0L) totalUncompressed += hdr.uncompressedSize
                if (totalUncompressed > 12L * 1024L * 1024L * 1024L) {
                    throw SecurityException("Blocked potential Zip Bomb (>12 GB declared)")
                }
            }

            zipFile.extractAll(destDir.absolutePath)
            destDir
        }
    }
}
