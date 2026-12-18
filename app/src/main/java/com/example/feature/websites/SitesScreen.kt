package com.example.feature.websites

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.network.NetworkUtils
import com.example.core.security.SecurityUtils
import com.example.database.FileDropItemEntity
import com.example.database.SiteEntity
import com.example.feature.OpenHostViewModel
import com.example.feature.components.EmptyStatePanel
import com.example.feature.components.QrCodeDialog
import com.example.feature.components.StatusDot
import com.example.feature.components.StudioCard
import com.example.feature.dashboard.copyText
import com.example.feature.dashboard.openUrl
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusErrorCoral
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SitesScreen(
    viewModel: OpenHostViewModel,
    selectedSubTab: Int,
    onSubTabChange: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sites by viewModel.sites.collectAsStateWithLifecycle()
    val serverState by viewModel.serverState.collectAsStateWithLifecycle()
    val dropItems by viewModel.fileDropItems.collectAsStateWithLifecycle()
    val transferFiles by viewModel.transferFiles.collectAsStateWithLifecycle()
    val pinEnabled by viewModel.transferPinEnabled.collectAsStateWithLifecycle()
    val expiryMinutes by viewModel.transferExpiryMinutes.collectAsStateWithLifecycle()

    var editingSite by remember { mutableStateOf<SiteEntity?>(null) }
    var showSiteDialog by remember { mutableStateOf(false) }
    var qrUrl by remember { mutableStateOf<Pair<String, String>?>(null) }

    val tabs = listOf(
        stringResource(R.string.tab_websites),
        stringResource(R.string.tab_transfer),
        stringResource(R.string.tab_file_drop)
    )

    if (showSiteDialog) {
        SiteEditorDialog(
            existing = editingSite,
            onDismiss = { showSiteDialog = false },
            onSave = { name, port, spa, dirList, cors, gzip, liveReload, custom404, cacheSec, siteLan, active, authOn, user, pass, safUri ->
                viewModel.saveSite(
                    editingSite, name, port, spa, dirList, cors, gzip, liveReload,
                    custom404, cacheSec, siteLan, active, authOn, user, pass, safUri
                )
                showSiteDialog = false
            }
        )
    }

    qrUrl?.let { (title, url) ->
        QrCodeDialog(title = title, url = url, onDismiss = { qrUrl = null })
    }

    Scaffold(
        modifier = modifier,
        floatingActionButton = {
            if (selectedSubTab == 0) {
                FloatingActionButton(
                    onClick = {
                        editingSite = null
                        showSiteDialog = true
                    },
                    modifier = Modifier.testTag("add_site_fab")
                ) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.add_site_title))
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp)
            ) {
                tabs.forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = selectedSubTab == idx,
                        onClick = { onSubTabChange(idx) },
                        shape = SegmentedButtonDefaults.itemShape(idx, tabs.size),
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }

            when (selectedSubTab) {
                0 -> WebsitesTab(
                    sites = sites,
                    runningPorts = serverState.runningSitePorts,
                    globalBindLan = serverState.bindLan,
                    onToggleSite = { viewModel.toggleSingleSite(it) },
                    onOpenSite = { site ->
                        val ip = if (serverState.bindLan || site.bindLan) NetworkUtils.getLocalIpAddress() else "127.0.0.1"
                        openUrl(context, "http://$ip:${site.port}")
                    },
                    onEdit = {
                        editingSite = it
                        showSiteDialog = true
                    },
                    onDelete = { viewModel.deleteSite(it) },
                    onShowQr = { site ->
                        val ip = if (serverState.bindLan || site.bindLan) NetworkUtils.getLocalIpAddress() else "127.0.0.1"
                        qrUrl = site.name to "http://$ip:${site.port}"
                    }
                )
                1 -> TransferTab(
                    running = serverState.transferRunning,
                    activePort = serverState.transferPort,
                    url = serverState.transferUrl,
                    sharedFiles = transferFiles,
                    pinEnabled = pinEnabled,
                    expiryMinutes = expiryMinutes,
                    onToggle = { port -> viewModel.toggleTransfer(port) },
                    onSavePin = { viewModel.saveTransferPin(it) },
                    onSelectExpiry = { viewModel.setTransferExpiryMinutes(it) },
                    onImportFolder = { viewModel.importTransferFolder(it) },
                    onRefreshFiles = { viewModel.refreshTransferFiles() },
                    onDeleteFile = { viewModel.deleteTransferFile(it) },
                    onCopyUrl = {
                        copyText(context, it)
                        viewModel.showToast(context.getString(R.string.action_copied))
                    },
                    onShowQr = { qrUrl = "Wi-Fi Transfer" to it }
                )
                2 -> FileDropTab(
                    running = serverState.dropRunning,
                    activePort = serverState.dropPort,
                    url = serverState.dropUrl,
                    items = dropItems,
                    onToggle = { port -> viewModel.toggleFileDrop(port) },
                    onDelete = { viewModel.deleteDropItem(it) },
                    onClearAll = { viewModel.clearAllDropItems() },
                    onExportToUri = { file, uri -> viewModel.exportFileToUri(file, uri) },
                    onCopyUrl = {
                        copyText(context, it)
                        viewModel.showToast(context.getString(R.string.action_copied))
                    },
                    onShowQr = { qrUrl = "File Drop" to it }
                )
            }
        }
    }
}

@Composable
private fun WebsitesTab(
    sites: List<SiteEntity>,
    runningPorts: Map<Long, Int>,
    globalBindLan: Boolean,
    onToggleSite: (SiteEntity) -> Unit,
    onOpenSite: (SiteEntity) -> Unit,
    onEdit: (SiteEntity) -> Unit,
    onDelete: (SiteEntity) -> Unit,
    onShowQr: (SiteEntity) -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(bottom = 88.dp, top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(sites, key = { it.id }) { site ->
            val running = runningPorts.containsKey(site.id)
            StudioCard {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            StatusDot(isActive = running)
                            Text(
                                site.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (site.authEnabled) {
                                Icon(
                                    Icons.Default.Lock,
                                    contentDescription = stringResource(R.string.site_protected),
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Text(
                            text = ":${site.port}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        text = buildString {
                            append(site.rootPath.substringAfterLast('/'))
                            if (globalBindLan || site.bindLan) append(" · LAN") else append(" · localhost")
                            if (!site.isActive) append(" · inactive")
                            if (site.cacheControlSeconds > 0) append(" · cache ${site.cacheControlSeconds}s")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (site.spaFallback) FeatureTag("SPA")
                        if (site.gzipEnabled) FeatureTag("GZIP")
                        if (site.corsEnabled) FeatureTag("CORS")
                        if (site.liveReload) FeatureTag("Live")
                        if (site.directoryListing) FeatureTag("Dir")
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { onToggleSite(site) }) {
                            Icon(
                                if (running) Icons.Default.Stop else Icons.Default.PlayArrow,
                                contentDescription = stringResource(if (running) R.string.action_stop else R.string.action_start),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        if (running) {
                            IconButton(onClick = { onOpenSite(site) }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = stringResource(R.string.action_open_browser),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        IconButton(onClick = { onShowQr(site) }) {
                            Icon(Icons.Default.QrCode2, contentDescription = stringResource(R.string.action_qr), modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { onEdit(site) }) {
                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.edit_site_title), modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { onDelete(site) }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = stringResource(R.string.action_delete),
                                tint = StatusErrorCoral,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureTag(text: String) {
    FilterChip(
        selected = true,
        onClick = {},
        label = { Text(text, style = MaterialTheme.typography.labelSmall) }
    )
}

@Composable
private fun TransferTab(
    running: Boolean,
    activePort: Int,
    url: String,
    sharedFiles: List<File>,
    pinEnabled: Boolean,
    expiryMinutes: Int,
    onToggle: (Int) -> Unit,
    onSavePin: (String) -> Unit,
    onSelectExpiry: (Int) -> Unit,
    onImportFolder: (Uri) -> Unit,
    onRefreshFiles: () -> Unit,
    onDeleteFile: (File) -> Unit,
    onCopyUrl: (String) -> Unit,
    onShowQr: (String) -> Unit
) {
    var portStr by remember(activePort) { mutableStateOf(activePort.toString()) }
    var pinInput by remember { mutableStateOf("") }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(onImportFolder)
    }
    val expiryOptions = listOf(0 to stringResource(R.string.transfer_expiry_off), 15 to "15m", 60 to "1h", 360 to "6h", 1440 to "24h")

    LazyColumn(
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            StudioCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Text(stringResource(R.string.transfer_title), style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.weight(1f))
                        StatusDot(isActive = running)
                    }
                    Text(
                        stringResource(R.string.transfer_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = portStr,
                        onValueChange = { portStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text(stringResource(R.string.transfer_port_label)) },
                        singleLine = true,
                        enabled = !running,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (running && url.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                url,
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(onClick = { onCopyUrl(url) }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.action_copy), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onToggle(portStr.toIntOrNull() ?: 8085) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("toggle_transfer_button")
                        ) {
                            Text(stringResource(if (running) R.string.transfer_stop else R.string.transfer_start))
                        }
                        if (running && url.isNotBlank()) {
                            FilledTonalButton(
                                onClick = { onShowQr(url) },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Default.QrCode2, contentDescription = stringResource(R.string.action_qr))
                            }
                        }
                    }
                    FilledTonalButton(
                        onClick = { folderPicker.launch(null) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.site_import_folder))
                    }
                }
            }
        }
        item {
            StudioCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it },
                        label = { Text(stringResource(R.string.transfer_pin_label)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                onSavePin(pinInput)
                                pinInput = ""
                            },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text(stringResource(R.string.transfer_set_pin))
                        }
                        if (pinEnabled) {
                            TextButton(
                                onClick = { onSavePin("") },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Text(stringResource(R.string.transfer_clear_pin))
                            }
                        }
                    }
                    Text(stringResource(R.string.transfer_expiry_label), style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        expiryOptions.forEach { (mins, label) ->
                            val selected = (mins == 0 && expiryMinutes == 0) ||
                                (mins > 0 && expiryMinutes > 0 && kotlin.math.abs(expiryMinutes - mins) <= 5) ||
                                (mins == 60 && expiryMinutes in 16..65)
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectExpiry(mins) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.transfer_shared_files, sharedFiles.size),
                    style = MaterialTheme.typography.titleMedium
                )
                IconButton(onClick = onRefreshFiles) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.action_refresh))
                }
            }
        }
        if (sharedFiles.isEmpty()) {
            item {
                StudioCard {
                    EmptyStatePanel(
                        icon = { Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(28.dp)) },
                        message = stringResource(R.string.transfer_no_files)
                    )
                }
            }
        } else {
            items(sharedFiles, key = { it.canonicalPath }) { file ->
                StudioCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                NetworkUtils.formatBytes(file.length()),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteFile(file) }) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), tint = StatusErrorCoral, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileDropTab(
    running: Boolean,
    activePort: Int,
    url: String,
    items: List<FileDropItemEntity>,
    onToggle: (Int) -> Unit,
    onDelete: (FileDropItemEntity) -> Unit,
    onClearAll: () -> Unit,
    onExportToUri: (File, Uri) -> Unit,
    onCopyUrl: (String) -> Unit,
    onShowQr: (String) -> Unit
) {
    val context = LocalContext.current
    var portStr by remember(activePort) { mutableStateOf(activePort.toString()) }
    var detailItem by remember { mutableStateOf<FileDropItemEntity?>(null) }
    var pendingSaveItem by remember { mutableStateOf<FileDropItemEntity?>(null) }
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { destUri ->
        val item = pendingSaveItem
        if (destUri != null && item != null) {
            onExportToUri(File(item.storedPath), destUri)
        }
        pendingSaveItem = null
    }

    detailItem?.let { item ->
        val file = File(item.storedPath)
        val sha = remember(item.storedPath) {
            if (file.exists()) runCatching { SecurityUtils.sha256Hex(file).take(24) + "…" }.getOrDefault("n/a") else "missing"
        }
        AlertDialog(
            onDismissRequest = { detailItem = null },
            title = { Text(stringResource(R.string.file_drop_details)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(item.originalName, style = MaterialTheme.typography.titleMedium)
                    Text("${stringResource(R.string.file_drop_size)}: ${NetworkUtils.formatBytes(item.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
                    Text("${stringResource(R.string.file_drop_mime)}: ${item.mimeType}", style = MaterialTheme.typography.bodySmall)
                    Text("${stringResource(R.string.file_drop_sender)}: ${item.senderIp}", style = MaterialTheme.typography.bodySmall)
                    Text(fmt.format(Date(item.receivedAt)), style = MaterialTheme.typography.bodySmall)
                    Text("${stringResource(R.string.file_drop_sha256)}: $sha", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (file.exists()) {
                        runCatching {
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = item.mimeType
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, item.originalName))
                        }
                    }
                }) { Text(stringResource(R.string.action_share)) }
            },
            confirmButton = {
                Button(onClick = {
                    if (file.exists()) {
                        pendingSaveItem = item
                        saveLauncher.launch(item.originalName)
                    }
                    detailItem = null
                }) { Text(stringResource(R.string.file_drop_save_to)) }
            }
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            StudioCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.Inbox, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(stringResource(R.string.file_drop_title), style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.weight(1f))
                        StatusDot(isActive = running)
                    }
                    Text(
                        stringResource(R.string.file_drop_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = portStr,
                        onValueChange = { portStr = it.filter { ch -> ch.isDigit() } },
                        label = { Text(stringResource(R.string.transfer_port_label)) },
                        singleLine = true,
                        enabled = !running,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (running && url.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                url,
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(onClick = { onCopyUrl(url) }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = stringResource(R.string.action_copy), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onToggle(portStr.toIntOrNull() ?: 8086) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("toggle_file_drop_button")
                        ) {
                            Text(stringResource(if (running) R.string.file_drop_stop else R.string.file_drop_start))
                        }
                        if (running && url.isNotBlank()) {
                            FilledTonalButton(
                                onClick = { onShowQr(url) },
                                modifier = Modifier.height(48.dp)
                            ) {
                                Icon(Icons.Default.QrCode2, contentDescription = stringResource(R.string.action_qr))
                            }
                        }
                    }
                }
            }
        }
        if (items.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onClearAll) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.action_clear_all))
                    }
                }
            }
        }
        if (items.isEmpty()) {
            item {
                StudioCard {
                    EmptyStatePanel(
                        icon = { Icon(Icons.Default.Inbox, contentDescription = null, modifier = Modifier.size(32.dp)) },
                        message = stringResource(R.string.file_drop_empty)
                    )
                }
            }
        } else {
            items(items, key = { it.id }) { item ->
                StudioCard(modifier = Modifier.clickable { detailItem = item }) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.originalName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${NetworkUtils.formatBytes(item.sizeBytes)} · ${item.senderIp} · ${fmt.format(Date(item.receivedAt))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = {
                            pendingSaveItem = item
                            saveLauncher.launch(item.originalName)
                        }) {
                            Icon(Icons.Default.Download, contentDescription = stringResource(R.string.file_drop_save_to), modifier = Modifier.size(20.dp))
                        }
                        IconButton(onClick = { onDelete(item) }) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete), tint = StatusErrorCoral, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SiteEditorDialog(
    existing: SiteEntity?,
    onDismiss: () -> Unit,
    onSave: (String, Int, Boolean, Boolean, Boolean, Boolean, Boolean, String, Int, Boolean, Boolean, Boolean, String, String, Uri?) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var portStr by remember { mutableStateOf((existing?.port ?: 8083).toString()) }
    var custom404 by remember { mutableStateOf(existing?.custom404Path ?: "404.html") }
    var cacheStr by remember { mutableStateOf((existing?.cacheControlSeconds ?: 60).toString()) }
    var spa by remember { mutableStateOf(existing?.spaFallback ?: false) }
    var dirList by remember { mutableStateOf(existing?.directoryListing ?: true) }
    var cors by remember { mutableStateOf(existing?.corsEnabled ?: true) }
    var gzip by remember { mutableStateOf(existing?.gzipEnabled ?: true) }
    var liveReload by remember { mutableStateOf(existing?.liveReload ?: true) }
    var bindLanSite by remember { mutableStateOf(existing?.bindLan ?: false) }
    var isActive by remember { mutableStateOf(existing?.isActive ?: true) }
    var authOn by remember { mutableStateOf(existing?.authEnabled ?: false) }
    var authUser by remember { mutableStateOf(existing?.authUsername ?: "") }
    var authPass by remember { mutableStateOf("") }
    var safUri by remember { mutableStateOf<Uri?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) safUri = uri
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (existing == null) R.string.add_site_title else R.string.edit_site_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.site_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = portStr,
                    onValueChange = { portStr = it.filter { ch -> ch.isDigit() } },
                    label = { Text(stringResource(R.string.site_port)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = custom404,
                    onValueChange = { custom404 = it },
                    label = { Text(stringResource(R.string.opt_custom_404)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cacheStr,
                    onValueChange = { cacheStr = it.filter { ch -> ch.isDigit() } },
                    label = { Text(stringResource(R.string.opt_cache_seconds)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                FilledTonalButton(
                    onClick = { picker.launch(null) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (safUri != null) R.string.site_folder_selected else R.string.site_import_folder))
                }
                SwitchRow(stringResource(R.string.opt_site_active), isActive) { isActive = it }
                SwitchRow(stringResource(R.string.opt_site_lan), bindLanSite) { bindLanSite = it }
                SwitchRow(stringResource(R.string.opt_spa_fallback), spa) { spa = it }
                SwitchRow(stringResource(R.string.opt_dir_listing), dirList) { dirList = it }
                SwitchRow(stringResource(R.string.opt_cors), cors) { cors = it }
                SwitchRow(stringResource(R.string.opt_gzip), gzip) { gzip = it }
                SwitchRow(stringResource(R.string.opt_live_reload), liveReload) { liveReload = it }
                SwitchRow(stringResource(R.string.opt_basic_auth), authOn) { authOn = it }
                if (authOn) {
                    OutlinedTextField(
                        value = authUser,
                        onValueChange = { authUser = it },
                        label = { Text(stringResource(R.string.opt_username)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = authPass,
                        onValueChange = { authPass = it },
                        label = { Text(stringResource(R.string.opt_password)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && (portStr.toIntOrNull() in 1024..65535),
                onClick = {
                    onSave(
                        name,
                        portStr.toIntOrNull() ?: 8080,
                        spa,
                        dirList,
                        cors,
                        gzip,
                        liveReload,
                        custom404,
                        cacheStr.toIntOrNull() ?: 60,
                        bindLanSite,
                        isActive,
                        authOn,
                        authUser,
                        authPass,
                        safUri
                    )
                }
            ) {
                Text(stringResource(R.string.action_save))
            }
        }
    )
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
