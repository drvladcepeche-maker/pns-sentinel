package com.psurvival.worker

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Client for the new PnS Orchestrator Worker API.
 * The one-time enrollment credential is never persisted. The returned worker token
 * is encrypted with an Android Keystore AES-GCM key before it reaches preferences.
 */
internal object PnsWorkerClient {
    private const val ENDPOINT =
        "https://xevqbgjtxuveeqaiacvm.supabase.co/functions/v1/pns-worker"
    private const val PREFS = "worker"
    private const val KEY_ALIAS = "pns_worker_token_aes_gcm_v1"
    private const val TOKEN_CIPHER = "pns_token_ciphertext"
    private const val TOKEN_IV = "pns_token_iv"

    data class Enrollment(val workerId: String)

    fun enroll(context: Context, pairingCode: String): Enrollment {
        // Verify Keystore availability before consuming the one-time server code.
        getOrCreateKey()
        val code = pairingCode.trim()
        require(code.matches(Regex("^pnsp_[A-Za-z0-9_-]{40,100}$"))) {
            "Код сопряжения имеет неверный формат"
        }
        val body = JSONObject()
            .put("action", "enroll")
            .put("pairing_code", code)
            .put("capabilities", capabilities())
        val response = request(null, body)
        val workerId = response.optString("worker_id").trim()
        val token = response.optString("token")
        require(workerId.startsWith("pns_android_") && token.matches(Regex("^pnsw_[A-Za-z0-9_-]{40,100}$"))) {
            "Сервер вернул некорректные данные регистрации"
        }
        storeToken(context, workerId, token)
        return Enrollment(workerId)
    }


    fun planDailyQuests(token: String, observations: org.json.JSONArray): org.json.JSONArray {
        val response = request(
            token,
            JSONObject()
                .put("action", "plan_daily_quests")
                .put("observations", observations)
        )
        return response.optJSONArray("plan")
            ?: throw IllegalStateException("Orchestrator did not return a daily quest plan")
    }

    fun capabilities(): JSONObject = JSONObject()
        .put("platform", "android")
        .put("client", "psurvival-worker")
        .put("protocol", "pns-worker-v0.1")
        .put("read_only", false)
        .put("bounded_claims_only", false)
        .put("scenarios", org.json.JSONArray()
            .put("screen_snapshot")
            .put("city_check")
            .put("quests_overview")
            .put("daily_quests")
            .put("events_overview")
            .put("heroes_overview")
            .put("world_map_overview")
            .put("shooter_camp_roundtrip")
            .put("daily_quests_autonomous"))

    fun workerId(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString("pns_worker_id", "").orEmpty()

    fun token(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val encoded = prefs.getString(TOKEN_CIPHER, null) ?: return null
        val ivEncoded = prefs.getString(TOKEN_IV, null) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                GCMParameterSpec(128, Base64.decode(ivEncoded, Base64.NO_WRAP))
            )
            String(cipher.doFinal(Base64.decode(encoded, Base64.NO_WRAP)), Charsets.UTF_8)
                .takeIf { it.matches(Regex("^pnsw_[A-Za-z0-9_-]{40,100}$")) }
        }.getOrNull()
    }

    fun request(token: String?, body: JSONObject): JSONObject {
        val connection = URL(ENDPOINT).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 25_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            if (!token.isNullOrBlank()) {
                connection.setRequestProperty("Authorization", "Bearer $token")
            }
            connection.outputStream.use {
                it.write(body.toString().toByteArray(Charsets.UTF_8))
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val parsed = runCatching { JSONObject(raw) }.getOrNull()
                ?: throw IllegalStateException("PnS Worker API вернул некорректный ответ (HTTP $code)")
            if (code !in 200..299 || !parsed.optBoolean("ok")) {
                val error = parsed.optString("error").take(80)
                throw IllegalStateException(
                    if (error.isNotBlank()) "PnS Worker API: $error (HTTP $code)"
                    else "PnS Worker API: HTTP $code"
                )
            }
            return parsed
        } finally {
            connection.disconnect()
        }
    }

    private fun storeToken(context: Context, workerId: String, token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("pns_worker_id", workerId)
            .putString(TOKEN_CIPHER, Base64.encodeToString(encrypted, Base64.NO_WRAP))
            .putString(TOKEN_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .commit()
        check(saved) { "Не удалось сохранить зашифрованный токен PnS Worker" }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            "AndroidKeyStore"
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }
}
