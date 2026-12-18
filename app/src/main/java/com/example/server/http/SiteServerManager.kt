package com.example.server.http

import com.example.core.network.NetworkUtils
import com.example.database.SiteEntity
import com.example.filedrop.FileDropHandler
import com.example.inspector.RequestInspectorStore
import com.example.runtime.php.PhpRuntimeManager
import com.example.transfer.FileTransferHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

data class ServerRuntimeState(
    val isRunning: Boolean = false,
    val runningSitePorts: Map<Long, Int> = emptyMap(),
    val primaryUrl: String = "http://127.0.0.1:8080",
    val lanUrl: String = "http://127.0.0.1:8080",
    val bindLan: Boolean = false,
    val uptimeSeconds: Long = 0L,
    val startedAtEpochMs: Long = 0L,
    val transferRunning: Boolean = false,
    val transferPort: Int = 8085,
    val transferUrl: String = "",
    val dropRunning: Boolean = false,
    val dropPort: Int = 8086,
    val dropUrl: String = "",
    val lastError: String? = null
)

class SiteServerManager(
    private val phpRuntime: PhpRuntimeManager,
    private val transferHandler: FileTransferHandler,
    private val dropHandler: FileDropHandler,
    private val inspector: RequestInspectorStore
) {
    private val siteServers = ConcurrentHashMap<Long, OpenHostHttpServer>()
    private var transferServer: OpenHostHttpServer? = null
    private var dropServer: OpenHostHttpServer? = null

    private val _state = MutableStateFlow(ServerRuntimeState())
    val state: StateFlow<ServerRuntimeState> = _state.asStateFlow()

    fun startSites(sites: List<SiteEntity>, bindLan: Boolean): Result<Unit> {
        stopSites()
        val bindHost = if (bindLan) "0.0.0.0" else "127.0.0.1"
        val ip = NetworkUtils.getLocalIpAddress()
        val activePorts = mutableMapOf<Long, Int>()
        var firstError: String? = null

        sites.filter { it.isActive }.forEach { site ->
            val siteBind = if (bindLan || site.bindLan) "0.0.0.0" else "127.0.0.1"
            val server = OpenHostHttpServer(
                serverName = site.name,
                port = site.port,
                bindHost = siteBind,
                mode = ServerMode.WEBSITE,
                siteConfig = site,
                phpRuntime = phpRuntime,
                inspector = inspector
            )
            val res = server.start()
            if (res.isSuccess) {
                siteServers[site.id] = server
                activePorts[site.id] = site.port
            } else {
                firstError = firstError ?: "Port ${site.port} (${site.name}): ${res.exceptionOrNull()?.message}"
            }
        }

        val primaryPort = activePorts.values.firstOrNull() ?: sites.firstOrNull()?.port ?: 8080
        val started = activePorts.isNotEmpty()
        val now = if (started) System.currentTimeMillis() else 0L
        _state.value = _state.value.copy(
            isRunning = started,
            runningSitePorts = activePorts,
            bindLan = bindLan,
            primaryUrl = "http://127.0.0.1:$primaryPort",
            lanUrl = if (bindLan) "http://$ip:$primaryPort" else "http://127.0.0.1:$primaryPort",
            startedAtEpochMs = now,
            uptimeSeconds = 0L,
            lastError = firstError
        )
        return if (started || sites.isEmpty()) Result.success(Unit)
        else Result.failure(IllegalStateException(firstError ?: "Failed to bind site ports"))
    }

    fun startSingleSite(site: SiteEntity, globalBindLan: Boolean): Result<Unit> {
        stopSingleSite(site.id)
        val bindHost = if (globalBindLan || site.bindLan) "0.0.0.0" else "127.0.0.1"
        val ip = NetworkUtils.getLocalIpAddress()
        val server = OpenHostHttpServer(
            serverName = site.name,
            port = site.port,
            bindHost = bindHost,
            mode = ServerMode.WEBSITE,
            siteConfig = site,
            phpRuntime = phpRuntime,
            inspector = inspector
        )
        return server.start().onSuccess {
            siteServers[site.id] = server
            val updated = _state.value.runningSitePorts.toMutableMap().apply { put(site.id, site.port) }
            val primaryPort = updated.values.firstOrNull() ?: site.port
            val startedAt = if (_state.value.startedAtEpochMs > 0L) _state.value.startedAtEpochMs else System.currentTimeMillis()
            _state.value = _state.value.copy(
                isRunning = true,
                runningSitePorts = updated,
                primaryUrl = "http://127.0.0.1:$primaryPort",
                lanUrl = if (globalBindLan || site.bindLan) "http://$ip:$primaryPort" else "http://127.0.0.1:$primaryPort",
                startedAtEpochMs = startedAt,
                lastError = null
            )
        }.onFailure { err ->
            _state.value = _state.value.copy(lastError = "Port ${site.port} (${site.name}): ${err.message}")
        }
    }

    fun stopSingleSite(siteId: Long) {
        siteServers.remove(siteId)?.stop()
        val updated = _state.value.runningSitePorts.toMutableMap().apply { remove(siteId) }
        val anyRunning = updated.isNotEmpty()
        _state.value = _state.value.copy(
            isRunning = anyRunning,
            runningSitePorts = updated,
            startedAtEpochMs = if (anyRunning) _state.value.startedAtEpochMs else 0L,
            uptimeSeconds = if (anyRunning) _state.value.uptimeSeconds else 0L
        )
    }

    fun stopSites() {
        siteServers.values.forEach { it.stop() }
        siteServers.clear()
        phpRuntime.shutdownAll()
        _state.value = _state.value.copy(
            isRunning = false,
            runningSitePorts = emptyMap(),
            uptimeSeconds = 0L,
            startedAtEpochMs = 0L
        )
    }

    fun startTransfer(port: Int, bindLan: Boolean): Result<String> {
        stopTransfer()
        val host = if (bindLan) "0.0.0.0" else "127.0.0.1"
        val ip = if (bindLan) NetworkUtils.getLocalIpAddress() else "127.0.0.1"
        val srv = OpenHostHttpServer(
            serverName = "Wi-Fi Transfer",
            port = port,
            bindHost = host,
            mode = ServerMode.TRANSFER,
            transferHandler = transferHandler,
            inspector = inspector
        )
        return srv.start().map {
            transferServer = srv
            val url = "http://$ip:$port"
            _state.value = _state.value.copy(transferRunning = true, transferPort = port, transferUrl = url, lastError = null)
            url
        }.onFailure { err ->
            _state.value = _state.value.copy(lastError = "Transfer port $port: ${err.message}")
        }
    }

    fun stopTransfer() {
        transferServer?.stop()
        transferServer = null
        _state.value = _state.value.copy(transferRunning = false, transferUrl = "")
    }

    fun startFileDrop(port: Int, bindLan: Boolean): Result<String> {
        stopFileDrop()
        val host = if (bindLan) "0.0.0.0" else "127.0.0.1"
        val ip = if (bindLan) NetworkUtils.getLocalIpAddress() else "127.0.0.1"
        val srv = OpenHostHttpServer(
            serverName = "File Drop",
            port = port,
            bindHost = host,
            mode = ServerMode.FILE_DROP,
            dropHandler = dropHandler,
            inspector = inspector
        )
        return srv.start().map {
            dropServer = srv
            val url = "http://$ip:$port"
            _state.value = _state.value.copy(dropRunning = true, dropPort = port, dropUrl = url, lastError = null)
            url
        }.onFailure { err ->
            _state.value = _state.value.copy(lastError = "File Drop port $port: ${err.message}")
        }
    }

    fun stopFileDrop() {
        dropServer?.stop()
        dropServer = null
        _state.value = _state.value.copy(dropRunning = false, dropUrl = "")
    }

    fun notifyFilesChanged() {
        siteServers.values.forEach { it.notifyFileChanged() }
    }

    fun updateUptime() {
        val started = _state.value.startedAtEpochMs
        if (_state.value.isRunning && started > 0L) {
            _state.value = _state.value.copy(uptimeSeconds = (System.currentTimeMillis() - started) / 1000L)
        }
    }

    fun stopAll() {
        stopSites()
        stopTransfer()
        stopFileDrop()
        phpRuntime.shutdownAll()
    }
}
