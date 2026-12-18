package com.example.feature.requests

import android.content.Intent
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.database.RequestLogEntity
import com.example.feature.OpenHostViewModel
import com.example.feature.components.EmptyStatePanel
import com.example.feature.components.HttpStatusBadge
import com.example.feature.components.MethodBadge
import com.example.feature.components.StudioCard
import com.example.feature.dashboard.copyText
import com.example.inspector.RequestInspectorStore
import com.example.ui.theme.JetBrainsMonoFontFamily
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun RequestInspectorScreen(
    viewModel: OpenHostViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val requests by viewModel.capturedRequests.collectAsStateWithLifecycle()
    val sites by viewModel.sites.collectAsStateWithLifecycle()
    val serverState by viewModel.serverState.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf("") }
    var methodFilter by remember { mutableStateOf("ALL") }
    var statusFilter by remember { mutableStateOf("ALL") }
    var selected by remember { mutableStateOf<RequestLogEntity?>(null) }

    val filtered = remember(requests, filter, methodFilter, statusFilter) {
        requests.filter { req ->
            val matchText = filter.isBlank() ||
                req.path.contains(filter, true) ||
                req.method.contains(filter, true) ||
                req.siteName.contains(filter, true) ||
                req.statusCode.toString().contains(filter)
            val matchMethod = methodFilter == "ALL" || req.method.equals(methodFilter, ignoreCase = true)
            val matchStatus = when (statusFilter) {
                "2xx" -> req.statusCode in 200..299
                "4xx" -> req.statusCode in 400..499
                "5xx" -> req.statusCode in 500..599
                else -> true
            }
            matchText && matchMethod && matchStatus
        }
    }

    fun resolveBaseUrlFor(entry: RequestLogEntity): String {
        val sitePort = sites.firstOrNull { it.name == entry.siteName }?.port
            ?: when (entry.siteName) {
                "Wi-Fi Transfer" -> serverState.transferPort
                "File Drop" -> serverState.dropPort
                else -> null
            }
        return if (sitePort != null) "http://127.0.0.1:$sitePort" else serverState.primaryUrl
    }

    val fmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    selected?.let { entry ->
        val headerPairs = remember(entry.headersJson) {
            runCatching {
                val obj = JSONObject(entry.headersJson)
                buildList {
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        add(k to obj.optString(k))
                    }
                }.sortedBy { it.first.lowercase() }
            }.getOrDefault(emptyList())
        }
        AlertDialog(
            onDismissRequest = { selected = null },
            title = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MethodBadge(entry.method)
                    HttpStatusBadge(entry.statusCode)
                    Text(entry.path, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "${entry.siteName} · ${entry.clientIp} · ${entry.latencyMs}ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (entry.contentType.isNotBlank()) {
                        Text(
                            "${stringResource(R.string.inspect_content_type)}: ${entry.contentType}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily)
                        )
                    }
                    if (entry.queryString.isNotBlank()) {
                        Text(stringResource(R.string.inspect_query), style = MaterialTheme.typography.labelLarge)
                        Text(
                            entry.queryString,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily)
                        )
                    }
                    Text(stringResource(R.string.inspect_headers), style = MaterialTheme.typography.labelLarge)
                    if (headerPairs.isEmpty()) {
                        Text(
                            entry.headersJson,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily)
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            headerPairs.forEach { (k, v) ->
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "$k:",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold
                                        ),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        v,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily)
                                    )
                                }
                            }
                        }
                    }
                    if (entry.bodyPreview.isNotBlank()) {
                        Text(stringResource(R.string.inspect_body), style = MaterialTheme.typography.labelLarge)
                        Text(
                            entry.bodyPreview,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily)
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    val curl = RequestInspectorStore.buildCurlCommand(entry, resolveBaseUrlFor(entry))
                    copyText(context, curl)
                    viewModel.showToast(context.getString(R.string.action_copied))
                }) {
                    Text(stringResource(R.string.inspect_copy_curl))
                }
            },
            confirmButton = {
                TextButton(onClick = { selected = null }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text(stringResource(R.string.inspect_search)) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                enabled = filtered.isNotEmpty(),
                onClick = {
                    val arr = JSONArray()
                    filtered.forEach { req ->
                        arr.put(
                            JSONObject()
                                .put("site", req.siteName)
                                .put("method", req.method)
                                .put("path", req.path)
                                .put("query", req.queryString)
                                .put("status", req.statusCode)
                                .put("latencyMs", req.latencyMs)
                                .put("clientIp", req.clientIp)
                                .put("headers", JSONObject(req.headersJson))
                                .put("bodyPreview", req.bodyPreview)
                                .put("curl", RequestInspectorStore.buildCurlCommand(req, resolveBaseUrlFor(req)))
                        )
                    }
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_TEXT, arr.toString(2))
                    }
                    context.startActivity(Intent.createChooser(share, context.getString(R.string.inspect_export_all)))
                }
            ) {
                Icon(Icons.Default.Share, contentDescription = stringResource(R.string.inspect_export_all))
            }
            IconButton(
                onClick = { viewModel.clearRequests() },
                modifier = Modifier.testTag("clear_requests_button")
            ) {
                Icon(Icons.Default.DeleteSweep, contentDescription = stringResource(R.string.action_clear))
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("ALL", "GET", "POST", "PUT", "DELETE").forEach { m ->
                FilterChip(
                    selected = methodFilter == m,
                    onClick = { methodFilter = m },
                    label = { Text(if (m == "ALL") stringResource(R.string.inspect_filter_all) else m) }
                )
            }
            listOf("2xx", "4xx", "5xx").forEach { st ->
                FilterChip(
                    selected = statusFilter == st,
                    onClick = { statusFilter = if (statusFilter == st) "ALL" else st },
                    label = { Text(st) }
                )
            }
        }

        if (filtered.isEmpty()) {
            StudioCard {
                EmptyStatePanel(
                    icon = { Icon(Icons.Default.Http, contentDescription = null, modifier = Modifier.size(34.dp)) },
                    message = stringResource(R.string.inspect_empty)
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.id }) { req ->
                    StudioCard(modifier = Modifier.clickable { selected = req }) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                MethodBadge(req.method)
                                HttpStatusBadge(req.statusCode)
                                Text(
                                    text = if (req.queryString.isNotBlank()) "${req.path}?${req.queryString}" else req.path,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = fmt.format(Date(req.timestamp)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "${req.siteName} · ${req.clientIp} · ${req.latencyMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
}
