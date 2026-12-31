package com.raju.vaultx.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PinnedDao {
    @Query("SELECT * FROM pinned_items ORDER BY sortOrder ASC, pinnedAtMs DESC")
    fun observeAll(): Flow<List<PinnedItemEntity>>

    @Query("SELECT * FROM pinned_items WHERE path = :path LIMIT 1")
    suspend fun getByPath(path: String): PinnedItemEntity?

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM pinned_items")
    suspend fun nextSortOrder(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: PinnedItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<PinnedItemEntity>)

    @Query("DELETE FROM pinned_items WHERE path = :path")
    suspend fun deleteByPath(path: String)

    @Query("UPDATE pinned_items SET path = :newPath, displayName = :newName WHERE path = :oldPath")
    suspend fun renamePath(oldPath: String, newPath: String, newName: String)
}

@Dao
interface ArchivedFolderDao {
    @Query("SELECT * FROM archived_folders ORDER BY archivedAtMs DESC")
    fun observeAll(): Flow<List<ArchivedFolderEntity>>

    @Query("SELECT path FROM archived_folders")
    suspend fun getAllPaths(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: ArchivedFolderEntity)

    @Query("DELETE FROM archived_folders WHERE path = :path")
    suspend fun deleteByPath(path: String)

    @Query("UPDATE archived_folders SET path = :newPath, displayName = :newName WHERE path = :oldPath")
    suspend fun renamePath(oldPath: String, newPath: String, newName: String)
}

@Dao
interface CustomIconDao {
    @Query("SELECT * FROM custom_icons")
    fun observeAll(): Flow<List<CustomIconEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: CustomIconEntity)

    @Query("DELETE FROM custom_icons WHERE path = :path")
    suspend fun deleteByPath(path: String)

    @Query("UPDATE custom_icons SET path = :newPath WHERE path = :oldPath")
    suspend fun updatePath(oldPath: String, newPath: String)
}

@Dao
interface VaultDao {
    @Query("SELECT * FROM vault_items WHERE virtualParentPath = :parentPath ORDER BY isDirectory DESC, originalName COLLATE NOCASE ASC")
    fun observeByParent(parentPath: String): Flow<List<VaultItemEntity>>

    @Query("SELECT * FROM vault_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): VaultItemEntity?

    @Query("SELECT * FROM vault_items WHERE virtualParentPath = :parentPath")
    suspend fun listByParent(parentPath: String): List<VaultItemEntity>

    @Query("SELECT * FROM vault_items WHERE virtualParentPath = :prefix OR virtualParentPath LIKE :likePrefix")
    suspend fun listSubtree(prefix: String, likePrefix: String): List<VaultItemEntity>

    @Query("SELECT * FROM vault_items WHERE originalName LIKE :query ORDER BY isDirectory DESC, originalName COLLATE NOCASE ASC")
    suspend fun searchByName(query: String): List<VaultItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: VaultItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<VaultItemEntity>)

    @Query("DELETE FROM vault_items WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("UPDATE vault_items SET originalName = :newName, extension = :newExt WHERE id = :id")
    suspend fun rename(id: String, newName: String, newExt: String)

    @Query("UPDATE vault_items SET virtualParentPath = :newParent WHERE id = :id")
    suspend fun moveParent(id: String, newParent: String)

    @Query("UPDATE vault_items SET sizeBytes = :sizeBytes WHERE id = :id")
    suspend fun updateSize(id: String, sizeBytes: Long)
}

@Dao
interface FolderSortDao {
    @Query("SELECT * FROM folder_sort_prefs WHERE folderPath = :folderPath LIMIT 1")
    suspend fun getForFolder(folderPath: String): FolderSortEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FolderSortEntity)

    @Query("DELETE FROM folder_sort_prefs WHERE folderPath = :folderPath")
    suspend fun deleteForFolder(folderPath: String)
}
