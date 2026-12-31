package com.raju.vaultx.service.transfer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow

enum class TransferOpType(val label: String) {
    COPY("Copying"),
    MOVE("Moving"),
    DELETE("Deleting"),
    EXTRACT("Extracting")
}

enum class ConflictAction { OVERWRITE, AUTO_RENAME, SKIP }

data class ConflictPrompt(
    val sourceName: String,
    val destPath: String,
    val deferred: CompletableDeferred<Pair<ConflictAction, Boolean>>
)

data class TransferRequest(
    val opType: TransferOpType,
    val sourcePaths: List<String>,
    val destDirPath: String,
    val sdTreeUri: String = ""
)

data class TransferProgressState(
    val active: Boolean = false,
    val paused: Boolean = false,
    val opType: TransferOpType = TransferOpType.COPY,
    val currentFileName: String = "",
    val filesDone: Int = 0,
    val filesTotal: Int = 0,
    val bytesDone: Long = 0L,
    val bytesTotal: Long = 0L,
    val speedMBps: Double = 0.0,
    val etaSeconds: Long = 0L,
    val statusMessage: String = "",
    val activeConflict: ConflictPrompt? = null,
    val finishedVersion: Long = 0L
) {
    val progressFraction: Float
        get() = when {
            bytesTotal > 0L -> (bytesDone.toDouble() / bytesTotal.toDouble()).toFloat().coerceIn(0f, 1f)
            filesTotal > 0 -> (filesDone.toFloat() / filesTotal.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

object TransferStateHolder {
    val state = MutableStateFlow(TransferProgressState())
}
