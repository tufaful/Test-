package com.example.feature.dashboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Api
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.common.LocaleHelper
import com.example.core.network.NetworkUtils
import com.example.feature.OpenHostViewModel
import com.example.feature.components.EmptyStatePanel
import com.example.feature.components.HttpStatusBadge
import com.example.feature.components.LabeledMetric
import com.example.feature.components.MethodBadge
import com.example.feature.components.QrCodeDialog
import com.example.feature.components.SectionHeader
import com.example.feature.components.StatusDot
import com.example.feature.components.StudioCard
import com.example.runtime.php.PhpRuntimeStatus
import com.example.runtime.php.StarterTemplates
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusErrorCoral
import com.example.ui.theme.StatusOkGreen
import com.example.ui.theme.StatusWarnAmber

@Composable
fun DashboardScreen(
    viewModel: OpenHostViewModel,
    onJumpToSitesTab: (Int) -> Unit,
    onJumpToCode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by viewModel.serverState.collectAsStateWithLifecycle()
    val sites by viewModel.sites.collectAsStateWithLifecycle()
    val logs by viewModel.liveLogs.collectAsStateWithLifecycle()
    val bindLan by viewModel.bindLan.collectAsStateWithLifecycle()
    val phpStatus by viewModel.phpStatus.collectAsStateWithLifecycle()

    var showQr by remember { mutableStateOf(false) }
    val activeUrl = if (bindLan) state.lanUrl else state.primaryUrl
    val statusColor by animateColorAsState(
        targetValue = if (state.isRunning) StatusOkGreen else MaterialTheme.colorScheme.outline,
        label = "statusColor"
    )

    if (showQr) {
        QrCodeDialog(
            title = stringResource(R.string.app_name),
            url = activeUrl,
            subtitle = if (bindLan) stringResource(R.string.mode_lan) else stringResource(R.string.mode_localhost),
            onDismiss = { showQr = false }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero server status card with atmospheric gradient
        item {
            val gradStart = if (state.isRunning) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
            } else {
                MaterialTheme.colorScheme.surface
            }
            val gradEnd = MaterialTheme.colorScheme.surface
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .background(Brush.linearGradient(listOf(gradStart, gradEnd)))
                    .border(1.dp, statusColor.copy(alpha = 0.5f), MaterialTheme.shapes.large)
                    .padding(20.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            StatusDot(isActive = state.isRunning)
                            Text(
                                text = stringResource(
                                    if (state.isRunning) R.string.status_online else R.string.status_offline
                                ),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = "GPL-3.0",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Active URL row
                    Surface(
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.75f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = activeUrl,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    copyText(context, activeUrl)
                                    viewModel.showToast(context.getString(R.string.action_copied))
                                },
                                modifier = Modifier.testTag("copy_url_button")
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = stringResource(R.string.action_copy),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { showQr = true },
                                modifier = Modifier.testTag("show_qr_button")
                            ) {
                                Icon(
                                    Icons.Default.QrCode2,
                                    contentDescription = stringResource(R.string.action_qr),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        LabeledMetric(
                            label = stringResource(R.string.uptime_label),
                            value = LocaleHelper.formatUptime(state.uptimeSeconds)
                        )
                        LabeledMetric(
                            label = stringResource(R.string.active_sites_label),
                            value = "${state.runningSitePorts.size}/${sites.size}"
                        )
                    }

                    // Bind mode toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(if (bindLan) R.string.mode_lan else R.string.mode_localhost),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (bindLan) "0.0.0.0" else "127.0.0.1",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = bindLan,
                            onCheckedChange = { viewModel.setBindLan(it) },
                            modifier = Modifier.testTag("lan_mode_switch")
                        )
                    }

                    // Primary Start / Stop + Open actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { viewModel.toggleServer() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (state.isRunning) StatusErrorCoral else MaterialTheme.colorScheme.primary,
                                contentColor = if (state.isRunning) Color.White else MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("toggle_server_button")
                        ) {
                            Icon(
                                if (state.isRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(if (state.isRunning) R.string.action_stop else R.string.action_start),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        FilledTonalButton(
                            onClick = { openUrl(context, activeUrl) },
                            enabled = state.isRunning,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("open_browser_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_open_browser))
                        }
                    }

                    state.lastError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.labelMedium,
                            color = StatusErrorCoral
                        )
                    }
                }
            }
        }

        // Honest PHP 8.4 Runtime Banner
        item {
            val isReady = phpStatus is PhpRuntimeStatus.Ready
            val accent = if (isReady) StatusOkGreen else StatusWarnAmber
            StudioCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = if (isReady) Icons.Default.Terminal else Icons.Outlined.Info,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (isReady) {
                                stringResource(R.string.php_runtime_ready, (phpStatus as PhpRuntimeStatus.Ready).version)
                            } else {
                                stringResource(R.string.php_runtime_missing)
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = accent
                        )
                        if (!isReady) {
                            Text(
                                text = stringResource(R.string.php_runtime_missing_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            val ready = phpStatus as PhpRuntimeStatus.Ready
                            val cgiLabel = if (ready.cgiBinaryPath != null) "CGI ready" else "CLI only"
                            val missLabel = if (ready.missingExtensions.isNotEmpty()) {
                                " · missing: ${ready.missingExtensions.joinToString(",")}"
                            } else ""
                            Text(
                                text = "${ready.abi} · $cgiLabel · ${ready.extensions.size} ext · sha256:${ready.sha256}$missLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Per-Site Status List
        if (sites.isNotEmpty()) {
            item {
                SectionHeader(stringResource(R.string.dashboard_sites_status))
            }
            items(sites, key = { "site_${it.id}" }) { site ->
                val runningPort = state.runningSitePorts[site.id]
                val isSiteRunning = runningPort != null
                val host = if (bindLan || site.bindLan) NetworkUtils.getLocalIpAddress() else "127.0.0.1"
                val siteUrl = "http://$host:${runningPort ?: site.port}"
                StudioCard {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusDot(isActive = isSiteRunning)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = site.name,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = ":${runningPort ?: site.port}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (isSiteRunning) {
                            IconButton(onClick = { openUrl(context, siteUrl) }) {
                                Icon(
                                    Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = stringResource(R.string.action_open_browser),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        IconButton(onClick = { viewModel.toggleSingleSite(site) }) {
                            Icon(
                                imageVector = if (isSiteRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                                contentDescription = stringResource(if (isSiteRunning) R.string.action_stop else R.string.action_start),
                                tint = if (isSiteRunning) StatusErrorCoral else MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        // Quick Tools: Wi-Fi File Transfer & File Drop
        item {
            SectionHeader(stringResource(R.string.quick_tools_title))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickToolCard(
                    title = stringResource(R.string.tab_transfer),
                    active = state.transferRunning,
                    subtitle = if (state.transferRunning) state.transferUrl else ":${state.transferPort}",
                    icon = { Icon(Icons.Default.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.secondary) },
                    onClick = { onJumpToSitesTab(1) },
                    modifier = Modifier.weight(1f)
                )
                QuickToolCard(
                    title = stringResource(R.string.tab_file_drop),
                    active = state.dropRunning,
                    subtitle = if (state.dropRunning) state.dropUrl else ":${state.dropPort}",
                    icon = { Icon(Icons.Default.Inbox, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    onClick = { onJumpToSitesTab(2) },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Starter Projects
        item {
            SectionHeader(stringResource(R.string.starter_projects_title))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = {
                        viewModel.installStarter(StarterTemplates.Template.JSON_REST_API)
                        onJumpToCode()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("install_json_api_button")
                ) {
                    Icon(Icons.Default.Api, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.starter_json_api), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(
                    onClick = {
                        viewModel.installStarter(StarterTemplates.Template.SQLITE_GUESTBOOK)
                        onJumpToCode()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("install_guestbook_button")
                ) {
                    Icon(Icons.Default.Storage, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.starter_guestbook), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Live Access Logs header with Clear action
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader(stringResource(R.string.live_logs_title))
                if (logs.isNotEmpty()) {
                    TextButton(onClick = { viewModel.clearLiveLogs() }) {
                        Text(stringResource(R.string.action_clear))
                    }
                }
            }
        }

        if (logs.isEmpty()) {
            item {
                StudioCard {
                    EmptyStatePanel(
                        icon = {
                            Icon(
                                Icons.Default.Terminal,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(32.dp)
                            )
                        },
                        message = stringResource(R.string.no_logs_yet)
                    )
                }
            }
        } else {
            items(logs.take(30), key = { it.id }) { log ->
                StudioCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MethodBadge(log.method)
                            HttpStatusBadge(log.statusCode)
                            Text(
                                text = log.path,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${log.latencyMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "${log.siteName} · ${log.clientIp}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun QuickToolCard(
    title: String,
    active: Boolean,
    subtitle: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    StudioCard(
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                icon()
                StatusDot(isActive = active)
            }
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

fun copyText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("OpenHost", text))
}

fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }
}
