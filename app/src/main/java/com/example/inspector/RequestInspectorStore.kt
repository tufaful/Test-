package com.example.inspector

import com.example.core.security.SecurityUtils
import com.example.database.RequestLogDao
import com.example.database.RequestLogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

data class LiveAccessLogEntry(
    val id: Long = System.nanoTime(),
    val siteName: String,
    val method: String,
    val path: String,
    val statusCode: Int,
    val clientIp: String,
    val latencyMs: Long,
    val timestamp: Long = System.currentTimeMillis()
)

class RequestInspectorStore(
    private val dao: RequestLogDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _liveAccessLogs = MutableSharedFlow<LiveAccessLogEntry>(replay = 50, extraBufferCapacity = 200)
    val liveAccessLogs = _liveAccessLogs.asSharedFlow()

    val capturedRequests: Flow<List<RequestLogEntity>> = dao.observeLogs()

    fun record(
        siteName: String,
        method: String,
        path: String,
        queryString: String,
        headers: Map<String, String>,
        rawBody: String,
        statusCode: Int,
        latencyMs: Long,
        clientIp: String
    ) {
        val redactedHeaders = SecurityUtils.redactHeaders(headers)
        val headersJson = JSONObject(redactedHeaders).toString()
        val redactedBody = SecurityUtils.redactBody(rawBody)
        val redactedQuery = SecurityUtils.redactQueryString(queryString)
        val contentType = headers.entries.firstOrNull { it.key.equals("content-type", true) }?.value.orEmpty()

        _liveAccessLogs.tryEmit(
            LiveAccessLogEntry(
                siteName = siteName,
                method = method,
                path = path,
                statusCode = statusCode,
                clientIp = clientIp,
                latencyMs = latencyMs
            )
        )

        scope.launch {
            dao.insert(
                RequestLogEntity(
                    siteName = siteName,
                    method = method,
                    path = path,
                    queryString = redactedQuery,
                    headersJson = headersJson,
                    bodyPreview = redactedBody,
                    statusCode = statusCode,
                    latencyMs = latencyMs,
                    clientIp = clientIp,
                    contentType = contentType
                )
            )
        }
    }

    suspend fun clearAll() {
        dao.clearAll()
    }

    companion object {
        fun buildCurlCommand(entry: RequestLogEntity, baseUrl: String): String {
            val url = if (entry.queryString.isNotBlank()) "$baseUrl${entry.path}?${entry.queryString}" else "$baseUrl${entry.path}"
            val sb = StringBuilder("curl -X ${entry.method} \"$url\"")
            runCatching {
                val json = JSONObject(entry.headersJson)
                json.keys().forEach { key ->
                    val valStr = json.optString(key)
                    if (valStr != "[REDACTED]" && !key.equals("host", true) && !key.equals("content-length", true)) {
                        sb.append(" \\\n  -H \"${key.replace("\"", "\\\"")}: ${valStr.replace("\"", "\\\"")}\"")
                    }
                }
            }
            if (entry.bodyPreview.isNotBlank()) {
                val escaped = entry.bodyPreview.replace("'", "'\\''")
                sb.append(" \\\n  --data '$escaped'")
            }
            return sb.toString()
        }
    }
}
