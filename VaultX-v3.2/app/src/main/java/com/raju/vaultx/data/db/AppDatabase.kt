package com.raju.vaultx.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        PinnedItemEntity::class,
        ArchivedFolderEntity::class,
        CustomIconEntity::class,
        VaultItemEntity::class,
        FolderSortEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun pinnedDao(): PinnedDao
    abstract fun archivedFolderDao(): ArchivedFolderDao
    abstract fun customIconDao(): CustomIconDao
    abstract fun vaultDao(): VaultDao
    abstract fun folderSortDao(): FolderSortDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "vaultx.db"
                ).fallbackToDestructiveMigration(true).build().also { INSTANCE = it }
            }
        }
    }
}
