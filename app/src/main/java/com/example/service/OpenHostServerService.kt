package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.OpenHostApp
import com.example.R
import com.example.core.common.LocaleHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Android Foreground Service keeping OpenHost's HTTP servers active with a persistent notification.
 *
 * Uses foregroundServiceType="dataSync" for Android 14+ compliance without requesting the
 * Play-restricted `specialUse` permission. On Android 15+ (API 35+), `dataSync` foreground
 * services are capped at 6 cumulative hours per 24-hour window while in the background; this
 * service implements [onTimeout] to shut down cleanly and avoid RemoteServiceException/ANR.
 */
class OpenHostServerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tickerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as OpenHostApp
        val container = app.container

        when (intent?.action) {
            ACTION_STOP -> {
                shutdownServer(container)
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val bindLan = intent.getBooleanExtra(EXTRA_BIND_LAN, false)
                if (!promoteToForeground(getString(R.string.notification_starting))) {
                    container.siteServerManager.stopAll()
                    stopTicker()
                    stopSelf()
                    return START_NOT_STICKY
                }
                scope.launch {
                    val sites = container.database.siteDao().getAllSites()
                    val result = container.siteServerManager.startSites(sites, bindLan)
                    if (result.isFailure && !container.siteServerManager.state.value.isRunning) {
                        val err = result.exceptionOrNull()?.message ?: getString(R.string.status_offline)
                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        nm.notify(NOTIFICATION_ID, buildNotification(err))
                    } else {
                        startTicker(container.siteServerManager)
                    }
                }
            }
        }
        // START_NOT_STICKY prevents illegal background restarts after Android 15+ dataSync timeout exhaustion.
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        val app = application as OpenHostApp
        shutdownServer(app.container)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildTimeoutNotification())
    }

    private fun shutdownServer(container: com.example.core.common.AppContainer) {
        container.siteServerManager.stopAll()
        stopTicker()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startTicker(manager: com.example.server.http.SiteServerManager) {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive && manager.state.value.isRunning) {
                manager.updateUptime()
                val st = manager.state.value
                val url = if (st.bindLan) st.lanUrl else st.primaryUrl
                val count = st.runningSitePorts.size
                val text = "$url ($count) · ${LocaleHelper.formatUptime(st.uptimeSeconds)}"
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(NOTIFICATION_ID, buildNotification(text))
                delay(1000L)
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun promoteToForeground(text: String): Boolean {
        val notification = buildNotification(text)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (_: SecurityException) {
            false
        } catch (e: RuntimeException) {
            // Handles ForegroundServiceStartNotAllowedException (API 31+) when dataSync budget is exhausted.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is android.app.ForegroundServiceStartNotAllowedException
            ) {
                false
            } else {
                throw e
            }
        }
    }

    private fun buildTimeoutNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPi = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notification_timeout_title))
            .setContentText(getString(R.string.notification_timeout_desc))
            .setAutoCancel(true)
            .setContentIntent(openPi)
            .build()
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java)
        val openPi = PendingIntent.getActivity(
            this, 0, openIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = Intent(this, OpenHostServerService::class.java).apply { action = ACTION_STOP }
        val stopPi = PendingIntent.getService(
            this, 1, stopIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPi)
            .addAction(0, getString(R.string.action_stop), stopPi)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(channel)
    }

    override fun onDestroy() {
        stopTicker()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "openhost_server_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_START = "com.example.openhost.START"
        const val ACTION_STOP = "com.example.openhost.STOP"
        const val EXTRA_BIND_LAN = "bind_lan"

        fun start(context: Context, bindLan: Boolean) {
            val intent = Intent(context, OpenHostServerService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_BIND_LAN, bindLan)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, OpenHostServerService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
