package com.psurvival.worker

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.app.Service
import android.content.pm.ServiceInfo
import com.psurvival.worker.nativebridge.PnsSocks5Server
import hev.htproxy.TProxyService
import org.json.JSONObject
import java.io.File
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import android.os.SystemClock
import java.net.Inet6Address
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.Executors

/**
 * Opt-in, per-application VPN forwarding path.
 *
 * Only the selected game package is routed into the TUN. The Worker app and its
 * local SOCKS5 forwarder are not in the allowed-app set, so their outbound
 * sockets use the underlying Android network and cannot loop back into the TUN.
 * A bounded in-memory packet tap emits safe flow/protocol metadata only. Raw packet
 * payloads are wiped after parsing and are never written to disk or uploaded.
 */
class PnsNetworkVpnService : VpnService() {
    companion object {
        const val ACTION_START = "com.psurvival.worker.NETWORK_START"
        const val ACTION_STOP = "com.psurvival.worker.NETWORK_STOP"
        private const val CHANNEL_ID = "pns_network_tunnel"
        private const val NOTIFICATION_ID = 7401
        private const val SOCKS_PORT = 1080
    }

    private val handler = Handler(Looper.getMainLooper())
    private val analysisThread = HandlerThread("pns-network-packet-analysis").apply { start() }
    private val analysisHandler = Handler(analysisThread.looper)
    private val packetAnalyzer = NetworkPacketAnalyzer()
    private val stopping = AtomicBoolean(false)
    private val startupExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var gamePackage: String = ""
    @Volatile private var tun: ParcelFileDescriptor? = null
    @Volatile private var serverStarted = false
    @Volatile private var tunnelStarted = false
    @Volatile private var lastTapDropped = 0L

    private val packetPoll = object : Runnable {
        override fun run() {
            if (stopping.get() || !tunnelStarted) return
            val batch = runCatching { TProxyService.TProxyDrainPackets() }.getOrNull()
            if (batch != null && batch.isNotEmpty()) {
                if (!analysisHandler.post { packetAnalyzer.consumePackedBatch(batch) }) {
                    batch.fill(0)
                }
            } else {
                batch?.fill(0)
            }
            handler.postDelayed(this, 1_000L)
        }
    }

    private val statsPoll = object : Runnable {
        override fun run() {
            if (stopping.get() || !tunnelStarted) return
            if (!runCatching { TProxyService.TProxyIsRunning() }.getOrDefault(false)) {
                AgentEventBus.publish("network", "vpn_tunnel_stopped_unexpectedly", null,
                    JSONObject().put("package_name", gamePackage))
                stopTunnel()
                return
            }
            val stats = runCatching { TProxyService.TProxyGetStats() }.getOrNull()
            if (stats != null && stats.size >= 4) {
                AgentEventBus.publish("network", "vpn_tunnel_counters", null,
                    JSONObject()
                        .put("package_name", gamePackage)
                        .put("source", "hev_socks5_tunnel")
                        .put("granularity", "per_app_tunnel_packets_and_bytes")
                        .put("tx_packets_cumulative", stats[0])
                        .put("tx_bytes_cumulative", stats[1])
                        .put("rx_packets_cumulative", stats[2])
                        .put("rx_bytes_cumulative", stats[3]))
            }
            packetAnalyzer.drainObservations().forEach { observation ->
                AgentEventBus.publish("network", "packet_flow_observation", null, observation)
            }
            val dropped = runCatching { TProxyService.TProxyGetTapDroppedPackets() }.getOrDefault(0L)
            if (dropped > lastTapDropped) {
                AgentEventBus.publish("network", "packet_tap_overflow", null,
                    JSONObject()
                        .put("package_name", gamePackage)
                        .put("dropped_packets_cumulative", dropped)
                        .put("dropped_packets_delta", dropped - lastTapDropped))
                lastTapDropped = dropped
            }
            handler.postDelayed(this, 5_000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        return super.onBind(intent)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopTunnel()
            ACTION_START -> {
                if (!tunnelStarted && !startupExecutor.isShutdown) {
                    if (Build.VERSION.SDK_INT >= 34) {
                        startForeground(
                            NOTIFICATION_ID,
                            buildNotification(),
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                        )
                    } else {
                        startForeground(NOTIFICATION_ID, buildNotification())
                    }
                    startupExecutor.execute { startTunnel() }
                }
            }
            else -> stopSelf(startId)
        }
        return Service.START_NOT_STICKY
    }

    @Synchronized
    private fun startTunnel() {
        if (tunnelStarted || stopping.get()) return
        stopping.set(false)
        gamePackage = getSharedPreferences("worker", MODE_PRIVATE)
            .getString("selected_game_package", "com.global.ztmslg")
            .orEmpty().ifBlank { "com.global.ztmslg" }

        if (gamePackage == packageName) {
            failStart("worker_package_selected")
            return
        }
        try {
            packageManager.getApplicationInfo(gamePackage, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            failStart("selected_game_not_installed")
            return
        }
        if (VpnService.prepare(this) != null) {
            failStart("android_vpn_consent_required")
            return
        }

        try {
            val serverConfig = File(filesDir, "pns-local-socks5.yml")
            serverConfig.writeText(
                "main:\n" +
                    "  workers: 2\n" +
                    "  port: $SOCKS_PORT\n" +
                    "  listen-address: '127.0.0.1'\n" +
                    "  udp-port: 0\n" +
                    "  udp-listen-address: '127.0.0.1'\n" +
                    "  listen-ipv6-only: false\n" +
                    "  domain-address-type: unspec\n" +
                    "misc:\n" +
                    "  log-level: warn\n"
            )
            if (!PnsSocks5Server.Socks5StartService(serverConfig.absolutePath)) {
                throw IllegalStateException("local_socks5_start_failed")
            }
            serverStarted = true
            val serverDeadline = SystemClock.elapsedRealtime() + 3_000L
            var serverReady = false
            while (SystemClock.elapsedRealtime() < serverDeadline && !serverReady) {
                serverReady = runCatching {
                    Socket().use { socket ->
                        socket.connect(InetSocketAddress("127.0.0.1", SOCKS_PORT), 150)
                    }
                    true
                }.getOrDefault(false)
                if (!serverReady) Thread.sleep(100L)
            }
            if (!serverReady) throw IllegalStateException("local_socks5_listener_not_ready")

            val builder = Builder()
                .setSession("PNS Sentinel — game network diagnostics")
                .setMtu(1500)
                .addAddress("198.18.0.1", 32)
                .addAddress("fc00::1", 128)
                .addRoute("0.0.0.0", 0)
                .addRoute("::", 0)
                .addAllowedApplication(gamePackage)

            val connectivity = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
            val active = connectivity.activeNetwork
            val dns = active?.let { connectivity.getLinkProperties(it)?.dnsServers }.orEmpty()
            var dnsAdded = false
            dns.forEach { address ->
                if (address is Inet4Address || address is Inet6Address) {
                    builder.addDnsServer(address)
                    dnsAdded = true
                }
            }
            if (!dnsAdded) builder.addDnsServer("1.1.1.1")

            val established = builder.establish()
                ?: throw IllegalStateException("vpn_establish_failed")
            tun = established

            val tunnelConfig = File(filesDir, "pns-tun2socks.yml")
            tunnelConfig.writeText(
                "tunnel:\n" +
                    "  name: tun0\n" +
                    "  mtu: 1500\n" +
                    "  ipv4: 198.18.0.1\n" +
                    "  ipv6: 'fc00::1'\n" +
                    "  icmp: 'off'\n" +
                    "socks5:\n" +
                    "  port: $SOCKS_PORT\n" +
                    "  address: 127.0.0.1\n" +
                    "  udp: 'udp'\n" +
                    "misc:\n" +
                    "  log-level: warn\n"
            )
            if (!TProxyService.TProxyStartService(tunnelConfig.absolutePath, established.fd)) {
                throw IllegalStateException("tun2socks_start_failed")
            }
            tunnelStarted = true
            Thread.sleep(150L)
            if (!TProxyService.TProxyIsRunning()) {
                throw IllegalStateException("tun2socks_worker_exited_during_start")
            }
            AgentEventBus.publish("network", "per_app_vpn_started", null,
                JSONObject()
                    .put("package_name", gamePackage)
                    .put("forwarder", "local_socks5_direct")
                    .put("routing", "selected_game_package_only")
                    .put("payload_storage", "disabled"))
            lastTapDropped = 0L
            handler.postDelayed(packetPoll, 500L)
            handler.postDelayed(statsPoll, 2_000L)
        } catch (error: Throwable) {
            AgentEventBus.publish("network", "per_app_vpn_start_failed", null,
                JSONObject()
                    .put("package_name", gamePackage)
                    .put("error_class", error.javaClass.simpleName))
            stopTunnel()
        }
    }

    private fun failStart(reason: String) {
        AgentEventBus.publish("network", "per_app_vpn_start_blocked", null,
            JSONObject().put("package_name", gamePackage).put("reason", reason))
        stopTunnel()
    }

    @Synchronized
    private fun stopTunnel() {
        if (!stopping.compareAndSet(false, true) && tun == null && !serverStarted) {
            stopSelf()
            return
        }
        handler.removeCallbacks(statsPoll)
        handler.removeCallbacks(packetPoll)
        if (tunnelStarted) {
            runCatching { TProxyService.TProxyStopService() }
            tunnelStarted = false
        }
        runCatching { tun?.close() }
        tun = null
        if (serverStarted) {
            runCatching { PnsSocks5Server.Socks5StopService() }
            serverStarted = false
        }
        packetAnalyzer.clear()
        analysisThread.quitSafely()
        AgentEventBus.publish("network", "per_app_vpn_stopped", null,
            JSONObject().put("package_name", gamePackage))
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        stopTunnel()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopTunnel()
        startupExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL_ID,
                "PNS Sentinel network diagnostics",
                NotificationManager.IMPORTANCE_LOW
            ))
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("PNS Sentinel network diagnostics")
            .setContentText("Перенаправление включено только для выбранной игры")
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setOngoing(true)
            .build()
    }
}
