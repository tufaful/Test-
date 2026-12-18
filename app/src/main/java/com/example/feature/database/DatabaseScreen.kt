package com.example.feature.database

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.database.MysqlClient
import com.example.database.MysqlProfileEntity
import com.example.database.SqlQueryResult
import com.example.feature.DatabaseUiState
import com.example.feature.OpenHostViewModel
import com.example.feature.components.StudioCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusErrorCoral
import com.example.ui.theme.StatusOkGreen

@Composable
fun DatabaseScreen(
    viewModel: OpenHostViewModel,
    modifier: Modifier = Modifier
) {
    val dbState by viewModel.dbState.collectAsStateWithLifecycle()
    val mysqlProfiles by viewModel.mysqlProfiles.collectAsStateWithLifecycle()
    var mode by remember { mutableIntStateOf(0) } // 0 = SQLite, 1 = MySQL/MariaDB

    val modes = listOf(stringResource(R.string.db_sqlite), stringResource(R.string.db_mysql))

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp)
        ) {
            modes.forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = mode == idx,
                    onClick = { mode = idx },
                    shape = SegmentedButtonDefaults.itemShape(idx, modes.size),
                    label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }
        }

        if (mode == 0) {
            SqliteSection(viewModel = viewModel, dbState = dbState)
        } else {
            MysqlSection(viewModel = viewModel, dbState = dbState, profiles = mysqlProfiles)
        }
    }
}

@Composable
private fun SqliteSection(
    viewModel: OpenHostViewModel,
    dbState: DatabaseUiState
) {
    val context = LocalContext.current
    var showCreateDialog by remember { mutableStateOf(false) }
    var showDeleteDbDialog by remember { mutableStateOf(false) }
    var showAddRowDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var editingRow by remember { mutableStateOf<Pair<Long, Map<String, String>>?>(null) }
    var newDbName by remember { mutableStateOf("") }
    var importSqlText by remember { mutableStateOf("") }
    var sqlText by remember(dbState.selectedTable) {
        mutableStateOf(
            dbState.selectedTable?.let { "SELECT * FROM \"$it\" LIMIT 50;" }
                ?: "SELECT name, sql FROM sqlite_master WHERE type='table';"
        )
    }

    val importFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importSqliteFromUri(uri)
    }
    val exportFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/sql")) { uri ->
        if (uri != null) viewModel.exportSqliteDumpToUri(uri)
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text(stringResource(R.string.db_create)) },
            text = {
                OutlinedTextField(
                    value = newDbName,
                    onValueChange = { newDbName = it },
                    label = { Text(stringResource(R.string.db_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            dismissButton = { TextButton(onClick = { showCreateDialog = false }) { Text(stringResource(R.string.action_cancel)) } },
            confirmButton = {
                Button(
                    enabled = newDbName.isNotBlank(),
                    onClick = {
                        viewModel.createSqliteDb(newDbName)
                        newDbName = ""
                        showCreateDialog = false
                    }
                ) { Text(stringResource(R.string.action_add)) }
            }
        )
    }

    if (showDeleteDbDialog && dbState.selectedDb != null) {
        val target = dbState.selectedDb
        AlertDialog(
            onDismissRequest = { showDeleteDbDialog = false },
            title = { Text(stringResource(R.string.db_delete)) },
            text = { Text(stringResource(R.string.db_delete_confirm, target.name)) },
            dismissButton = { TextButton(onClick = { showDeleteDbDialog = false }) { Text(stringResource(R.string.action_cancel)) } },
            confirmButton = {
                Button(onClick = {
                    viewModel.deleteSqliteDb(target)
                    showDeleteDbDialog = false
                }) { Text(stringResource(R.string.action_delete)) }
            }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text(stringResource(R.string.db_import_sql)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = importSqlText,
                        onValueChange = { importSqlText = it },
                        label = { Text(stringResource(R.string.db_import_paste)) },
                        minLines = 4,
                        textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilledTonalButton(
                        onClick = {
                            showImportDialog = false
                            importFileLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.db_import_file))
                    }
                }
            },
            dismissButton = { TextButton(onClick = { showImportDialog = false }) { Text(stringResource(R.string.action_cancel)) } },
            confirmButton = {
                Button(
                    enabled = importSqlText.isNotBlank() && dbState.selectedDb != null,
                    onClick = {
                        viewModel.importSqliteScript(importSqlText)
                        importSqlText = ""
                        showImportDialog = false
                    }
                ) { Text(stringResource(R.string.db_run_sql)) }
            }
        )
    }

    if (showAddRowDialog && dbState.selectedTable != null) {
        val editableCols = dbState.tableColumns.filter { !it.primaryKey }
        val values = remember(editableCols) { mutableStateMapOf<String, String>() }
        AlertDialog(
            onDismissRequest = { showAddRowDialog = false },
            title = { Text("${stringResource(R.string.db_add_row)}: ${dbState.selectedTable}") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    editableCols.forEach { col ->
                        OutlinedTextField(
                            value = values[col.name].orEmpty(),
                            onValueChange = { values[col.name] = it },
                            label = { Text("${col.name} (${col.type})") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            dismissButton = { TextButton(onClick = { showAddRowDialog = false }) { Text(stringResource(R.string.action_cancel)) } },
            confirmButton = {
                Button(onClick = {
                    viewModel.insertSqliteRow(dbState.selectedTable, values.toMap())
                    showAddRowDialog = false
                }) { Text(stringResource(R.string.action_save)) }
            }
        )
    }

    editingRow?.let { (rowId, initialMap) ->
        val table = dbState.selectedTable
        if (table != null) {
            val values = remember(rowId) { mutableStateMapOf<String, String>().apply { putAll(initialMap) } }
            AlertDialog(
                onDismissRequest = { editingRow = null },
                title = { Text("${stringResource(R.string.db_edit_row)} #$rowId") },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        initialMap.keys.forEach { colName ->
                            OutlinedTextField(
                                value = values[colName].orEmpty(),
                                onValueChange = { values[colName] = it },
                                label = { Text(colName) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                },
                dismissButton = { TextButton(onClick = { editingRow = null }) { Text(stringResource(R.string.action_cancel)) } },
                confirmButton = {
                    Button(onClick = {
                        viewModel.updateSqliteRow(table, rowId, values.toMap())
                        editingRow = null
                    }) { Text(stringResource(R.string.action_save)) }
                }
            )
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { showCreateDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.db_create))
                }
                dbState.databases.forEach { file ->
                    FilterChip(
                        selected = dbState.selectedDb?.canonicalPath == file.canonicalPath,
                        onClick = { viewModel.selectSqliteDb(file) },
                        label = { Text(file.name, style = MaterialTheme.typography.labelMedium) }
                    )
                }
                if (dbState.selectedDb != null) {
                    IconButton(onClick = { showDeleteDbDialog = true }) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = stringResource(R.string.db_delete),
                            tint = StatusErrorCoral,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        if (dbState.tables.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(stringResource(R.string.db_tables), style = MaterialTheme.typography.labelLarge)
                    dbState.tables.forEach { tbl ->
                        FilterChip(
                            selected = dbState.selectedTable == tbl,
                            onClick = { viewModel.selectSqliteTable(tbl, 0) },
                            label = { Text(tbl, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }
        }

        if (dbState.tableColumns.isNotEmpty() && dbState.selectedTable != null) {
            item {
                StudioCard {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "${stringResource(R.string.db_schema)}: ${dbState.selectedTable} (${dbState.tableRowCount})",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            dbState.tableColumns.forEach { col ->
                                val flags = buildString {
                                    append(col.name).append(" ").append(col.type)
                                    if (col.primaryKey) append(" PK")
                                    if (col.notNull) append(" NN")
                                }
                                FilterChip(
                                    selected = col.primaryKey,
                                    onClick = {},
                                    label = {
                                        Text(
                                            flags,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily)
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            StudioCard {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = sqlText,
                        onValueChange = { sqlText = it },
                        label = { Text(stringResource(R.string.db_console_label)) },
                        textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.executeSqliteQuery(sqlText) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("run_sqlite_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.db_run_sql))
                        }
                        if (dbState.selectedTable != null) {
                            FilledTonalButton(
                                onClick = { showAddRowDialog = true },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text(stringResource(R.string.db_add_row))
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = { showImportDialog = true },
                            enabled = dbState.selectedDb != null,
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.db_import_sql), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(
                            enabled = dbState.selectedDb != null,
                            onClick = {
                                val dbName = dbState.selectedDb?.nameWithoutExtension ?: "export"
                                exportFileLauncher.launch("$dbName.sql")
                            }
                        ) {
                            Icon(Icons.Default.Download, contentDescription = stringResource(R.string.db_export_file))
                        }
                        IconButton(
                            enabled = dbState.selectedDb != null,
                            onClick = {
                                viewModel.exportCurrentSqliteDump { dump ->
                                    val share = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, dump)
                                    }
                                    context.startActivity(Intent.createChooser(share, context.getString(R.string.db_export_share)))
                                }
                            }
                        ) {
                            Icon(Icons.Default.Share, contentDescription = stringResource(R.string.db_export_share))
                        }
                    }
                }
            }
        }

        if (dbState.selectedTable != null && dbState.tableRowCount > dbState.pageSize) {
            item {
                val startIdx = dbState.tablePage * dbState.pageSize + 1
                val endIdx = ((dbState.tablePage + 1) * dbState.pageSize).toLong().coerceAtMost(dbState.tableRowCount).toInt()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        enabled = dbState.tablePage > 0,
                        onClick = { viewModel.selectSqliteTable(dbState.selectedTable, dbState.tablePage - 1) }
                    ) { Text(stringResource(R.string.action_prev)) }
                    Text(
                        stringResource(R.string.db_rows_page, startIdx, endIdx, dbState.tableRowCount.toInt()),
                        style = MaterialTheme.typography.labelSmall
                    )
                    TextButton(
                        enabled = endIdx < dbState.tableRowCount,
                        onClick = { viewModel.selectSqliteTable(dbState.selectedTable, dbState.tablePage + 1) }
                    ) { Text(stringResource(R.string.action_next)) }
                }
            }
        }

        dbState.sqlResult?.let { result ->
            item {
                val hasRowId = result.columns.firstOrNull() == "_rowid_" && dbState.selectedTable != null
                SqlResultCard(
                    result = result,
                    onEditRow = if (hasRowId) {
                        { rowId, map -> editingRow = rowId to map }
                    } else null,
                    onDeleteRowId = if (hasRowId) {
                        { rowId -> viewModel.deleteSqliteRow(dbState.selectedTable, rowId) }
                    } else null
                )
            }
        }
    }
}

@Composable
private fun MysqlSection(
    viewModel: OpenHostViewModel,
    dbState: DatabaseUiState,
    profiles: List<MysqlProfileEntity>
) {
    var host by remember { mutableStateOf("192.168.1.10") }
    var portStr by remember { mutableStateOf("3306") }
    var database by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("root") }
    var password by remember { mutableStateOf("") }
    var useTls by remember { mutableStateOf(false) }
    var sqlText by remember { mutableStateOf("SELECT VERSION();") }
    var selectedProfile by remember { mutableStateOf<MysqlProfileEntity?>(null) }

    val config = MysqlClient.ConnectionConfig(
        host = host,
        port = portStr.toIntOrNull() ?: 3306,
        database = database,
        username = username,
        password = password,
        useTls = useTls
    )

    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                stringResource(R.string.mysql_client_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (profiles.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    profiles.forEach { p ->
                        FilterChip(
                            selected = selectedProfile?.id == p.id || (host == p.host && portStr == p.port.toString()),
                            onClick = {
                                selectedProfile = p
                                host = p.host
                                portStr = p.port.toString()
                                database = p.databaseName
                                username = p.username
                                useTls = p.useTls
                            },
                            label = { Text(p.label) }
                        )
                    }
                    selectedProfile?.let { prof ->
                        IconButton(onClick = {
                            viewModel.deleteMysqlProfile(prof)
                            selectedProfile = null
                        }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = stringResource(R.string.mysql_delete_profile),
                                tint = StatusErrorCoral,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
        item {
            StudioCard {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = host,
                            onValueChange = { host = it },
                            label = { Text(stringResource(R.string.mysql_host)) },
                            singleLine = true,
                            modifier = Modifier.weight(2f)
                        )
                        OutlinedTextField(
                            value = portStr,
                            onValueChange = { portStr = it.filter { ch -> ch.isDigit() } },
                            label = { Text(stringResource(R.string.mysql_port)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = database,
                        onValueChange = { database = it },
                        label = { Text(stringResource(R.string.mysql_database)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text(stringResource(R.string.mysql_user)) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text(stringResource(R.string.mysql_pass)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(R.string.mysql_tls))
                        Switch(checked = useTls, onCheckedChange = { useTls = it })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { viewModel.testMysql(config) },
                            enabled = !dbState.mysqlBusy && host.isNotBlank() && username.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("mysql_test_button")
                        ) {
                            if (dbState.mysqlBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Text(stringResource(R.string.mysql_test))
                            }
                        }
                        TextButton(
                            onClick = {
                                viewModel.saveMysqlProfile(
                                    MysqlProfileEntity(
                                        label = "$username@$host",
                                        host = host.trim(),
                                        port = portStr.toIntOrNull() ?: 3306,
                                        databaseName = database.trim(),
                                        username = username.trim(),
                                        useTls = useTls
                                    )
                                )
                            },
                            modifier = Modifier.height(48.dp)
                        ) { Text(stringResource(R.string.action_save)) }
                    }
                    dbState.mysqlTestMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (dbState.mysqlTestOk) StatusOkGreen else StatusErrorCoral
                        )
                    }
                }
            }
        }
        item {
            StudioCard {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("SELECT VERSION();", "SHOW DATABASES;", "SHOW TABLES;").forEach { quick ->
                            FilterChip(
                                selected = false,
                                onClick = {
                                    sqlText = quick
                                    if (!dbState.mysqlBusy && host.isNotBlank()) viewModel.runMysqlQuery(config, quick)
                                },
                                label = { Text(quick, style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily)) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = sqlText,
                        onValueChange = { sqlText = it },
                        label = { Text("MySQL / MariaDB SQL") },
                        textStyle = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { viewModel.runMysqlQuery(config, sqlText) },
                        enabled = !dbState.mysqlBusy && host.isNotBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.db_run_sql))
                    }
                }
            }
        }
        dbState.sqlResult?.let { result ->
            item { SqlResultCard(result = result, onEditRow = null, onDeleteRowId = null) }
        }
    }
}

@Composable
private fun SqlResultCard(
    result: SqlQueryResult,
    onEditRow: ((Long, Map<String, String>) -> Unit)?,
    onDeleteRowId: ((Long) -> Unit)?
) {
    StudioCard {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "${result.message} (${result.elapsedMs} ms)",
                style = MaterialTheme.typography.labelMedium,
                color = if (result.isError) StatusErrorCoral else StatusOkGreen
            )
            if (result.columns.isNotEmpty()) {
                Column(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        result.columns.forEach { col ->
                            Text(
                                text = col,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.width(120.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (onEditRow != null || onDeleteRowId != null) Spacer(Modifier.width(96.dp))
                    }
                    result.rows.take(100).forEach { row ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            row.forEach { cell ->
                                Text(
                                    text = cell,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    modifier = Modifier.width(120.dp),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            val rid = row.firstOrNull()?.toLongOrNull()
                            if (rid != null && onEditRow != null) {
                                IconButton(onClick = {
                                    val editable = buildMap {
                                        for (i in 1 until minOf(result.columns.size, row.size)) {
                                            put(result.columns[i], if (row[i] == "NULL") "" else row[i])
                                        }
                                    }
                                    onEditRow(rid, editable)
                                }) {
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = stringResource(R.string.action_edit),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            if (rid != null && onDeleteRowId != null) {
                                IconButton(onClick = { onDeleteRowId(rid) }) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = stringResource(R.string.action_delete),
                                        tint = StatusErrorCoral,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
