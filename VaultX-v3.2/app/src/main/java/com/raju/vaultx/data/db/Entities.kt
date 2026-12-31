package com.raju.vaultx.data.db

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.PrimaryKey

@Immutable
@Entity(tableName = "pinned_items")
data class PinnedItemEntity(
    @PrimaryKey val path: String,
    val displayName: String,
    val isDirectory: Boolean,
    val sortOrder: Int = 0,
    val pinnedAtMs: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "archived_folders")
data class ArchivedFolderEntity(
    @PrimaryKey val path: String,
    val displayName: String,
    val parentPath: String,
    val archivedAtMs: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "custom_icons")
data class CustomIconEntity(
    @PrimaryKey val path: String,
    val glyphKey: String,
    val tintArgb: Long
)

@Immutable
@Entity(tableName = "vault_items")
data class VaultItemEntity(
    @PrimaryKey val id: String,
    val blobFileName: String,
    val originalName: String,
    val extension: String,
    val mimeType: String,
    val virtualParentPath: String,
    val isDirectory: Boolean,
    val originalPublicPath: String,
    val sizeBytes: Long,
    val isEncrypted: Boolean,
    val addedAtMs: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "folder_sort_prefs")
data class FolderSortEntity(
    @PrimaryKey val folderPath: String,
    val sortBy: String,
    val ascending: Boolean,
    val foldersFirst: Boolean,
    val viewMode: String
)
