package com.psurvival.worker

import android.content.Context
import android.net.TrafficStats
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
        val signature = buildString {
            append(packageName).append('|').append(versionCode).append('|')
            append(packageInfo.lastUpdateTime).append('|')
            files.forEach {
                append(it.optString("path")).append(':').append(it.optLong("bytes"))
                    .append(':').append(it.optLong("last_modified")).append('|')
            }
        }
        val prefs = context.getSharedPreferences("game_runtime_inventory", Context.MODE_PRIVATE)
        val hashes = if (prefs.getString("signature", null) == signature) {
            runCatching { JSONArray(prefs.getString("sha256", "[]")) }.getOrDefault(JSONArray())
        } else {
            JSONArray().also { output ->
                paths.forEach { path ->
                    output.put(JSONObject().put("path", path).put("sha256", sha256(File(path))))
                }
                prefs.edit().putString("signature", signature)
                    .putString("sha256", output.toString()).apply()
            }
        }
        val uid = appInfo.uid
        val rx = TrafficStats.getUidRxBytes(uid).takeIf { it >= 0L }
        val tx = TrafficStats.getUidTxBytes(uid).takeIf { it >= 0L }
        val inventory = JSONArray()
        files.forEach { inventory.put(it) }
        return JSONObject()
            .put("package", packageName).put("uid", uid)
            .put("version_name", packageInfo.versionName ?: "")
            .put("version_code", versionCode).put("last_update_time", packageInfo.lastUpdateTime)
            .put("apk_components", inventory).put("apk_sha256", hashes)
            .put("network_counters", JSONObject()
                .put("rx_bytes_since_boot", rx ?: JSONObject.NULL)
                .put("tx_bytes_since_boot", tx ?: JSONObject.NULL)
                .put("source", "android_traffic_stats_uid")
                .put("granularity", "cumulative_bytes_not_packets"))
            .put("captured_at", System.currentTimeMillis())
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
