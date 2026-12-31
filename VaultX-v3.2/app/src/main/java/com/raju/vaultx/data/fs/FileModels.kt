package com.raju.vaultx.data.fs

import androidx.compose.runtime.Immutable
import com.raju.vaultx.data.prefs.SortField
import com.raju.vaultx.data.prefs.ViewLayoutMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DATE_FMT_THREAD_LOCAL = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("MMM d, yyyy", Locale.US)
}

@Immutable
data class StorageVolumeInfo(
    val id: String,
    val label: String,
    val rootPath: String,
    val isRemovable: Boolean,
    val isUsbOtg: Boolean = false,
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long
) {
    val usedPercent: Int
        get() = if (totalBytes > 0L) ((usedBytes.toDouble() / totalBytes.toDouble()) * 100.0).toInt().coerceIn(0, 100) else 0
}

@Immutable
data class FileItem(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val childCount: Int = 0,
    val extension: String = "",
    val mimeType: String = "application/octet-stream",
    val isHidden: Boolean = false,
    val formattedSize: String = "",
    val formattedDate: String = "",
    val vaultId: String? = null,
    val vaultBlobPath: String? = null,
    val isVaultEncrypted: Boolean = false
) {
    val isImage: Boolean get() = mimeType.startsWith("image/")
    val isVideo: Boolean get() = mimeType.startsWith("video/")
    val isAudio: Boolean get() = mimeType.startsWith("audio/")
    val isPdf: Boolean get() = extension.equals("pdf", ignoreCase = true) || mimeType == "application/pdf"
    val isApk: Boolean get() = extension.equals("apk", ignoreCase = true)
    val isArchive: Boolean get() = extension.lowercase(Locale.US) in setOf("zip", "rar", "7z", "tar", "gz")
    val isTextEditable: Boolean
        get() = !isDirectory && (
            mimeType.startsWith("text/") ||
                extension.lowercase(Locale.US) in setOf(
                    "txt", "md", "json", "xml", "csv", "log", "py", "kt", "java",
                    "js", "ts", "html", "htm", "css", "yml", "yaml", "ini", "conf",
                    "sh", "bat", "sql", "gradle", "properties", "c", "cpp", "h"
                )
            )
}

@Immutable
data class CategoryFolderGroup(
    val folderPath: String,
    val folderName: String,
    val itemCount: Int,
    val totalBytes: Long,
    val formattedTotal: String,
    val latestModifiedMs: Long,
    val formattedDate: String,
    val coverItem: FileItem?
)

@Immutable
data class AnalyzerEntry(
    val item: FileItem,
    val totalSizeBytes: Long,
    val directFilesBytes: Long,
    val subfolderBytes: Long,
    val recursiveFileCount: Int,
    val percentOfStorage: Float,
    val ratioInCurrentDir: Float,
    val formattedTotal: String,
    val formattedPercent: String
)

@Immutable
data class CategoryStats(
    val key: String,
    val totalBytes: Long = 0L,
    val itemCount: Int = 0,
    val loaded: Boolean = false
)

enum class MediaCategoryFilter(val label: String) {
    ALL("All"),
    IMAGES("Images"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCUMENTS("Docs"),
    APKS("APKs"),
    ARCHIVES("Archives")
}

@Immutable
data class SearchFilter(
    val query: String = "",
    val globalRecursive: Boolean = false,
    val category: MediaCategoryFilter = MediaCategoryFilter.ALL,
    val extensionFilter: String = "",
    val minSizeMb: Long = 0L,
    val daysBack: Int = 0
)

@Immutable
data class SortConfig(
    val field: SortField = SortField.NAME,
    val ascending: Boolean = true,
    val foldersFirst: Boolean = true,
    val viewMode: ViewLayoutMode = ViewLayoutMode.DETAILED_LIST
)

enum class BatchRenameMode(val label: String) {
    CHANGE_EXTENSION("Change Extension"),
    FIND_REPLACE("Find & Replace"),
    PREFIX_SUFFIX("Prefix / Suffix"),
    SEQUENTIAL("Sequential Numbering"),
    CASE_CONVERT("Case Conversion")
}

enum class CaseMode(val label: String) {
    LOWER("lowercase"),
    UPPER("UPPERCASE"),
    TITLE("Title Case")
}

@Immutable
data class BatchRenameSpec(
    val mode: BatchRenameMode = BatchRenameMode.CHANGE_EXTENSION,
    val newExtension: String = "",
    val removeExtension: Boolean = false,
    val findText: String = "",
    val replaceText: String = "",
    val ignoreCase: Boolean = true,
    val prefix: String = "",
    val suffix: String = "",
    val baseName: String = "File_",
    val startIndex: Int = 1,
    val zeroPadDigits: Int = 3,
    val caseMode: CaseMode = CaseMode.LOWER
)

@Immutable
data class RenamePreviewItem(
    val originalPath: String,
    val originalName: String,
    val newName: String,
    val hasConflict: Boolean,
    val conflictReason: String = ""
)

@Immutable
data class BatchRenameUndoRecord(
    val pairs: List<Pair<String, String>>
)

fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val gb = 1024.0 * 1024.0 * 1024.0
    val mb = 1024.0 * 1024.0
    val kb = 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.1f KB", bytes / kb)
        else -> "$bytes B"
    }
}

/** Compact space string that NEVER clips inside 3-column dashboard cards (e.g. "43.0/48.4 GB") */
fun formatCompactRatioGb(usedBytes: Long, totalBytes: Long): String {
    val gb = 1024.0 * 1024.0 * 1024.0
    return if (totalBytes >= gb) {
        String.format(Locale.US, "%.1f / %.1f GB", usedBytes / gb, totalBytes / gb)
    } else {
        "${formatSize(usedBytes)} / ${formatSize(totalBytes)}"
    }
}

fun formatCompactDate(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return DATE_FMT_THREAD_LOCAL.get()?.format(Date(epochMs)) ?: ""
}

fun guessMimeType(name: String): String {
    val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
    return when (ext) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "bmp" -> "image/bmp"
        "heic", "heif" -> "image/heic"
        "svg" -> "image/svg+xml"
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "avi" -> "video/x-msvideo"
        "3gp" -> "video/3gpp"
        "mov" -> "video/quicktime"
        "ts" -> "video/mp2t"
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "wav" -> "audio/wav"
        "ogg", "opus" -> "audio/ogg"
        "flac" -> "audio/flac"
        "pdf" -> "application/pdf"
        "doc", "docx" -> "application/msword"
        "xls", "xlsx" -> "application/vnd.ms-excel"
        "ppt", "pptx" -> "application/vnd.ms-powerpoint"
        "txt", "log", "md", "csv", "ini", "conf" -> "text/plain"
        "json" -> "application/json"
        "xml" -> "application/xml"
        "html", "htm" -> "text/html"
        "apk" -> "application/vnd.android.package-archive"
        "zip" -> "application/zip"
        "rar" -> "application/vnd.rar"
        "7z" -> "application/x-7z-compressed"
        "tar", "gz" -> "application/gzip"
        else -> "application/octet-stream"
    }
}
