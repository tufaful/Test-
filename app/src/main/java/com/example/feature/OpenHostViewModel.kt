package com.example.feature

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.OpenHostApp
import com.example.core.common.AppLanguage
import com.example.core.common.ThemeMode
import com.example.core.security.SecurityUtils
import com.example.database.AppSettingEntity
import com.example.database.EditorSnapshotEntity
import com.example.database.FileDropItemEntity
import com.example.database.MysqlClient
import com.example.database.MysqlProfileEntity
import com.example.database.RequestLogEntity
import com.example.database.SiteEntity
import com.example.database.SqlQueryResult
import com.example.database.TableColumnInfo
import com.example.inspector.LiveAccessLogEntry
import com.example.runtime.php.PhpExecutionResult
import com.example.runtime.php.PhpRuntimeStatus
import com.example.runtime.php.StarterTemplates
import com.example.server.http.ServerRuntimeState
import com.example.service.OpenHostServerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class DatabaseUiState(
    val databases: List<File> = emptyList(),
    val selectedDb: File? = null,
    val tables: List<String> = emptyList(),
    val selectedTable: String? = null,
    val tableColumns: List<TableColumnInfo> = emptyList(),
    val tableRowCount: Long = 0L,
    val tablePage: Int = 0,
    val pageSize: Int = 50,
    val sqlResult: SqlQueryResult? = null,
    val mysqlTestMessage: String? = null,
    val mysqlTestOk: Boolean = false,
    val mysqlBusy: Boolean = false
)

data class EditorUiState(
    val files: List<File> = emptyList(),
    val selectedFile: File? = null,
    val content: String = "",
    val language: String = "html",
    val encoding: String = "UTF-8",
    val currentPage: Int = 0,
    val totalPages: Int = 1,
    val isLargeFile: Boolean = false,
    val dirty: Boolean = false,
    val phpRunning: Boolean = false,
    val phpResult: PhpExecutionResult? = null,
    val errorMessage: String? = null,
    val reloadNonce: Int = 0
)

class OpenHostViewModel(application: Application) : AndroidViewModel(application) {

    val container = (application as OpenHostApp).container
    private val db = container.database
    private var snapshotCollectorJob: Job? = null

    val serverState: StateFlow<ServerRuntimeState> = container.siteServerManager.state

    val sites: StateFlow<List<SiteEntity>> = db.siteDao().observeSites()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val capturedRequests: StateFlow<List<RequestLogEntity>> = container.requestInspector.capturedRequests
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val fileDropItems: StateFlow<List<FileDropItemEntity>> = db.fileDropDao().observeItems()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mysqlProfiles: StateFlow<List<MysqlProfileEntity>> = db.mysqlProfileDao().observeProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _liveLogs = MutableStateFlow<List<LiveAccessLogEntry>>(emptyList())
    val liveLogs: StateFlow<List<LiveAccessLogEntry>> = _liveLogs.asStateFlow()

    private val _phpStatus = MutableStateFlow<PhpRuntimeStatus>(
        PhpRuntimeStatus.NotBundled(
            searchedPaths = emptyList(),
            deviceAbi = android.os.Build.SUPPORTED_ABIS?.firstOrNull()?.takeIf { it.isNotBlank() } ?: "arm64-v8a"
        )
    )
    val phpStatus: StateFlow<PhpRuntimeStatus> = _phpStatus.asStateFlow()

    private val _language = MutableStateFlow(AppLanguage.ENGLISH)
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _themeMode = MutableStateFlow(ThemeMode.DARK)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _bindLan = MutableStateFlow(false)
    val bindLan: StateFlow<Boolean> = _bindLan.asStateFlow()

    private val _transferPinEnabled = MutableStateFlow(false)
    val transferPinEnabled: StateFlow<Boolean> = _transferPinEnabled.asStateFlow()

    private val _transferExpiryMinutes = MutableStateFlow(0)
    val transferExpiryMinutes: StateFlow<Int> = _transferExpiryMinutes.asStateFlow()

    private val _transferFiles = MutableStateFlow<List<File>>(emptyList())
    val transferFiles: StateFlow<List<File>> = _transferFiles.asStateFlow()

    private val _workspaceBytes = MutableStateFlow(0L)
    val workspaceBytes: StateFlow<Long> = _workspaceBytes.asStateFlow()

    private val _dbState = MutableStateFlow(DatabaseUiState())
    val dbState: StateFlow<DatabaseUiState> = _dbState.asStateFlow()

    private val _editorState = MutableStateFlow(EditorUiState())
    val editorState: StateFlow<EditorUiState> = _editorState.asStateFlow()

    private val _snapshots = MutableStateFlow<List<EditorSnapshotEntity>>(emptyList())
    val snapshots: StateFlow<List<EditorSnapshotEntity>> = _snapshots.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    init {
        viewModelScope.launch {
            container.requestInspector.liveAccessLogs.collect { entry ->
                _liveLogs.value = (listOf(entry) + _liveLogs.value).take(150)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                _phpStatus.value = container.phpRuntime.detectRuntime()
                val lang = db.appSettingsDao().get("language")
                _language.value = AppLanguage.fromCode(lang)
                val theme = db.appSettingsDao().get("theme_mode")
                _themeMode.value = ThemeMode.fromKey(theme)
                _bindLan.value = db.appSettingsDao().get("bind_lan") == "true"
                val hasPin = !db.appSettingsDao().get("transfer_pin_hash").isNullOrBlank()
                _transferPinEnabled.value = hasPin
                val exp = db.appSettingsDao().get("transfer_expiry")?.toLongOrNull() ?: 0L
                _transferExpiryMinutes.value = if (exp > System.currentTimeMillis()) {
                    ((exp - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(1)
                } else 0
                refreshDatabases()
                refreshEditorFiles()
                refreshTransferFiles()
                refreshWorkspaceUsage()
            }.onFailure { err ->
                android.util.Log.w("OpenHostVM", "Startup state load warning", err)
            }
        }
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun showToast(msg: String) {
        _toastMessage.value = msg
    }

    fun clearLiveLogs() {
        _liveLogs.value = emptyList()
    }

    fun refreshWorkspaceUsage() {
        viewModelScope.launch(Dispatchers.IO) {
            val total = runCatching {
                container.storage.rootDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            }.getOrDefault(0L)
            _workspaceBytes.value = total
        }
    }

    // ---- Server Control ----
    fun toggleServer() {
        if (serverState.value.isRunning) {
            OpenHostServerService.stop(getApplication())
        } else {
            OpenHostServerService.start(getApplication(), _bindLan.value)
        }
    }

    fun toggleSingleSite(site: SiteEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val running = serverState.value.runningSitePorts.containsKey(site.id)
            if (running) {
                container.siteServerManager.stopSingleSite(site.id)
                showToast("Stopped ${site.name}")
            } else {
                container.siteServerManager.startSingleSite(site, _bindLan.value)
                    .onSuccess { showToast("Started ${site.name} on :${site.port}") }
                    .onFailure { showToast(it.message ?: "Failed to start ${site.name}") }
            }
        }
    }

    fun setBindLan(enabled: Boolean) {
        _bindLan.value = enabled
        viewModelScope.launch(Dispatchers.IO) {
            db.appSettingsDao().put(AppSettingEntity("bind_lan", enabled.toString()))
        }
        if (serverState.value.isRunning) {
            OpenHostServerService.start(getApplication(), enabled)
        }
    }

    // ---- Sites CRUD ----
    fun saveSite(
        existing: SiteEntity?,
        name: String,
        port: Int,
        spaFallback: Boolean,
        dirListing: Boolean,
        corsEnabled: Boolean,
        gzipEnabled: Boolean,
        liveReload: Boolean,
        custom404Path: String,
        cacheControlSeconds: Int,
        bindLanSite: Boolean,
        isActive: Boolean,
        authEnabled: Boolean,
        authUsername: String,
        authPasswordPlain: String,
        safUri: Uri?
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = existing?.let { File(it.rootPath) } ?: container.storage.siteDirectoryFor(name)
            if (safUri != null) {
                val count = container.storage.copySafTreeToDir(safUri, dir)
                showToast("Imported $count file(s) into ${dir.name}")
            } else if (!File(dir, "index.html").exists() && !File(dir, "index.php").exists()) {
                File(dir, "index.html").writeText(
                    "<!DOCTYPE html><html><head><meta charset='UTF-8'><title>${SecurityUtils.escapeHtml(name)}</title></head><body><h1>${SecurityUtils.escapeHtml(name)}</h1><p>Hosted on OpenHost.</p></body></html>"
                )
            }
            val (hash, salt) = when {
                !authEnabled -> null to null
                authPasswordPlain.isNotBlank() -> {
                    val h = SecurityUtils.hashSecret(authPasswordPlain)
                    h.hashBase64 to h.saltBase64
                }
                else -> existing?.authPasswordHash to existing?.authSalt
            }
            val safe404 = custom404Path.trim().trimStart('/').ifBlank { null }
            val entity = SiteEntity(
                id = existing?.id ?: 0,
                name = name.trim(),
                port = port.coerceIn(1024, 65535),
                rootPath = dir.canonicalPath,
                safTreeUri = safUri?.toString() ?: existing?.safTreeUri,
                bindLan = bindLanSite,
                spaFallback = spaFallback,
                custom404Path = safe404,
                directoryListing = dirListing,
                corsEnabled = corsEnabled,
                gzipEnabled = gzipEnabled,
                cacheControlSeconds = cacheControlSeconds.coerceIn(0, 604800),
                liveReload = liveReload,
                authEnabled = authEnabled,
                authUsername = if (authEnabled) authUsername.trim() else null,
                authPasswordHash = hash,
                authSalt = salt,
                isActive = isActive
            )
            if (existing == null) db.siteDao().insertSite(entity) else db.siteDao().updateSite(entity)
            refreshEditorFiles()
            refreshWorkspaceUsage()
            if (serverState.value.isRunning) {
                container.siteServerManager.startSites(db.siteDao().getAllSites(), _bindLan.value)
            }
        }
    }

    fun deleteSite(site: SiteEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            container.siteServerManager.stopSingleSite(site.id)
            db.siteDao().deleteSite(site)
            if (serverState.value.isRunning) {
                container.siteServerManager.startSites(db.siteDao().getAllSites(), _bindLan.value)
            }
        }
    }

    // ---- Wi-Fi File Transfer ----
    fun toggleTransfer(port: Int = 8085) {
        viewModelScope.launch(Dispatchers.IO) {
            if (serverState.value.transferRunning) {
                container.siteServerManager.stopTransfer()
            } else {
                container.siteServerManager.startTransfer(port.coerceIn(1024, 65535), bindLan = true)
                    .onSuccess { refreshTransferFiles() }
                    .onFailure { showToast(it.message ?: "Failed to start transfer") }
            }
        }
    }

    fun refreshTransferFiles() {
        viewModelScope.launch(Dispatchers.IO) {
            _transferFiles.value = container.fileTransferHandler.listSharedFiles()
        }
    }

    fun deleteTransferFile(file: File) {
        viewModelScope.launch(Dispatchers.IO) {
            if (runCatching { file.delete() }.getOrDefault(false)) {
                showToast("Deleted ${file.name}")
                refreshTransferFiles()
                refreshWorkspaceUsage()
            }
        }
    }

    fun saveTransferPin(pin: String) {
        viewModelScope.launch(Dispatchers.IO) {
            if (pin.isBlank()) {
                db.appSettingsDao().put(AppSettingEntity("transfer_pin_hash", ""))
                db.appSettingsDao().put(AppSettingEntity("transfer_pin_salt", ""))
                container.transferPinHashPair = null to null
                _transferPinEnabled.value = false
                showToast("Transfer PIN removed")
            } else {
                val hashed = SecurityUtils.hashSecret(pin.trim())
                db.appSettingsDao().put(AppSettingEntity("transfer_pin_hash", hashed.hashBase64))
                db.appSettingsDao().put(AppSettingEntity("transfer_pin_salt", hashed.saltBase64))
                container.transferPinHashPair = hashed.hashBase64 to hashed.saltBase64
                _transferPinEnabled.value = true
                showToast("Transfer PIN protected")
            }
        }
    }

    fun setTransferExpiryMinutes(minutes: Int) {
        val epoch = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        container.transferExpiryEpochMs = epoch
        _transferExpiryMinutes.value = minutes
        viewModelScope.launch(Dispatchers.IO) {
            db.appSettingsDao().put(AppSettingEntity("transfer_expiry", epoch.toString()))
        }
    }

    fun importTransferFolder(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val n = container.storage.copySafTreeToDir(uri, container.transferDir)
            refreshTransferFiles()
            refreshWorkspaceUsage()
            showToast("Imported $n file(s) to Wi-Fi Transfer")
        }
    }

    // ---- File Drop ----
    fun toggleFileDrop(port: Int = 8086) {
        viewModelScope.launch(Dispatchers.IO) {
            if (serverState.value.dropRunning) {
                container.siteServerManager.stopFileDrop()
            } else {
                container.siteServerManager.startFileDrop(port.coerceIn(1024, 65535), bindLan = true)
                    .onFailure { showToast(it.message ?: "Failed to start File Drop") }
            }
        }
    }

    fun deleteDropItem(item: FileDropItemEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { File(item.storedPath).delete() }
            db.fileDropDao().delete(item)
            refreshWorkspaceUsage()
        }
    }

    fun clearAllDropItems() {
        viewModelScope.launch(Dispatchers.IO) {
            fileDropItems.value.forEach { item ->
                runCatching { File(item.storedPath).delete() }
            }
            db.fileDropDao().clearAll()
            refreshWorkspaceUsage()
            showToast("File Drop inbox cleared")
        }
    }

    fun exportFileToUri(source: File, destUri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val resolver = getApplication<Application>().contentResolver
                resolver.openOutputStream(destUri)?.use { out ->
                    source.inputStream().use { input -> input.copyTo(out) }
                } ?: error("Could not open destination stream")
            }.onSuccess {
                showToast("Saved ${source.name}")
            }.onFailure {
                showToast("Save failed: ${it.message}")
            }
        }
    }

    // ---- Starter Projects ----
    fun installStarter(template: StarterTemplates.Template) {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = File(container.storage.sitesDir, template.folderName)
            val entry = StarterTemplates.install(template, dir)
            val existing = db.siteDao().getAllSites().firstOrNull { it.name == template.title }
            if (existing == null) {
                val port = if (template == StarterTemplates.Template.JSON_REST_API) 8081 else 8082
                db.siteDao().insertSite(
                    SiteEntity(
                        name = template.title,
                        port = port,
                        rootPath = dir.canonicalPath,
                        isActive = true
                    )
                )
            }
            refreshEditorFiles()
            openEditorFile(entry)
            refreshWorkspaceUsage()
            showToast("${template.title} installed")
        }
    }

    // ---- Code Editor ----
    fun refreshEditorFiles() {
        viewModelScope.launch(Dispatchers.IO) {
            val files = container.storage.listFilesRecursive(container.storage.sitesDir)
            val current = _editorState.value.selectedFile
            _editorState.value = _editorState.value.copy(files = files)
            if (current == null && files.isNotEmpty()) {
                openEditorFile(files.first())
            }
        }
    }

    fun openEditorFile(file: File, page: Int = 0, encoding: String = _editorState.value.encoding) {
        snapshotCollectorJob?.cancel()
        viewModelScope.launch(Dispatchers.IO) {
            val isLarge = file.length() > 262_144L
            val result = runCatching {
                if (isLarge) {
                    container.storage.readFilePage(file, page, 65_536, encoding)
                } else {
                    val charset = runCatching { charset(encoding) }.getOrDefault(Charsets.UTF_8)
                    file.readText(charset) to 1
                }
            }
            val (text, totalPages) = result.getOrElse { "" to 1 }
            val errMsg = result.exceptionOrNull()?.let { "Failed to read ${file.name}: ${it.message}" }
            val lang = file.extension.lowercase().ifBlank { "txt" }
            _editorState.value = _editorState.value.copy(
                selectedFile = file,
                content = text,
                language = lang,
                encoding = encoding,
                currentPage = page,
                totalPages = totalPages,
                isLargeFile = isLarge,
                dirty = false,
                errorMessage = errMsg,
                reloadNonce = _editorState.value.reloadNonce + 1
            )
            snapshotCollectorJob = viewModelScope.launch {
                db.editorSnapshotDao().observeForFile(file.canonicalPath).collect { snaps ->
                    _snapshots.value = snaps
                }
            }
        }
    }

    fun onEditorContentChanged(newContent: String) {
        if (_editorState.value.isLargeFile) return
        _editorState.value = _editorState.value.copy(content = newContent, dirty = true)
    }

    fun saveEditorFile(note: String = "Manual save") {
        val st = _editorState.value
        val file = st.selectedFile ?: return
        if (st.isLargeFile) {
            showToast("Large files open in read-only paged mode.")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val charset = runCatching { charset(st.encoding) }.getOrDefault(Charsets.UTF_8)
                file.writeText(st.content, charset)
                db.editorSnapshotDao().insert(
                    EditorSnapshotEntity(
                        filePath = file.canonicalPath,
                        content = st.content,
                        encoding = st.encoding,
                        note = note
                    )
                )
            }.onSuccess {
                container.siteServerManager.notifyFilesChanged()
                _editorState.value = _editorState.value.copy(dirty = false, errorMessage = null)
                refreshWorkspaceUsage()
                showToast("Saved ${file.name}")
            }.onFailure { err ->
                _editorState.value = _editorState.value.copy(errorMessage = err.message)
                showToast("Save failed: ${err.message}")
            }
        }
    }

    fun createEditorFile(filename: String, targetDir: File = container.storage.defaultSiteDir) {
        val clean = SecurityUtils.sanitizeFilename(filename)
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                targetDir.mkdirs()
                val file = File(targetDir, clean)
                if (!file.exists()) file.writeText("")
                file
            }.onSuccess { file ->
                refreshEditorFiles()
                openEditorFile(file)
            }.onFailure {
                showToast("Failed to create file: ${it.message}")
            }
        }
    }

    fun deleteEditorFile(file: File) {
        viewModelScope.launch(Dispatchers.IO) {
            val canonicalRoot = container.storage.sitesDir.canonicalPath
            val canonicalFile = file.canonicalPath
            if (!canonicalFile.startsWith(canonicalRoot + File.separator)) {
                showToast("Cannot delete file outside workspace.")
                return@launch
            }
            if (runCatching { file.delete() }.getOrDefault(false)) {
                val remaining = container.storage.listFilesRecursive(container.storage.sitesDir)
                _editorState.value = _editorState.value.copy(
                    files = remaining,
                    selectedFile = null,
                    content = "",
                    dirty = false
                )
                if (remaining.isNotEmpty()) openEditorFile(remaining.first())
                refreshWorkspaceUsage()
                showToast("Deleted ${file.name}")
            }
        }
    }

    fun restoreSnapshot(snapshot: EditorSnapshotEntity) {
        val file = File(snapshot.filePath)
        _editorState.value = _editorState.value.copy(
            selectedFile = file,
            content = snapshot.content,
            encoding = snapshot.encoding,
            isLargeFile = false,
            dirty = true,
            reloadNonce = _editorState.value.reloadNonce + 1
        )
        showToast("Snapshot loaded — tap Save to commit")
    }

    fun deleteSnapshot(snapshotId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            db.editorSnapshotDao().deleteById(snapshotId)
        }
    }

    fun runCurrentPhp() {
        val st = _editorState.value
        _editorState.value = st.copy(phpRunning = true, phpResult = null)
        viewModelScope.launch {
            val workDir = st.selectedFile?.parentFile ?: container.storage.defaultSiteDir
            val res = container.phpRuntime.executeInlineCode(st.content, workDir)
            _editorState.value = _editorState.value.copy(phpRunning = false, phpResult = res)
        }
    }

    // ---- SQLite ----
    fun refreshDatabases() {
        viewModelScope.launch(Dispatchers.IO) {
            val dbs = container.sqliteManager.listDatabases()
            val sel = _dbState.value.selectedDb?.takeIf { it.exists() } ?: dbs.firstOrNull()
            val tables = sel?.let { container.sqliteManager.listTables(it) } ?: emptyList()
            val selTable = _dbState.value.selectedTable?.takeIf { it in tables } ?: tables.firstOrNull()
            val cols = if (sel != null && selTable != null) container.sqliteManager.getTableSchema(sel, selTable) else emptyList()
            val rowCount = if (sel != null && selTable != null) container.sqliteManager.countTableRows(sel, selTable) else 0L
            _dbState.value = _dbState.value.copy(
                databases = dbs,
                selectedDb = sel,
                tables = tables,
                selectedTable = selTable,
                tableColumns = cols,
                tableRowCount = rowCount
            )
        }
    }

    fun createSqliteDb(name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            container.sqliteManager.createDatabase(name)
                .onSuccess {
                    _dbState.value = _dbState.value.copy(selectedDb = it, selectedTable = null, sqlResult = null)
                    refreshDatabases()
                    refreshWorkspaceUsage()
                    showToast("Created ${it.name}")
                }
                .onFailure { showToast(it.message ?: "Failed to create database") }
        }
    }

    fun deleteSqliteDb(file: File) {
        viewModelScope.launch(Dispatchers.IO) {
            container.sqliteManager.deleteDatabase(file)
                .onSuccess {
                    _dbState.value = _dbState.value.copy(selectedDb = null, selectedTable = null, sqlResult = null)
                    refreshDatabases()
                    refreshWorkspaceUsage()
                    showToast("Deleted ${file.name}")
                }
                .onFailure { showToast(it.message ?: "Failed to delete database") }
        }
    }

    fun selectSqliteDb(file: File) {
        _dbState.value = _dbState.value.copy(selectedDb = file, selectedTable = null, sqlResult = null, tablePage = 0, tableRowCount = 0L)
        refreshDatabases()
    }

    fun selectSqliteTable(table: String, page: Int = 0) {
        val dbFile = _dbState.value.selectedDb ?: return
        val size = _dbState.value.pageSize
        val safePage = page.coerceAtLeast(0)
        viewModelScope.launch(Dispatchers.IO) {
            val cols = container.sqliteManager.getTableSchema(dbFile, table)
            val total = container.sqliteManager.countTableRows(dbFile, table)
            val rows = container.sqliteManager.queryTableRows(dbFile, table, limit = size, offset = safePage * size)
            _dbState.value = _dbState.value.copy(
                selectedTable = table,
                tableColumns = cols,
                tableRowCount = total,
                tablePage = safePage,
                sqlResult = rows
            )
        }
    }

    fun executeSqliteQuery(sql: String) {
        val dbFile = _dbState.value.selectedDb ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val res = container.sqliteManager.executeSql(dbFile, sql)
            val tables = container.sqliteManager.listTables(dbFile)
            val selTable = _dbState.value.selectedTable?.takeIf { it in tables } ?: tables.firstOrNull()
            val total = if (selTable != null) container.sqliteManager.countTableRows(dbFile, selTable) else 0L
            _dbState.value = _dbState.value.copy(
                tables = tables,
                selectedTable = selTable,
                tableRowCount = total,
                sqlResult = res
            )
        }
    }

    fun importSqliteScript(script: String) {
        val dbFile = _dbState.value.selectedDb ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val res = container.sqliteManager.importSqlScript(dbFile, script)
            val tables = container.sqliteManager.listTables(dbFile)
            val selTable = tables.firstOrNull()
            _dbState.value = _dbState.value.copy(tables = tables, selectedTable = selTable, sqlResult = res)
            refreshWorkspaceUsage()
            showToast(res.message)
        }
    }

    fun importSqliteFromUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                getApplication<Application>().contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Could not read SQL file")
            }.onSuccess { script ->
                importSqliteScript(script)
            }.onFailure {
                showToast("Import failed: ${it.message}")
            }
        }
    }

    fun insertSqliteRow(table: String, values: Map<String, String>) {
        val dbFile = _dbState.value.selectedDb ?: return
        viewModelScope.launch(Dispatchers.IO) {
            container.sqliteManager.insertRow(dbFile, table, values)
                .onSuccess {
                    selectSqliteTable(table, _dbState.value.tablePage)
                    showToast("Row inserted")
                }
                .onFailure { showToast(it.message ?: "Insert failed") }
        }
    }

    fun updateSqliteRow(table: String, rowId: Long, values: Map<String, String>) {
        val dbFile = _dbState.value.selectedDb ?: return
        viewModelScope.launch(Dispatchers.IO) {
            container.sqliteManager.updateRowByRowId(dbFile, table, rowId, values)
                .onSuccess {
                    selectSqliteTable(table, _dbState.value.tablePage)
                    showToast("Row updated")
                }
                .onFailure { showToast(it.message ?: "Update failed") }
        }
    }

    fun deleteSqliteRow(table: String, rowId: Long) {
        val dbFile = _dbState.value.selectedDb ?: return
        viewModelScope.launch(Dispatchers.IO) {
            container.sqliteManager.deleteRowByRowId(dbFile, table, rowId)
                .onSuccess { selectSqliteTable(table, _dbState.value.tablePage) }
                .onFailure { showToast(it.message ?: "Delete failed") }
        }
    }

    fun exportCurrentSqliteDump(onReady: (String) -> Unit) {
        val dbFile = _dbState.value.selectedDb ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val dump = container.sqliteManager.exportToSqlDump(dbFile)
            launch(Dispatchers.Main) { onReady(dump) }
        }
    }

    fun exportSqliteDumpToUri(destUri: Uri) {
        val dbFile = _dbState.value.selectedDb ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val dump = container.sqliteManager.exportToSqlDump(dbFile)
                getApplication<Application>().contentResolver.openOutputStream(destUri)?.bufferedWriter()?.use {
                    it.write(dump)
                } ?: error("Could not open destination file")
            }.onSuccess {
                showToast("Exported ${dbFile.name}.sql")
            }.onFailure {
                showToast("Export failed: ${it.message}")
            }
        }
    }

    // ---- MySQL / MariaDB Client ----
    fun saveMysqlProfile(profile: MysqlProfileEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            db.mysqlProfileDao().upsert(profile)
            showToast("Saved connection profile")
        }
    }

    fun deleteMysqlProfile(profile: MysqlProfileEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            db.mysqlProfileDao().delete(profile)
            showToast("Deleted profile ${profile.label}")
        }
    }

    fun testMysql(config: MysqlClient.ConnectionConfig) {
        _dbState.value = _dbState.value.copy(mysqlBusy = true, mysqlTestMessage = null)
        viewModelScope.launch {
            val res = container.mysqlClient.testConnection(config)
            _dbState.value = _dbState.value.copy(
                mysqlBusy = false,
                mysqlTestOk = res.success,
                mysqlTestMessage = "${res.message} (${res.latencyMs} ms)"
            )
        }
    }

    fun runMysqlQuery(config: MysqlClient.ConnectionConfig, sql: String) {
        _dbState.value = _dbState.value.copy(mysqlBusy = true)
        viewModelScope.launch {
            val res = container.mysqlClient.executeQuery(config, sql)
            _dbState.value = _dbState.value.copy(mysqlBusy = false, sqlResult = res)
        }
    }

    // ---- Request Inspector ----
    fun clearRequests() {
        viewModelScope.launch(Dispatchers.IO) {
            container.requestInspector.clearAll()
        }
    }

    // ---- Settings ----
    fun setLanguage(lang: AppLanguage) {
        _language.value = lang
        viewModelScope.launch(Dispatchers.IO) {
            db.appSettingsDao().put(AppSettingEntity("language", lang.code))
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
        viewModelScope.launch(Dispatchers.IO) {
            db.appSettingsDao().put(AppSettingEntity("theme_mode", mode.key))
        }
    }

    fun refreshPhpStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            _phpStatus.value = container.phpRuntime.detectRuntime(forceRefresh = true)
            showToast("Runtime status refreshed")
        }
    }
}
