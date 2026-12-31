package com.raju.vaultx.service.transfer

import android.content.Context
import android.media.MediaScannerConnection
import com.raju.vaultx.data.fs.FileSystemRepository
import com.raju.vaultx.data.fs.StorageRefreshBus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class HighSpeedTransferEngine(
    private val context: Context,
    private val fsRepo: FileSystemRepository
) {
    private val pausedFlag = AtomicBoolean(false)
    private val cancelledFlag = AtomicBoolean(false)

    @Volatile
    private var applyAllConflictAction: ConflictAction? = null

    fun setPaused(paused: Boolean) {
        pausedFlag.set(paused)
        TransferStateHolder.state.update { it.copy(paused = paused) }
    }

    fun cancel() {
        cancelledFlag.set(true)
        pausedFlag.set(false)
        TransferStateHolder.state.value.activeConflict?.deferred?.complete(ConflictAction.SKIP to true)
    }

    fun resolveConflict(action: ConflictAction, applyToAll: Boolean) {
        if (applyToAll) applyAllConflictAction = action
        TransferStateHolder.state.value.activeConflict?.deferred?.complete(action to applyToAll)
        TransferStateHolder.state.update { it.copy(activeConflict = null) }
    }

    suspend fun execute(request: TransferRequest) = withContext(Dispatchers.IO) {
        pausedFlag.set(false)
        cancelledFlag.set(false)
        applyAllConflictAction = null

        val filesDone = AtomicInteger(0)
        val bytesDone = AtomicLong(0L)
        val startMs = System.currentTimeMillis()
        val scannedPaths = mutableListOf<String>()

        when (request.opType) {
            TransferOpType.DELETE -> {
                val targets = request.sourcePaths.map { File(it) }
                val total = targets.size
                TransferStateHolder.state.value = TransferProgressState(
                    active = true,
                    opType = TransferOpType.DELETE,
                    filesTotal = total,
                    statusMessage = "Deleting $total item(s)..."
                )
                for (f in targets) {
                    if (cancelledFlag.get()) break
                    waitIfPaused()
                    TransferStateHolder.state.update { it.copy(currentFileName = f.name) }
                    fsRepo.deletePathWithSafFallback(f.absolutePath, request.sdTreeUri)
                    scannedPaths.add(f.absolutePath)
                    val done = filesDone.incrementAndGet()
                    TransferStateHolder.state.update { it.copy(filesDone = done) }
                }
            }

            TransferOpType.EXTRACT -> {
                val zipPath = request.sourcePaths.firstOrNull()
                if (zipPath != null) {
                    val zipFile = File(zipPath)
                    TransferStateHolder.state.value = TransferProgressState(
                        active = true,
                        opType = TransferOpType.EXTRACT,
                        currentFileName = zipFile.name,
                        filesTotal = 1,
                        statusMessage = "Extracting ${zipFile.name}..."
                    )
                    fsRepo.extractZip(zipPath, request.destDirPath)
                    scannedPaths.add(request.destDirPath)
                    TransferStateHolder.state.update { it.copy(filesDone = 1) }
                }
            }

            TransferOpType.COPY, TransferOpType.MOVE -> {
                val destRoot = File(request.destDirPath).apply { mkdirs() }
                val isMove = request.opType == TransferOpType.MOVE
                val tasks = buildFileTasks(request.sourcePaths, destRoot)
                val totalFiles = tasks.size
                val totalBytes = tasks.sumOf { it.src.length().coerceAtLeast(0L) }

                TransferStateHolder.state.value = TransferProgressState(
                    active = true,
                    opType = request.opType,
                    filesTotal = totalFiles,
                    bytesTotal = totalBytes,
                    statusMessage = "${request.opType.label} $totalFiles item(s)..."
                )

                val smallTasks = tasks.filter { it.src.length() < SMALL_FILE_THRESHOLD }
                val largeTasks = tasks.filter { it.src.length() >= SMALL_FILE_THRESHOLD }

                val sem = Semaphore(4)
                coroutineScope {
                    smallTasks.map { task ->
                        async(Dispatchers.IO) {
                            sem.withPermit {
                                if (!cancelledFlag.get()) {
                                    processSingleTransfer(
                                        task, isMove, request.sdTreeUri,
                                        bytesDone, filesDone, totalBytes, startMs, scannedPaths
                                    )
                                }
                            }
                        }
                    }.awaitAll()
                }

                for (task in largeTasks) {
                    if (cancelledFlag.get()) break
                    processSingleTransfer(
                        task, isMove, request.sdTreeUri,
                        bytesDone, filesDone, totalBytes, startMs, scannedPaths
                    )
                }

                if (isMove && !cancelledFlag.get()) {
                    for (raw in request.sourcePaths) {
                        val f = File(raw)
                        if (f.isDirectory && f.exists() && isDirEmptyRecursive(f)) {
                            f.deleteRecursively()
                        }
                    }
                }
            }
        }

        if (scannedPaths.isNotEmpty()) {
            runCatching {
                MediaScannerConnection.scanFile(context, scannedPaths.distinct().toTypedArray(), null, null)
            }
        }

        val wasCancelled = cancelledFlag.get()
        StorageRefreshBus.notifyChanged()
        TransferStateHolder.state.update {
            it.copy(
                active = false,
                paused = false,
                activeConflict = null,
                statusMessage = if (wasCancelled) "Cancelled" else "Completed",
                finishedVersion = System.currentTimeMillis()
            )
        }
    }

    private data class FileTransferTask(val src: File, val dst: File)

    private fun buildFileTasks(sourcePaths: List<String>, destRoot: File): List<FileTransferTask> {
        val out = mutableListOf<FileTransferTask>()
        for (raw in sourcePaths) {
            val src = File(raw)
            if (!src.exists()) continue
            if (src.isDirectory) collectFolderTasks(src, File(destRoot, src.name), out)
            else out.add(FileTransferTask(src, File(destRoot, src.name)))
        }
        return out
    }

    private fun collectFolderTasks(srcDir: File, dstDir: File, out: MutableList<FileTransferTask>) {
        dstDir.mkdirs()
        srcDir.listFiles().orEmpty().forEach { child ->
            val target = File(dstDir, child.name)
            if (child.isDirectory) collectFolderTasks(child, target, out)
            else out.add(FileTransferTask(child, target))
        }
    }

    private suspend fun processSingleTransfer(
        task: FileTransferTask,
        isMove: Boolean,
        sdTreeUri: String,
        bytesDone: AtomicLong,
        filesDone: AtomicInteger,
        totalBytes: Long,
        startMs: Long,
        scannedPaths: MutableList<String>
    ) {
        waitIfPaused()
        if (cancelledFlag.get()) return
        if (task.src.canonicalPath == task.dst.canonicalPath) {
            filesDone.incrementAndGet()
            return
        }

        TransferStateHolder.state.update { it.copy(currentFileName = task.src.name) }

        var targetFile = task.dst
        targetFile.parentFile?.mkdirs()

        if (targetFile.exists()) {
            when (askConflictResolution(task.src.name, targetFile.absolutePath)) {
                ConflictAction.SKIP -> {
                    bytesDone.addAndGet(task.src.length())
                    filesDone.incrementAndGet()
                    updateMetrics(bytesDone.get(), filesDone.get(), totalBytes, startMs)
                    return
                }
                ConflictAction.AUTO_RENAME -> targetFile = uniqueAutoRename(targetFile)
                ConflictAction.OVERWRITE -> targetFile.delete()
            }
        }

        val srcSize = task.src.length()
        if (isMove && tryAtomicFastMove(task.src, targetFile)) {
            bytesDone.addAndGet(srcSize)
            filesDone.incrementAndGet()
            synchronized(scannedPaths) {
                scannedPaths.add(task.src.absolutePath)
                scannedPaths.add(targetFile.absolutePath)
            }
            updateMetrics(bytesDone.get(), filesDone.get(), totalBytes, startMs)
            return
        }

        val copied = copyHighSpeed(task.src, targetFile, sdTreeUri) { delta ->
            val newBytes = bytesDone.addAndGet(delta)
            updateMetrics(newBytes, filesDone.get(), totalBytes, startMs)
        }

        if (copied && !cancelledFlag.get()) {
            if (isMove && (!targetFile.exists() || targetFile.length() == srcSize || srcSize == 0L)) {
                fsRepo.deletePathWithSafFallback(task.src.absolutePath, sdTreeUri)
            }
            synchronized(scannedPaths) {
                if (isMove) scannedPaths.add(task.src.absolutePath)
                scannedPaths.add(targetFile.absolutePath)
            }
        }

        val doneCount = filesDone.incrementAndGet()
        updateMetrics(bytesDone.get(), doneCount, totalBytes, startMs)
    }

    private fun tryAtomicFastMove(src: File, dst: File): Boolean = try {
        if (src.renameTo(dst)) true
        else {
            Files.move(src.toPath(), dst.toPath(), StandardCopyOption.ATOMIC_MOVE)
            true
        }
    } catch (_: Exception) {
        false
    }

    private suspend fun copyHighSpeed(
        src: File,
        dst: File,
        sdTreeUri: String,
        onBytes: (Long) -> Unit
    ): Boolean {
        val directResult = runCatching {
            FileInputStream(src).channel.use { inCh ->
                FileOutputStream(dst).channel.use { outCh ->
                    val size = inCh.size()
                    var position = 0L
                    val chunk = 2L * 1024L * 1024L
                    while (position < size) {
                        waitIfPaused()
                        if (cancelledFlag.get()) {
                            dst.delete()
                            return@runCatching false
                        }
                        val transferred = inCh.transferTo(position, minOf(chunk, size - position), outCh)
                        if (transferred > 0L) {
                            position += transferred
                            onBytes(transferred)
                        } else {
                            val directBuf = ByteBuffer.allocateDirect(2 * 1024 * 1024)
                            inCh.position(position)
                            val read = inCh.read(directBuf)
                            if (read <= 0) break
                            directBuf.flip()
                            while (directBuf.hasRemaining()) outCh.write(directBuf)
                            position += read
                            onBytes(read.toLong())
                        }
                    }
                    true
                }
            }
        }
        if (directResult.isSuccess) return directResult.getOrDefault(false)

        val docDir = fsRepo.resolveSafDirectory(dst.parent ?: "", sdTreeUri) ?: return false
        docDir.findFile(dst.name)?.delete()
        val created = docDir.createFile("application/octet-stream", dst.name) ?: return false
        return runCatching {
            FileInputStream(src).use { input ->
                context.contentResolver.openOutputStream(created.uri)?.use { output ->
                    val buf = ByteArray(1024 * 1024)
                    while (true) {
                        waitIfPaused()
                        if (cancelledFlag.get()) {
                            created.delete()
                            return@runCatching false
                        }
                        val r = input.read(buf)
                        if (r <= 0) break
                        output.write(buf, 0, r)
                        onBytes(r.toLong())
                    }
                    output.flush()
                    true
                } ?: false
            }
        }.getOrDefault(false)
    }

    private suspend fun askConflictResolution(srcName: String, dstPath: String): ConflictAction {
        applyAllConflictAction?.let { return it }
        val deferred = CompletableDeferred<Pair<ConflictAction, Boolean>>()
        TransferStateHolder.state.update {
            it.copy(activeConflict = ConflictPrompt(srcName, dstPath, deferred))
        }
        val (action, applyAll) = deferred.await()
        if (applyAll) applyAllConflictAction = action
        return action
    }

    private suspend fun waitIfPaused() {
        while (pausedFlag.get() && !cancelledFlag.get()) delay(150L)
    }

    private fun updateMetrics(doneBytes: Long, doneFiles: Int, totalBytes: Long, startMs: Long) {
        val elapsedSec = maxOf(0.05, (System.currentTimeMillis() - startMs) / 1000.0)
        val mbps = (doneBytes.toDouble() / (1024.0 * 1024.0)) / elapsedSec
        val remainingBytes = (totalBytes - doneBytes).coerceAtLeast(0L)
        val bytesPerSec = doneBytes.toDouble() / elapsedSec
        val eta = if (bytesPerSec > 100.0) (remainingBytes / bytesPerSec).toLong() else 0L

        TransferStateHolder.state.update {
            it.copy(bytesDone = doneBytes, filesDone = doneFiles, speedMBps = mbps, etaSeconds = eta)
        }
    }

    private fun uniqueAutoRename(target: File): File {
        val parent = target.parentFile ?: return target
        val stem = target.nameWithoutExtension
        val ext = target.extension
        var idx = 1
        while (true) {
            val cand = File(parent, if (ext.isNotEmpty()) "$stem ($idx).$ext" else "$stem ($idx)")
            if (!cand.exists()) return cand
            idx++
        }
    }

    private fun isDirEmptyRecursive(dir: File): Boolean {
        val list = dir.listFiles() ?: return true
        return list.all { it.isDirectory && isDirEmptyRecursive(it) }
    }

    companion object {
        private const val SMALL_FILE_THRESHOLD = 4L * 1024L * 1024L
    }
}
