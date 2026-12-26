package id.sanggar.vpn.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import id.sanggar.vpn.R
import id.sanggar.vpn.model.VpnConfig
import id.sanggar.vpn.storage.ConfigRepository
import id.sanggar.vpn.transport.SshForwarder
import id.sanggar.vpn.tunnel.HevTunnelBridge
import id.sanggar.vpn.util.LogBus
import java.util.concurrent.atomic.AtomicBoolean

class SanggarVpnService : VpnService() {

    private var tunInterface: ParcelFileDescriptor? = null
    private var detachedTunFd: Int = -1
    private var sshForwarder: SshForwarder? = null
    private val isConnecting = AtomicBoolean(false)
    private var reconnectThread: Thread? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopVpn(autoReconnect = false)
                return START_NOT_STICKY
            }
            else -> {
                startForeground(NOTIF_ID, buildNotification("Connecting Sanggar VPN..."))
                val config = ConfigRepository(this).loadConfig()
                launchTunnel(config)
                return START_STICKY
            }
        }
    }

    private fun launchTunnel(config: VpnConfig) {
        if (!isConnecting.compareAndSet(false, true)) return
        Thread {
            LogBus.log("Starting Sanggar VPN (${config.mode.label})...")
            val forwarder = SshForwarder(config) { sock -> protect(sock) }
            sshForwarder = forwarder

            if (!forwarder.start()) {
                LogBus.log("Forwarder start failed.")
                isConnecting.set(false)
                scheduleAutoReconnect(config)
                return@Thread
            }

            val builder = Builder()
                .setSession("SanggarVPN")
                .setMtu(config.mtu)
                .addAddress("10.66.0.2", 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer(config.dnsPrimary)
                .addDnsServer(config.dnsSecondary)

            config.disallowedPackages.forEach { pkg ->
                runCatching { builder.addDisallowedApplication(pkg) }
            }

            val pfd = builder.establish()
            if (pfd == null) {
                LogBus.log("Failed to establish TUN interface.")
                stopVpn(autoReconnect = false)
                return@Thread
            }
            tunInterface = pfd

            val fd = pfd.detachFd()
            detachedTunFd = fd
            val started = HevTunnelBridge.start(
                tunFd = fd,
                socksHost = config.socksHost,
                socksPort = config.socksPort,
                mtu = config.mtu
            )
            LogBus.log("HevTunnelBridge started=$started (JNI loaded=${HevTunnelBridge.isLibraryLoaded()})")
            updateNotification("Connected: ${config.name}")
            isConnecting.set(false)
        }.start()
    }

    private fun scheduleAutoReconnect(config: VpnConfig) {
        if (!config.autoReconnect) return
        reconnectThread = Thread {
            LogBus.log("Auto reconnect in 5s...")
            Thread.sleep(5000)
            launchTunnel(config)
        }.also { it.start() }
    }

    private val stopping = java.util.concurrent.atomic.AtomicBoolean(false)
    private var serviceDestroyed = false

    private fun stopVpn(autoReconnect: Boolean) {
        if (serviceDestroyed) return
        if (!stopping.compareAndSet(false, true)) return
        isConnecting.set(false)
        if (!autoReconnect) {
            runCatching { reconnectThread?.interrupt() }
            reconnectThread = null
        }
        runCatching { HevTunnelBridge.stop() }
        runCatching { sshForwarder?.stop() }
        sshForwarder = null
        runCatching { tunInterface?.close() }
        tunInterface = null
        detachedTunFd = -1
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        }
        LogBus.log("VPN disconnected.")
        runCatching { stopSelf() }
    }

    private fun buildNotification(text: String): Notification {
        val channelId = "sanggar_vpn_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr.createNotificationChannel(
                NotificationChannel(channelId, "Sanggar VPN Service", NotificationManager.IMPORTANCE_LOW)
            )
        }
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.notify(NOTIF_ID, buildNotification(text))
    }

    override fun onDestroy() {
        serviceDestroyed = true
        runCatching { HevTunnelBridge.stop() }
        runCatching { sshForwarder?.stop() }
        sshForwarder = null
        runCatching { tunInterface?.close() }
        tunInterface = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "id.sanggar.vpn.START"
        const val ACTION_STOP = "id.sanggar.vpn.STOP"
        private const val NOTIF_ID = 1001
    }
}
