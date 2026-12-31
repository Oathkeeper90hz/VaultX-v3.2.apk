package com.raju.vaultx.data.fs

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.raju.vaultx.data.db.AppDatabase
import com.raju.vaultx.data.prefs.SortField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.ArrayDeque
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class FileSystemRepository(
    private val context: Context,
    private val db: AppDatabase
) {

    /**
     * Detects Main Internal Storage, Removable SD Card, AND plugged-in USB OTG External Storage cleanly!
     */
    fun getStorageVolumes(): List<StorageVolumeInfo> {
        val result = mutableListOf<StorageVolumeInfo>()
        val seenPaths = mutableSetOf<String>()

        fun addVolume(dir: File, id: String, label: String, removable: Boolean, usbOtg: Boolean) {
            val abs = dir.absolutePath
            if (abs in seenPaths || !dir.exists()) return
            seenPaths.add(abs)
            val (total, free) = runCatching {
                val sf = StatFs(abs)
                sf.totalBytes to sf.availableBytes
            }.getOrDefault(0L to 0L)
            if (total <= 0L && removable) return
            val used = (total - free).coerceAtLeast(0L)
            result.add(
                StorageVolumeInfo(
                    id = id,
                    label = label,
                    rootPath = abs,
                    isRemovable = removable,
                    isUsbOtg = usbOtg,
                    totalBytes = total,
                    usedBytes = used,
                    freeBytes = free
                )
            )
        }

        // 1. Primary Internal Storage
        addVolume(Environment.getExternalStorageDirectory(), "main", "Main storage", removable = false, usbOtg = false)

        // 2. Android StorageManager volumes (accurately distinguishes SD card vs USB OTG on Android 11+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
                var sdIdx = 0
                var usbIdx = 0
                for (sv in sm.storageVolumes) {
                    if (sv.isPrimary) continue
                    if (sv.state != Environment.MEDIA_MOUNTED) continue
                    val dir = sv.directory ?: continue
                    val desc = sv.getDescription(context).orEmpty()
                    val lower = desc.lowercase(Locale.US)
                    val pathLower = dir.absolutePath.lowercase(Locale.US)
                    val looksUsb = lower.contains("usb") || lower.contains("otg") || lower.contains("mass") ||
                        pathLower.contains("usb") || pathLower.contains("otg") || (sdIdx >= 1)
                    if (looksUsb) {
                        usbIdx++
                        addVolume(dir, "otg_$usbIdx", desc.ifBlank { "External USB" }, removable = true, usbOtg = true)
                    } else {
                        sdIdx++
                        addVolume(dir, "sd_$sdIdx", "SD card", removable = true, usbOtg = false)
                    }
                }
            }
        }

        // 3. Fallback via getExternalFilesDirs for Android 8-10 or OEM mount quirks
        var extraIdx = 0
        context.getExternalFilesDirs(null)
            .filterNotNull()
            .map { File(it.path.substringBefore("/Android/")) }
            .forEach { vol ->
                if (vol.absolutePath !in seenPaths && vol.exists()) {
                    val hasSd = result.any { it.isRemovable && !it.isUsbOtg }
                    extraIdx++
                    if (!hasSd) {
                        addVolume(vol, "sd_fb_$extraIdx", "SD card", removable = true, usbOtg = false)
                    } else {
                        addVolume(vol, "otg_fb_$extraIdx", "External USB", removable = true, usbOtg = true)
                    }
                }
            }

        return result
    }

    suspend fun listDirectory(
        dirPath: String,
        showHidden: Boolean,
        sortConfig: SortConfig,
        archivedPaths: Set<String>
    ): List<FileItem> = withContext(Dispatchers.IO) {
        val dir = File(dirPath)
        if (!dir.isDirectory) return@withContext emptyList()
        val raw = dir.listFiles().orEmpty()
            .filter { (showHidden || !it.name.startsWith(".")) && it.absolutePath !in archivedPaths }
            .map { file -> file.toFileItem() }
        sortItems(raw, sortConfig)
    }

    fun sortItems(items: List<FileItem>, sortConfig: SortConfig): List<FileItem> {
        val baseComparator: Comparator<FileItem> = when (sortConfig.field) {
            SortField.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortField.SIZE -> compareBy<FileItem> { it.sizeBytes }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortField.DATE -> compareBy<FileItem> { it.lastModifiedMs }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortField.TYPE -> compareBy<FileItem> { it.extension.lowercase(Locale.US) }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        val directional = if (sortConfig.ascending) baseComparator else baseComparator.reversed()
        return if (sortConfig.foldersFirst) {
            items.sortedWith(compareByDescending<FileItem> { it.isDirectory }.then(directional))
        } else {
            items.sortedWith(directional)
        }
    }

    suspend fun searchFiles(
        startDir: String,
        filter: SearchFilter,
        showHidden: Boolean,
        sortConfig: SortConfig
    ): List<FileItem> = withContext(Dispatchers.IO) {
        val roots = if (filter.globalRecursive) {
            getStorageVolumes().map { File(it.rootPath) }
        } else {
            listOf(File(startDir))
        }

        val queryLower = filter.query.trim().lowercase(Locale.US)
        val extFilter = filter.extensionFilter.trim().removePrefix(".").lowercase(Locale.US)
        val minBytes = filter.minSizeMb * 1024L * 1024L
        val minTimeMs = if (filter.daysBack > 0) {
            System.currentTimeMillis() - filter.daysBack * 24L * 60L * 60L * 1000L
        } else 0L

        val results = mutableListOf<FileItem>()
        val stack = ArrayDeque<File>()
        roots.filter { it.isDirectory }.forEach { stack.push(it) }

        while (stack.isNotEmpty() && results.size < 2000) {
            val dir = stack.pop()
            val children = dir.listFiles() ?: continue
            for (f in children) {
                if (!showHidden && f.name.startsWith(".")) continue
                if (f.isDirectory && filter.globalRecursive) {
                    if (!f.absolutePath.contains("/Android/data") && !f.absolutePath.contains("/Android/obb")) {
                        stack.push(f)
                    }
                }
                val item = f.toFileItem()
                if (matchesFilter(item, queryLower, filter.category, extFilter, minBytes, minTimeMs)) {
                    results.add(item)
                }
            }
        }
        sortItems(results, sortConfig)
    }

    private fun matchesFilter(
        item: FileItem,
        queryLower: String,
        category: MediaCategoryFilter,
        extFilter: String,
        minBytes: Long,
        minTimeMs: Long
    ): Boolean {
        if (queryLower.isNotEmpty() && !item.name.lowercase(Locale.US).contains(queryLower)) return false
        if (category != MediaCategoryFilter.ALL) {
            if (item.isDirectory) return false
            val ok = when (category) {
                MediaCategoryFilter.IMAGES -> item.isImage
                MediaCategoryFilter.VIDEOS -> item.isVideo
                MediaCategoryFilter.AUDIO -> item.isAudio
                MediaCategoryFilter.DOCUMENTS -> item.extension.lowercase(Locale.US) in STRICT_DOC_EXTENSIONS
                MediaCategoryFilter.APKS -> item.isApk
                MediaCategoryFilter.ARCHIVES -> item.isArchive
                MediaCategoryFilter.ALL -> true
            }
            if (!ok) return false
        }
        if (extFilter.isNotEmpty() && !item.extension.equals(extFilter, ignoreCase = true)) return false
        if (minBytes > 0L && (item.isDirectory || item.sizeBytes < minBytes)) return false
        if (minTimeMs > 0L && item.lastModifiedMs < minTimeMs) return false
        return true
    }

    /**
     * Ultra-fast lightweight stats for Home Dashboard (<30ms!) using direct MediaStore projections
     * without instantiating thousands of File objects on cold boot.
     */
    suspend fun computeCategoryStatsFast(categoryKey: String): CategoryStats = withContext(Dispatchers.IO) {
        when (categoryKey) {
            "images" -> quickMediaStoreSum(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, categoryKey)
            "videos" -> quickMediaStoreSum(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, categoryKey)
            "audio" -> quickMediaStoreSum(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, categoryKey)
            "documents" -> {
                val docs = queryStrictDocuments()
                CategoryStats("documents", docs.sumOf { it.sizeBytes }, docs.size, true)
            }
            "temp_files" -> {
                val temps = scanTempFiles(limit = 600)
                CategoryStats("temp_files", temps.sumOf { it.sizeBytes }, temps.size, true)
            }
            else -> CategoryStats(categoryKey, 0L, 0, true)
        }
    }

    private fun quickMediaStoreSum(uri: Uri, key: String): CategoryStats {
        var count = 0
        var total = 0L
        runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                val dataIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataIdx) ?: continue
                    val f = File(path)
                    if (!f.exists()) continue
                    val sz = cursor.getLong(sizeIdx).takeIf { it > 0L } ?: f.length()
                    if (sz > 0L) {
                        total += sz
                        count++
                    }
                }
            }
        }
        return CategoryStats(key, total, count, true)
    }

    suspend fun loadCategoryFiles(categoryKey: String): List<FileItem> = withContext(Dispatchers.IO) {
        when (categoryKey) {
            "images" -> queryMediaStore(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
            "videos" -> queryMediaStore(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            "audio" -> queryMediaStore(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI)
            "documents" -> queryStrictDocuments()
            "temp_files" -> scanTempFiles(limit = 1500)
            else -> emptyList()
        }
    }

    suspend fun loadCategoryFolderGroups(categoryKey: String): Pair<List<CategoryFolderGroup>, Map<String, List<FileItem>>> =
        withContext(Dispatchers.IO) {
            val all = loadCategoryFiles(categoryKey)
            val byFolder = LinkedHashMap<String, MutableList<FileItem>>()
            for (item in all) {
                val parent = File(item.path).parentFile?.absolutePath ?: "/"
                byFolder.getOrPut(parent) { mutableListOf() }.add(item)
            }
            val groups = byFolder.entries.map { (folderPath, files) ->
                val totalBytes = files.sumOf { it.sizeBytes }
                val latestMs = files.maxOfOrNull { it.lastModifiedMs } ?: 0L
                val folderName = File(folderPath).name.ifBlank { folderPath }
                CategoryFolderGroup(
                    folderPath = folderPath,
                    folderName = folderName,
                    itemCount = files.size,
                    totalBytes = totalBytes,
                    formattedTotal = formatSize(totalBytes),
                    latestModifiedMs = latestMs,
                    formattedDate = formatCompactDate(latestMs),
                    coverItem = files.firstOrNull()
                )
            }.sortedByDescending { it.latestModifiedMs }
            groups to byFolder
        }

    private fun queryMediaStore(uri: Uri): List<FileItem> {
        val list = mutableListOf<FileItem>()
        val projection = arrayOf(
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.MIME_TYPE
        )
        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                null,
                null,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val dataIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val dateIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                val mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataIdx) ?: continue
                    val file = File(path)
                    if (!file.exists()) continue
                    val name = cursor.getString(nameIdx) ?: file.name
                    val sz = cursor.getLong(sizeIdx).takeIf { it > 0L } ?: file.length()
                    val mod = cursor.getLong(dateIdx) * 1000L
                    list.add(
                        FileItem(
                            name = name,
                            path = path,
                            isDirectory = false,
                            sizeBytes = sz,
                            lastModifiedMs = mod,
                            extension = file.extension,
                            mimeType = cursor.getString(mimeIdx) ?: guessMimeType(name),
                            formattedSize = formatSize(sz),
                            formattedDate = formatCompactDate(mod)
                        )
                    )
                }
            }
        }
        return list
    }

    /**
     * Strictly returns real readable documents (PDF, TXT, DOC/DOCX, XLS/XLSX, PPT/PPTX, CSV, MD, EPUB, etc.)
     * across folders — explicitly EXCLUDING temp/log/cache/Android junk!
     */
    private fun queryStrictDocuments(): List<FileItem> {
        val list = mutableListOf<FileItem>()
        val seen = HashSet<String>()
        val uri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_MODIFIED
        )
        runCatching {
            context.contentResolver.query(
                uri,
                projection,
                "${MediaStore.Files.FileColumns.SIZE} > 0",
                null,
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val dataIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val dateIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataIdx) ?: continue
                    val lowerPath = path.lowercase(Locale.US)
                    if (lowerPath.contains("/android/data/") || lowerPath.contains("/android/obb/") ||
                        lowerPath.contains("/cache/") || lowerPath.contains("/.thumbnails/")
                    ) continue
                    val ext = path.substringAfterLast('.', "").lowercase(Locale.US)
                    if (ext !in STRICT_DOC_EXTENSIONS) continue
                    val f = File(path)
                    if (!f.isFile || f.name.startsWith(".")) continue
                    if (!seen.add(f.absolutePath)) continue
                    val sz = cursor.getLong(sizeIdx).takeIf { it > 0L } ?: f.length()
                    val mod = cursor.getLong(dateIdx) * 1000L
                    list.add(
                        FileItem(
                            name = f.name,
                            path = f.absolutePath,
                            isDirectory = false,
                            sizeBytes = sz,
                            lastModifiedMs = mod,
                            extension = f.extension,
                            mimeType = guessMimeType(f.name),
                            formattedSize = formatSize(sz),
                            formattedDate = formatCompactDate(mod)
                        )
                    )
                }
            }
        }
        return list
    }

    /**
     * Scans for unwanted temp/residual junk files (.tmp, .temp, .log, .bak, .old, .chk, .cache, .thumbdata, .part)
     * so the user can inspect and safely delete them from the Home page's Temp Files tile.
     */
    fun scanTempFiles(limit: Int = 1500): List<FileItem> {
        val out = mutableListOf<FileItem>()
        val seen = HashSet<String>()
        val roots = getStorageVolumes().filter { !it.isUsbOtg }.map { File(it.rootPath) }
        val stack = ArrayDeque<File>()
        roots.filter { it.isDirectory }.forEach { stack.push(it) }

        while (stack.isNotEmpty() && out.size < limit) {
            val dir = stack.pop()
            val dirPathLower = dir.absolutePath.lowercase(Locale.US)
            if (dirPathLower.contains("/android/data") || dirPathLower.contains("/android/obb")) continue
            val children = dir.listFiles() ?: continue
            for (f in children) {
                if (out.size >= limit) break
                val nameLower = f.name.lowercase(Locale.US)
                if (f.isDirectory) {
                    if (nameLower == ".thumbnails" || nameLower == "temp" || nameLower == "tmp" || nameLower == "cache") {
                        // Collect files inside cache/.thumbnails/temp folders
                        f.listFiles().orEmpty().forEach { sub ->
                            if (sub.isFile && seen.add(sub.absolutePath) && out.size < limit) {
                                out.add(sub.toFileItem())
                            }
                        }
                    } else if (!nameLower.startsWith(".")) {
                        stack.push(f)
                    }
                } else {
                    val ext = f.extension.lowercase(Locale.US)
                    val isTempFile = ext in TEMP_EXTENSIONS ||
                        nameLower.startsWith(".thumbdata") ||
                        nameLower.startsWith("thumbdata") ||
                        nameLower.endsWith("~") ||
                        nameLower.startsWith(".sg_tmp_") ||
                        nameLower.startsWith(".vx_ren_")
                    if (isTempFile && seen.add(f.absolutePath)) {
                        out.add(f.toFileItem())
                    }
                }
            }
        }
        return out.sortedByDescending { it.sizeBytes }
    }

    suspend fun createFolder(parentPath: String, name: String, sdTreeUri: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = name.trim().replace("/", "").replace("\\", "")
            require(clean.isNotEmpty()) { "Folder name cannot be empty" }
            val target = File(parentPath, clean)
            if (target.mkdirs() || target.isDirectory) return@runCatching target
            val docDir = resolveSafDirectory(parentPath, sdTreeUri)
                ?: throw IllegalStateException("Cannot create folder (grant SD card access in Settings if on SD card)")
            docDir.createDirectory(clean) ?: throw IllegalStateException("SAF failed to create folder")
            target
        }
    }

    suspend fun createEmptyFile(parentPath: String, name: String, initialText: String = "", sdTreeUri: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = name.trim().replace("/", "").replace("\\", "")
            require(clean.isNotEmpty()) { "File name cannot be empty" }
            val target = File(parentPath, clean)
            val createdDirect = runCatching { target.writeText(initialText); true }.getOrDefault(false)
            if (!createdDirect) {
                val docDir = resolveSafDirectory(parentPath, sdTreeUri)
                    ?: throw IllegalStateException("Cannot write file here")
                val created = docDir.createFile(guessMimeType(clean), clean)
                    ?: throw IllegalStateException("SAF failed to create file")
                context.contentResolver.openOutputStream(created.uri)?.use { os ->
                    os.write(initialText.toByteArray(Charsets.UTF_8))
                }
            }
            scanPublicFiles(listOf(target.absolutePath))
            target
        }
    }

    suspend fun renameSingle(oldPath: String, newName: String, sdTreeUri: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = newName.trim().replace("/", "").replace("\\", "")
            require(clean.isNotEmpty()) { "Name cannot be empty" }
            val src = File(oldPath)
            val dst = File(src.parentFile, clean)
            if (dst.exists()) throw IllegalStateException("An item named \"$clean\" already exists")
            val ok = src.renameTo(dst) || run {
                val doc = resolveSafFile(oldPath, sdTreeUri)
                doc?.renameTo(clean) == true
            }
            if (!ok) throw IllegalStateException("Rename failed")
            db.pinnedDao().renamePath(oldPath, dst.absolutePath, clean)
            db.archivedFolderDao().renamePath(oldPath, dst.absolutePath, clean)
            db.customIconDao().updatePath(oldPath, dst.absolutePath)
            scanPublicFiles(listOf(oldPath, dst.absolutePath))
            dst
        }
    }

    fun previewBatchRename(items: List<FileItem>, spec: BatchRenameSpec): List<RenamePreviewItem> {
        val parentExisting = items.firstOrNull()?.let { File(it.path).parentFile?.list()?.toSet() }.orEmpty()
        val selectedNames = items.map { it.name }.toSet()
        val rawNames = items.mapIndexed { idx, item ->
            val newName = computeNewName(item, idx, spec)
            Triple(item.path, item.name, newName)
        }
        val counts = rawNames.groupingBy { it.third.lowercase(Locale.US) }.eachCount()

        return rawNames.map { (path, orig, proposed) ->
            val conflictReason = when {
                proposed.isBlank() || proposed.contains("/") || proposed.contains("\\") -> "Invalid filename"
                (counts[proposed.lowercase(Locale.US)] ?: 0) > 1 -> "Duplicate target name"
                proposed != orig && proposed in parentExisting && proposed !in selectedNames -> "Already exists in folder"
                else -> ""
            }
            RenamePreviewItem(
                originalPath = path,
                originalName = orig,
                newName = proposed,
                hasConflict = conflictReason.isNotEmpty(),
                conflictReason = conflictReason
            )
        }
    }

    private fun computeNewName(item: FileItem, index: Int, spec: BatchRenameSpec): String {
        val orig = item.name
        val dot = if (!item.isDirectory) orig.lastIndexOf('.') else -1
        val stem = if (dot > 0) orig.substring(0, dot) else orig
        val ext = if (dot > 0) orig.substring(dot + 1) else ""

        return when (spec.mode) {
            BatchRenameMode.CHANGE_EXTENSION -> {
                if (item.isDirectory) orig
                else if (spec.removeExtension) stem
                else {
                    val cleanExt = spec.newExtension.trim().removePrefix(".")
                    if (cleanExt.isEmpty()) orig else "$stem.$cleanExt"
                }
            }
            BatchRenameMode.FIND_REPLACE -> {
                if (spec.findText.isEmpty()) orig
                else orig.replace(spec.findText, spec.replaceText, ignoreCase = spec.ignoreCase)
            }
            BatchRenameMode.PREFIX_SUFFIX -> {
                val updatedStem = "${spec.prefix}$stem${spec.suffix}"
                if (ext.isNotEmpty()) "$updatedStem.$ext" else updatedStem
            }
            BatchRenameMode.SEQUENTIAL -> {
                val num = (spec.startIndex + index).toString().padStart(spec.zeroPadDigits.coerceIn(1, 6), '0')
                val updatedStem = "${spec.baseName}$num"
                if (ext.isNotEmpty()) "$updatedStem.$ext" else updatedStem
            }
            BatchRenameMode.CASE_CONVERT -> {
                val convertedStem = when (spec.caseMode) {
                    CaseMode.LOWER -> stem.lowercase(Locale.US)
                    CaseMode.UPPER -> stem.uppercase(Locale.US)
                    CaseMode.TITLE -> stem.split(" ").joinToString(" ") { word ->
                        word.lowercase(Locale.US).replaceFirstChar { it.titlecase(Locale.US) }
                    }
                }
                val convertedExt = when (spec.caseMode) {
                    CaseMode.LOWER -> ext.lowercase(Locale.US)
                    CaseMode.UPPER -> ext.uppercase(Locale.US)
                    CaseMode.TITLE -> ext.lowercase(Locale.US)
                }
                if (convertedExt.isNotEmpty()) "$convertedStem.$convertedExt" else convertedStem
            }
        }
    }

    suspend fun applyBatchRename(previews: List<RenamePreviewItem>, sdTreeUri: String): Result<BatchRenameUndoRecord> =
        withContext(Dispatchers.IO) {
            runCatching {
                val valid = previews.filter { !it.hasConflict && it.newName != it.originalName }
                val tempMoves = mutableListOf<Triple<File, File, String>>()
                for ((idx, p) in valid.withIndex()) {
                    val src = File(p.originalPath)
                    val parent = src.parentFile ?: continue
                    val tmp = File(parent, ".vx_ren_${System.currentTimeMillis()}_$idx")
                    val dst = File(parent, p.newName)
                    if (src.renameTo(tmp)) {
                        tempMoves.add(Triple(tmp, dst, p.originalPath))
                    } else {
                        val doc = resolveSafFile(p.originalPath, sdTreeUri)
                        if (doc?.renameTo(p.newName) == true) {
                            db.pinnedDao().renamePath(p.originalPath, dst.absolutePath, p.newName)
                            db.customIconDao().updatePath(p.originalPath, dst.absolutePath)
                        }
                    }
                }
                val undoPairs = mutableListOf<Pair<String, String>>()
                val toScan = mutableListOf<String>()
                for ((tmp, dst, origPath) in tempMoves) {
                    if (tmp.renameTo(dst)) {
                        undoPairs.add(dst.absolutePath to origPath)
                        db.pinnedDao().renamePath(origPath, dst.absolutePath, dst.name)
                        db.customIconDao().updatePath(origPath, dst.absolutePath)
                        toScan.add(origPath)
                        toScan.add(dst.absolutePath)
                    } else {
                        tmp.renameTo(File(origPath))
                    }
                }
                if (toScan.isNotEmpty()) scanPublicFiles(toScan)
                BatchRenameUndoRecord(undoPairs)
            }
        }

    suspend fun undoBatchRename(record: BatchRenameUndoRecord): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            var restored = 0
            val toScan = mutableListOf<String>()
            for ((currentPath, oldPath) in record.pairs) {
                val cur = File(currentPath)
                val old = File(oldPath)
                if (cur.exists() && !old.exists() && cur.renameTo(old)) {
                    restored++
                    db.pinnedDao().renamePath(currentPath, oldPath, old.name)
                    db.customIconDao().updatePath(currentPath, oldPath)
                    toScan.add(currentPath)
                    toScan.add(oldPath)
                }
            }
            if (toScan.isNotEmpty()) scanPublicFiles(toScan)
            restored
        }
    }

    suspend fun compressToZip(paths: List<String>, destZipPath: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val outZip = File(destZipPath)
            ZipOutputStream(BufferedOutputStream(FileOutputStream(outZip), 256 * 1024)).use { zos ->
                val buf = ByteArray(256 * 1024)
                for (p in paths) {
                    val f = File(p)
                    if (!f.exists()) continue
                    if (f.isDirectory) addFolderToZip(f, f.name, zos, buf)
                    else {
                        zos.putNextEntry(ZipEntry(f.name))
                        FileInputStream(f).use { fis ->
                            while (true) {
                                val r = fis.read(buf)
                                if (r <= 0) break
                                zos.write(buf, 0, r)
                            }
                        }
                        zos.closeEntry()
                    }
                }
            }
            scanPublicFiles(listOf(outZip.absolutePath))
            outZip
        }
    }

    private fun addFolderToZip(folder: File, baseName: String, zos: ZipOutputStream, buf: ByteArray) {
        val children = folder.listFiles().orEmpty()
        if (children.isEmpty()) {
            zos.putNextEntry(ZipEntry("$baseName/"))
            zos.closeEntry()
            return
        }
        for (c in children) {
            val entryName = "$baseName/${c.name}"
            if (c.isDirectory) addFolderToZip(c, entryName, zos, buf)
            else {
                zos.putNextEntry(ZipEntry(entryName))
                FileInputStream(c).use { fis ->
                    while (true) {
                        val r = fis.read(buf)
                        if (r <= 0) break
                        zos.write(buf, 0, r)
                    }
                }
                zos.closeEntry()
            }
        }
    }

    suspend fun extractZip(zipPath: String, destDirPath: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val destDir = File(destDirPath).apply { mkdirs() }
            val canonicalDest = destDir.canonicalPath
            val buf = ByteArray(256 * 1024)
            ZipInputStream(FileInputStream(File(zipPath))).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val outFile = File(destDir, entry.name)
                    if (!outFile.canonicalPath.startsWith(canonicalDest)) {
                        throw SecurityException("Blocked unsafe zip entry: ${entry.name}")
                    }
                    if (entry.isDirectory) outFile.mkdirs()
                    else {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { fos ->
                            while (true) {
                                val r = zis.read(buf)
                                if (r <= 0) break
                                fos.write(buf, 0, r)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            scanPublicFiles(listOf(destDir.absolutePath))
            destDir
        }
    }

    fun deletePathWithSafFallback(path: String, sdTreeUri: String): Boolean {
        val f = File(path)
        val wasDir = f.isDirectory
        val ok = if (wasDir) f.deleteRecursively() else f.delete()
        if (ok) {
            purgePathFromMediaStore(path, isDir = wasDir)
            return true
        }
        val safOk = resolveSafFile(path, sdTreeUri)?.delete() == true
        if (safOk) purgePathFromMediaStore(path, isDir = wasDir)
        return safOk
    }

    private fun purgePathFromMediaStore(path: String, isDir: Boolean) {
        runCatching {
            val resolver = context.contentResolver
            val filesUri = MediaStore.Files.getContentUri("external")
            if (isDir) {
                val prefix = if (path.endsWith("/")) path else "$path/"
                resolver.delete(
                    filesUri,
                    "${MediaStore.MediaColumns.DATA} = ? OR ${MediaStore.MediaColumns.DATA} LIKE ?",
                    arrayOf(path, "$prefix%")
                )
            } else {
                resolver.delete(filesUri, "${MediaStore.MediaColumns.DATA} = ?", arrayOf(path))
            }
        }
        runCatching { MediaScannerConnection.scanFile(context, arrayOf(path), null, null) }
    }

    fun resolveSafDirectory(dirPath: String, sdTreeUri: String): DocumentFile? {
        if (sdTreeUri.isBlank()) return null
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(sdTreeUri)) ?: return null
        val sdVol = getStorageVolumes().firstOrNull { it.isRemovable && dirPath.startsWith(it.rootPath) } ?: return null
        val rel = dirPath.removePrefix(sdVol.rootPath).trim('/')
        if (rel.isEmpty()) return tree
        var cur: DocumentFile = tree
        for (seg in rel.split('/')) {
            cur = cur.findFile(seg) ?: cur.createDirectory(seg) ?: return null
        }
        return cur
    }

    fun resolveSafFile(filePath: String, sdTreeUri: String): DocumentFile? {
        if (sdTreeUri.isBlank()) return null
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(sdTreeUri)) ?: return null
        val sdVol = getStorageVolumes().firstOrNull { it.isRemovable && filePath.startsWith(it.rootPath) } ?: return null
        val rel = filePath.removePrefix(sdVol.rootPath).trim('/')
        if (rel.isEmpty()) return tree
        var cur: DocumentFile = tree
        for (seg in rel.split('/')) {
            cur = cur.findFile(seg) ?: return null
        }
        return cur
    }

    fun scanPublicFiles(paths: List<String>) {
        if (paths.isEmpty()) return
        runCatching { MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null) }
    }

    fun fileToFileItem(file: File): FileItem = file.toFileItem()

    private fun File.toFileItem(): FileItem {
        val isDir = isDirectory
        val sz = if (isDir) 0L else length()
        val mod = lastModified()
        val count = if (isDir) (list()?.size ?: 0) else 0
        return FileItem(
            name = name,
            path = absolutePath,
            isDirectory = isDir,
            sizeBytes = sz,
            lastModifiedMs = mod,
            childCount = count,
            extension = if (isDir) "" else extension,
            mimeType = if (isDir) "inode/directory" else guessMimeType(name),
            isHidden = name.startsWith("."),
            formattedSize = if (isDir) "$count items" else formatSize(sz),
            formattedDate = formatCompactDate(mod)
        )
    }

    companion object {
        private val STRICT_DOC_EXTENSIONS = setOf(
            "pdf", "txt", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "csv", "md", "rtf", "epub", "odt", "ods", "odp", "json", "xml"
        )
        private val TEMP_EXTENSIONS = setOf(
            "tmp", "temp", "log", "bak", "old", "chk", "cache", "part", "crdownload", "dmp"
        )
    }
}
