package com.raju.vaultx.data.fs

import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.io.File
import java.util.ArrayDeque
import java.util.Locale

class StorageAnalyzerUseCase {

    fun analyzeDirectory(
        dirPath: String,
        showHidden: Boolean,
        archivedPaths: Set<String>
    ): Flow<List<AnalyzerEntry>> = flow {
        val dir = File(dirPath)
        if (!dir.isDirectory) {
            emit(emptyList())
            return@flow
        }

        val totalVolumeBytes = runCatching {
            StatFs(dir.absolutePath).totalBytes.coerceAtLeast(1L)
        }.getOrDefault(1L)

        val children = dir.listFiles().orEmpty()
            .filter { (showHidden || !it.name.startsWith(".")) && it.absolutePath !in archivedPaths }

        val directMap = LinkedHashMap<String, Triple<Long, Long, Int>>(children.size)
        val fileItemMap = LinkedHashMap<String, FileItem>(children.size)

        for (child in children) {
            val isDir = child.isDirectory
            val len = if (isDir) 0L else child.length()
            val mod = child.lastModified()
            val item = FileItem(
                name = child.name,
                path = child.absolutePath,
                isDirectory = isDir,
                sizeBytes = len,
                lastModifiedMs = mod,
                childCount = 0,
                extension = if (isDir) "" else child.extension,
                mimeType = if (isDir) "inode/directory" else guessMimeType(child.name),
                isHidden = child.name.startsWith("."),
                formattedSize = if (isDir) "" else formatSize(len),
                formattedDate = formatCompactDate(mod)
            )
            fileItemMap[child.absolutePath] = item
            directMap[child.absolutePath] = if (isDir) Triple(0L, 0L, 0) else Triple(len, 0L, 1)
        }

        var lastEmitMs = System.currentTimeMillis()
        for (child in children) {
            if (!currentCoroutineContext().isActive) return@flow
            if (!child.isDirectory) continue

            val (directBytes, subBytes, count) = computeFolderBreakdown(child)
            directMap[child.absolutePath] = Triple(directBytes, subBytes, count)

            val now = System.currentTimeMillis()
            if (now - lastEmitMs >= 260L) {
                emit(buildSortedEntries(fileItemMap, directMap, totalVolumeBytes))
                lastEmitMs = now
            }
        }

        emit(buildSortedEntries(fileItemMap, directMap, totalVolumeBytes))
    }.flowOn(Dispatchers.IO)

    private fun computeFolderBreakdown(root: File): Triple<Long, Long, Int> {
        var directFilesBytes = 0L
        var subfolderBytes = 0L
        var totalFiles = 0

        val topChildren = root.listFiles() ?: return Triple(0L, 0L, 0)
        val stack = ArrayDeque<File>()
        for (c in topChildren) {
            if (c.isDirectory) stack.push(c)
            else {
                directFilesBytes += c.length()
                totalFiles++
            }
        }

        while (stack.isNotEmpty()) {
            val cur = stack.pop()
            val list = cur.listFiles() ?: continue
            for (f in list) {
                if (f.isDirectory) stack.push(f)
                else {
                    subfolderBytes += f.length()
                    totalFiles++
                }
            }
        }
        return Triple(directFilesBytes, subfolderBytes, totalFiles)
    }

    private fun buildSortedEntries(
        items: Map<String, FileItem>,
        sizes: Map<String, Triple<Long, Long, Int>>,
        totalVolumeBytes: Long
    ): List<AnalyzerEntry> {
        val raw = items.values.map { item ->
            val (direct, sub, count) = sizes[item.path] ?: Triple(item.sizeBytes, 0L, 1)
            val total = direct + sub
            val pct = ((total.toDouble() / totalVolumeBytes.toDouble()) * 100.0).toFloat()
            val fmtTot = formatSize(total)
            AnalyzerEntry(
                item = item.copy(sizeBytes = total, childCount = if (item.isDirectory) count else 0, formattedSize = fmtTot),
                totalSizeBytes = total,
                directFilesBytes = direct,
                subfolderBytes = sub,
                recursiveFileCount = count,
                percentOfStorage = pct,
                ratioInCurrentDir = 0f,
                formattedTotal = fmtTot,
                formattedPercent = String.format(Locale.US, "%.2f%%", pct)
            )
        }.sortedByDescending { it.totalSizeBytes }

        val maxInDir = raw.firstOrNull()?.totalSizeBytes?.coerceAtLeast(1L) ?: 1L
        return raw.map { entry ->
            entry.copy(
                ratioInCurrentDir = (entry.totalSizeBytes.toDouble() / maxInDir.toDouble()).toFloat().coerceIn(0f, 1f)
            )
        }
    }
}
