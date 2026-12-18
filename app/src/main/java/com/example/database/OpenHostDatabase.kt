package com.example.database

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "sites")
data class SiteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val port: Int,
    val rootPath: String,
    val safTreeUri: String? = null,
    val bindLan: Boolean = false,
    val spaFallback: Boolean = false,
    val custom404Path: String? = "404.html",
    val directoryListing: Boolean = true,
    val corsEnabled: Boolean = true,
    val gzipEnabled: Boolean = true,
    val cacheControlSeconds: Int = 60,
    val liveReload: Boolean = true,
    val authEnabled: Boolean = false,
    val authUsername: String? = null,
    val authPasswordHash: String? = null,
    val authSalt: String? = null,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "request_logs")
data class RequestLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val siteName: String,
    val method: String,
    val path: String,
    val queryString: String = "",
    val headersJson: String = "{}",
    val bodyPreview: String = "",
    val statusCode: Int,
    val latencyMs: Long,
    val clientIp: String,
    val contentType: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

@Entity(tableName = "file_drop_items")
data class FileDropItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val originalName: String,
    val storedPath: String,
    val mimeType: String,
    val sizeBytes: Long,
    val senderIp: String,
    val receivedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "editor_snapshots")
data class EditorSnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val filePath: String,
    val content: String,
    val encoding: String = "UTF-8",
    val savedAt: Long = System.currentTimeMillis(),
    val note: String = ""
)

@Entity(tableName = "mysql_profiles")
data class MysqlProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val host: String,
    val port: Int = 3306,
    val databaseName: String = "",
    val username: String,
    val useTls: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "app_settings")
data class AppSettingEntity(
    @PrimaryKey val key: String,
    val value: String
)

@Dao
interface SiteDao {
    @Query("SELECT * FROM sites ORDER BY createdAt ASC")
    fun observeSites(): Flow<List<SiteEntity>>

    @Query("SELECT * FROM sites ORDER BY createdAt ASC")
    suspend fun getAllSites(): List<SiteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSite(site: SiteEntity): Long

    @Update
    suspend fun updateSite(site: SiteEntity)

    @Delete
    suspend fun deleteSite(site: SiteEntity)

    @Query("SELECT COUNT(*) FROM sites")
    suspend fun countSites(): Int
}

@Dao
interface RequestLogDao {
    @Query("SELECT * FROM request_logs ORDER BY timestamp DESC")
    fun observeLogs(): Flow<List<RequestLogEntity>>

    @Insert
    suspend fun insert(log: RequestLogEntity)

    @Query("DELETE FROM request_logs")
    suspend fun clearAll()
}

@Dao
interface FileDropDao {
    @Query("SELECT * FROM file_drop_items ORDER BY receivedAt DESC")
    fun observeItems(): Flow<List<FileDropItemEntity>>

    @Insert
    suspend fun insert(item: FileDropItemEntity): Long

    @Delete
    suspend fun delete(item: FileDropItemEntity)

    @Query("DELETE FROM file_drop_items")
    suspend fun clearAll()
}

@Dao
interface EditorSnapshotDao {
    @Query("SELECT * FROM editor_snapshots WHERE filePath = :path ORDER BY savedAt DESC")
    fun observeForFile(path: String): Flow<List<EditorSnapshotEntity>>

    @Insert
    suspend fun insert(snapshot: EditorSnapshotEntity)

    @Query("DELETE FROM editor_snapshots WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface MysqlProfileDao {
    @Query("SELECT * FROM mysql_profiles ORDER BY createdAt DESC")
    fun observeProfiles(): Flow<List<MysqlProfileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: MysqlProfileEntity): Long

    @Delete
    suspend fun delete(profile: MysqlProfileEntity)
}

@Dao
interface AppSettingsDao {
    @Query("SELECT * FROM app_settings")
    fun observeAll(): Flow<List<AppSettingEntity>>

    @Query("SELECT value FROM app_settings WHERE `key` = :key LIMIT 1")
    suspend fun get(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(setting: AppSettingEntity)
}

@Database(
    entities = [
        SiteEntity::class,
        RequestLogEntity::class,
        FileDropItemEntity::class,
        EditorSnapshotEntity::class,
        MysqlProfileEntity::class,
        AppSettingEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class OpenHostDatabase : RoomDatabase() {
    abstract fun siteDao(): SiteDao
    abstract fun requestLogDao(): RequestLogDao
    abstract fun fileDropDao(): FileDropDao
    abstract fun editorSnapshotDao(): EditorSnapshotDao
    abstract fun mysqlProfileDao(): MysqlProfileDao
    abstract fun appSettingsDao(): AppSettingsDao

    companion object {
        @Volatile
        private var INSTANCE: OpenHostDatabase? = null

        fun getInstance(context: Context): OpenHostDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OpenHostDatabase::class.java,
                    "openhost_meta.db"
                ).build().also { INSTANCE = it }
            }
    }
}
