package com.psurvival.worker

import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Process
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/** Read-only installed game APK inventory and per-UID byte counters. */
internal object InstalledGameRuntimeSnapshot {
    fun capture(context: Context, packageName: String): JSONObject {
        require(packageName.isNotBlank()) { "Game package is blank" }
        val pm = context.packageManager
        val packageInfo = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
        }
        val appInfo = packageInfo.applicationInfo
            ?: throw IllegalStateException("ApplicationInfo unavailable for $packageName")
        val paths = buildList {
            appInfo.sourceDir?.takeIf { it.isNotBlank() }?.let(::add)
            appInfo.splitSourceDirs?.filterNotNull()?.filter { it.isNotBlank() }?.let(::addAll)
        }.distinct().sorted()
        require(paths.isNotEmpty()) { "No installed APK paths found for $packageName" }
        val files = paths.map { path ->
            val file = File(path)
            require(file.isFile && file.canRead()) { "Installed APK is not readable: $path" }
            JSONObject().put("path", path).put("bytes", file.length())
                .put("last_modified", file.lastModified())
        }
        val versionCode = if (Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode else {
            @Suppress("DEPRECATION")
            packageInfo.versionCode.toLong()
        }
        val prefs = context.getSharedPreferences("game_runtime_inventory", Context.MODE_PRIVATE)
        val cachedEntries = runCatching {
            JSONArray(prefs.getString("sha256_by_component", "[]"))
        }.getOrDefault(JSONArray())
        val cachedByPath = mutableMapOf<String, JSONObject>()
        for (index in 0 until cachedEntries.length()) {
            val entry = cachedEntries.optJSONObject(index) ?: continue
            val cachedPath = entry.optString("path")
            if (cachedPath.isNotBlank()) cachedByPath[cachedPath] = entry
        }

        val hashes = JSONArray()
        val nextCache = JSONArray()
        paths.forEach { path ->
            val file = File(path)
            val bytes = file.length()
            val lastModified = file.lastModified()
            val cached = cachedByPath[path]
            val cachedHash = cached?.optString("sha256").orEmpty()
            // Re-hash only the APK component whose path, size, or modification time changed.
            // The large asset split is therefore not re-read after an unrelated split update.
            val hash = if (cached != null && cached.optLong("bytes", -1L) == bytes &&
                cached.optLong("last_modified", -1L) == lastModified &&
                cachedHash.matches(Regex("[0-9a-f]{64}"))) {
                cachedHash
            } else {
                sha256(file)
            }
            nextCache.put(JSONObject()
                .put("path", path)
                .put("bytes", bytes)
                .put("last_modified", lastModified)
                .put("sha256", hash))
            // Do not disclose Android's private /data/app install path in uploaded evidence.
            hashes.put(JSONObject().put("component", file.name).put("sha256", hash))
        }
        prefs.edit().putString("sha256_by_component", nextCache.toString()).apply()
        val uid = appInfo.uid
        val network = readPerUidNetworkStats(context, uid)
        val inventory = JSONArray()
        files.forEach { inventory.put(it) }
        val snapshot = JSONObject()
            .put("package", packageName).put("uid", uid)
            .put("version_name", packageInfo.versionName ?: "")
            .put("version_code", versionCode).put("last_update_time", packageInfo.lastUpdateTime)
            .put("apk_components", inventory).put("apk_sha256", hashes)
            .put("network_counters", network)
            .put("captured_at", System.currentTimeMillis())
        AgentEventBus.publishRuntimeSnapshot(snapshot)
        return snapshot
    }

    private fun readPerUidNetworkStats(context: Context, uid: Int): JSONObject {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val usageAllowed = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        ) == AppOpsManager.MODE_ALLOWED
        if (!usageAllowed) {
            return JSONObject()
                .put("rx_bytes_cumulative", JSONObject.NULL)
                .put("tx_bytes_cumulative", JSONObject.NULL)
                .put("rx_packets_cumulative", JSONObject.NULL)
                .put("tx_packets_cumulative", JSONObject.NULL)
                .put("source", "network_stats_manager")
                .put("status", "usage_access_required")
                .put("granularity", "per_uid_bytes_and_packets")
        }
        val manager = context.getSystemService(Context.NETWORK_STATS_SERVICE) as NetworkStatsManager
        val totals = longArrayOf(0L, 0L, 0L, 0L)
        val now = System.currentTimeMillis()
        val networkTypes = listOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)
        var successfulNetworks = 0
        networkTypes.forEach { networkType ->
            var stats: NetworkStats? = null
            try {
                stats = manager.queryDetailsForUid(networkType, null, 0L, now, uid)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    if (!stats.getNextBucket(bucket)) break
                    totals[0] += bucket.rxBytes
                    totals[1] += bucket.txBytes
                    totals[2] += bucket.rxPackets
                    totals[3] += bucket.txPackets
                }
                successfulNetworks++
            } catch (_: SecurityException) {
                // Usage Access can be revoked while the Worker is running.
            } catch (_: RuntimeException) {
                // Some Android builds do not expose one transport's historical buckets.
            } finally {
                runCatching { stats?.close() }
            }
        }
        return JSONObject()
            .put("rx_bytes_cumulative", totals[0])
            .put("tx_bytes_cumulative", totals[1])
            .put("rx_packets_cumulative", totals[2])
            .put("tx_packets_cumulative", totals[3])
            .put("source", "network_stats_manager")
            .put("status", if (successfulNetworks > 0) "ok" else "unavailable")
            .put("successful_network_types", successfulNetworks)
            .put("granularity", "per_uid_bytes_and_packets_retained_history")
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
