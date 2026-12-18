package com.example.core.common

import android.content.Context
import com.example.core.storage.WorkspaceStorage
import com.example.database.MysqlClient
import com.example.database.OpenHostDatabase
import com.example.database.SiteEntity
import com.example.database.SqliteManager
import com.example.filedrop.FileDropHandler
import com.example.inspector.RequestInspectorStore
import com.example.runtime.php.PhpRuntimeManager
import com.example.server.http.SiteServerManager
import com.example.transfer.FileTransferHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Simple constructor-injected application container (zero heavy DI frameworks).
 */
class AppContainer(context: Context) {

    val appContext: Context = context.applicationContext
    private val initScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val storage = WorkspaceStorage(appContext)
    val database = OpenHostDatabase.getInstance(appContext)
    val sqliteManager = SqliteManager(storage.databasesDir)
    val mysqlClient = MysqlClient()
    val phpRuntime = PhpRuntimeManager(appContext, storage.runtimeDir)
    val requestInspector = RequestInspectorStore(database.requestLogDao())

    @Volatile
    var transferDir: File = storage.transferDir

    @Volatile
    var transferPinHashPair: Pair<String?, String?> = null to null

    @Volatile
    var transferExpiryEpochMs: Long = 0L

    @Volatile
    var dropDir: File = storage.fileDropDir

    val fileTransferHandler = FileTransferHandler(
        sharedDirProvider = { transferDir },
        pinHashProvider = { transferPinHashPair },
        expiryEpochProvider = { transferExpiryEpochMs }
    )

    val fileDropHandler = FileDropHandler(
        dropDirProvider = { dropDir },
        fileDropDao = database.fileDropDao()
    )

    val siteServerManager = SiteServerManager(
        phpRuntime = phpRuntime,
        transferHandler = fileTransferHandler,
        dropHandler = fileDropHandler,
        inspector = requestInspector
    )

    init {
        initScope.launch {
            runCatching {
                storage.ensureDefaultContent()
                if (database.siteDao().countSites() == 0) {
                    database.siteDao().insertSite(
                        SiteEntity(
                            name = "Default Site",
                            port = 8080,
                            rootPath = storage.defaultSiteDir.canonicalPath,
                            bindLan = false,
                            directoryListing = true,
                            corsEnabled = true,
                            gzipEnabled = true,
                            liveReload = true,
                            isActive = true
                        )
                    )
                }
                val defaultDb = File(storage.databasesDir, "openhost_demo.sqlite")
                if (!defaultDb.exists()) {
                    sqliteManager.createDatabase("openhost_demo.sqlite").onSuccess {
                        sqliteManager.seedSampleGuestbook(it)
                    }
                }
                val pinHash = database.appSettingsDao().get("transfer_pin_hash")
                val pinSalt = database.appSettingsDao().get("transfer_pin_salt")
                transferPinHashPair = pinHash to pinSalt
                transferExpiryEpochMs = database.appSettingsDao().get("transfer_expiry")?.toLongOrNull() ?: 0L
            }.onFailure { err ->
                android.util.Log.w("OpenHostApp", "Deferred startup initialization warning", err)
            }
        }
    }
}
