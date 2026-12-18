package com.example.feature.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.common.AppLanguage
import com.example.core.common.ThemeMode
import com.example.core.network.NetworkUtils
import com.example.feature.OpenHostViewModel
import com.example.feature.components.StudioCard
import com.example.runtime.php.PhpRuntimeStatus
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusOkGreen
import com.example.ui.theme.StatusWarnAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: OpenHostViewModel,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val language by viewModel.language.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val phpStatus by viewModel.phpStatus.collectAsStateWithLifecycle()
    val serverState by viewModel.serverState.collectAsStateWithLifecycle()
    val workspaceBytes by viewModel.workspaceBytes.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshWorkspaceUsage()
    }

    val localIp = remember(serverState.isRunning) { NetworkUtils.getLocalIpAddress() }
    val activePorts = remember(serverState) {
        buildList {
            addAll(serverState.runningSitePorts.values.sorted())
            if (serverState.transferRunning) add(serverState.transferPort)
            if (serverState.dropRunning) add(serverState.dropPort)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                StudioCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppLanguage.entries.forEach { lang ->
                                FilterChip(
                                    selected = language == lang,
                                    onClick = { viewModel.setLanguage(lang) },
                                    label = { Text(lang.label) }
                                )
                            }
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
                        Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = themeMode == ThemeMode.DARK,
                                onClick = { viewModel.setThemeMode(ThemeMode.DARK) },
                                label = { Text(stringResource(R.string.settings_theme_dark)) }
                            )
                            FilterChip(
                                selected = themeMode == ThemeMode.LIGHT,
                                onClick = { viewModel.setThemeMode(ThemeMode.LIGHT) },
                                label = { Text(stringResource(R.string.settings_theme_light)) }
                            )
                            FilterChip(
                                selected = themeMode == ThemeMode.SYSTEM,
                                onClick = { viewModel.setThemeMode(ThemeMode.SYSTEM) },
                                label = { Text(stringResource(R.string.settings_theme_system)) }
                            )
                        }
                    }
                }
            }

            item {
                StudioCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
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
                                Icon(
                                    Icons.Default.Terminal,
                                    contentDescription = null,
                                    tint = if (phpStatus is PhpRuntimeStatus.Ready) StatusOkGreen else StatusWarnAmber
                                )
                                Text(
                                    text = when (val s = phpStatus) {
                                        is PhpRuntimeStatus.Ready -> stringResource(R.string.php_runtime_ready, s.version)
                                        is PhpRuntimeStatus.NotBundled -> stringResource(R.string.php_runtime_missing)
                                    },
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            IconButton(onClick = { viewModel.refreshPhpStatus() }) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.action_refresh)
                                )
                            }
                        }
                        when (val s = phpStatus) {
                            is PhpRuntimeStatus.Ready -> {
                                val cgiState = if (s.cgiBinaryPath != null) "libphp_cgi.so ready" else "missing (CLI fallback)"
                                val manifestState = if (s.manifestPresent) "present" else "absent"
                                Text("ABI: ${s.abi} · SHA-256: ${s.sha256}", style = MaterialTheme.typography.labelSmall)
                                Text("CGI: $cgiState · Manifest: $manifestState", style = MaterialTheme.typography.labelSmall)
                                s.manifest?.let { m ->
                                    Text(
                                        text = "PHP ${m.phpVersion} · SQLite ${m.sqliteVersion} · NDK ${m.ndkVersion} · API ${m.apiLevel}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "Align: ${m.pageSizeAlignment} B · Built: ${m.builtAtUtc}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text("Extensions: ${s.extensions.joinToString(", ")}", style = MaterialTheme.typography.bodyMedium)
                                if (s.missingExtensions.isNotEmpty()) {
                                    Text(
                                        "Missing required: ${s.missingExtensions.joinToString(", ")}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StatusWarnAmber
                                    )
                                }
                            }
                            is PhpRuntimeStatus.NotBundled -> {
                                Text(
                                    stringResource(R.string.php_runtime_missing_desc),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            item {
                StudioCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(stringResource(R.string.diagnostics_title), style = MaterialTheme.typography.titleMedium)
                        }
                        DiagnosticRow(stringResource(R.string.diagnostics_local_ip), localIp)
                        DiagnosticRow(
                            stringResource(R.string.diagnostics_active_ports),
                            if (activePorts.isEmpty()) "—" else activePorts.joinToString(", ") { ":$it" }
                        )
                        DiagnosticRow(
                            stringResource(R.string.diagnostics_workspace_size),
                            NetworkUtils.formatBytes(workspaceBytes)
                        )
                        DiagnosticRow(
                            stringResource(R.string.diagnostics_android_api),
                            "API ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})"
                        )
                    }
                }
            }

            item {
                StudioCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.BatteryAlert, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
                            Text(stringResource(R.string.settings_battery_title), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            stringResource(R.string.settings_battery_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FilledTonalButton(
                            onClick = {
                                runCatching {
                                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                        data = Uri.fromParts("package", context.packageName, null)
                                    }
                                    context.startActivity(intent)
                                }
                            },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text(stringResource(R.string.settings_battery_btn))
                        }
                    }
                }
            }

            item {
                StudioCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(stringResource(R.string.settings_security_title), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            stringResource(R.string.settings_security_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                StudioCard {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Code, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Text(stringResource(R.string.settings_license_title), style = MaterialTheme.typography.titleMedium)
                        }
                        Text(
                            stringResource(R.string.settings_license_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
