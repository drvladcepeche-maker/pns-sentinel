package com.psurvival.dpc

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.app.KeyguardManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var pin: EditText
    private lateinit var confirmIrreversible: CheckBox
    private val dpm by lazy { getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager }
    private val admin by lazy { ComponentName(this, OsirisDeviceAdminReceiver::class.java) }
    private val prefs by lazy { getSharedPreferences("escrow_state", MODE_PRIVATE) }

    companion object {
        private const val KEY_ALIAS = "osiris_ps_dpc_escrow_aes"
        private const val TOKEN_KEY = "encrypted_token"
        private const val CONFIRM_REQUEST = 701
        private const val BOOT_FLAG = DevicePolicyManager.RESET_PASSWORD_DO_NOT_ASK_CREDENTIALS_ON_BOOT
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 28, 32, 28)
        }
        root.addView(TextView(this).apply {
            text = "P&S — автономная загрузка"
            textSize = 23f
        })
        root.addView(TextView(this).apply {
            text = "Это отдельный управляющий компонент. Он не вводит PIN в Keyguard и не отправляет его на Debian. Сначала устройство должно быть назначено Device Owner через ADB."
            textSize = 14f
        })
        root.addView(Button(this).apply {
            text = "Проверить статус Device Owner"
            setOnClickListener { refreshStatus() }
        }, match())
        root.addView(Button(this).apply {
            text = "Создать escrow token и запросить штатное подтверждение"
            setOnClickListener { provisionTokenAndConfirm() }
        }, match())
        root.addView(Button(this).apply {
            text = "Проверить активность escrow token"
            setOnClickListener { refreshStatus() }
        }, match())
        root.addView(TextView(this).apply {
            text = "Для сохранения существующего PIN введи его ниже. Он используется только в памяти для вызова Android API и не сохраняется."
            textSize = 14f
        })
        pin = EditText(this).apply {
            hint = "Текущий PIN экрана"
            inputType = 2
            setSingleLine(true)
        }
        root.addView(pin, match())
        confirmIrreversible = CheckBox(this).apply {
            text = "Подтверждаю необратимую политику: не запрашивать credentials при загрузке. Отмена — только factory reset."
        }
        root.addView(confirmIrreversible, match())
        root.addView(Button(this).apply {
            text = "Сохранить текущий PIN и включить boot policy"
            setOnClickListener { applyBootPolicy() }
        }, match())
        status = TextView(this).apply { textSize = 14f }
        root.addView(status, match())
        setContentView(root)
        refreshStatus()
    }

    private fun provisionTokenAndConfirm() {
        if (!dpm.isDeviceOwnerApp(packageName)) {
            status.text = "ОШИБКА: приложение не назначено Device Owner. Политики не менялись."
            return
        }
        try {
            val token = ByteArray(32).also { SecureRandom().nextBytes(it) }
            if (!dpm.setResetPasswordToken(admin, token)) {
                status.text = "Android отклонил setResetPasswordToken()."
                return
            }
            saveEncryptedToken(token)
            val keyguard = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            val intent = keyguard.createConfirmDeviceCredentialIntent(
                "Подтверждение escrow token",
                "Подтверди текущий PIN штатным системным экраном, чтобы активировать токен."
            )
            if (intent == null) {
                status.text = "Системный экран подтверждения недоступен. Проверь isResetPasswordTokenActive."
                return
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, CONFIRM_REQUEST)
            status.text = "Ожидается штатное подтверждение владельца. До подтверждения токен не считается активным."
        } catch (e: Exception) {
            status.text = "Ошибка подготовки токена: ${e.javaClass.simpleName}"
        }
    }

    @Deprecated("Legacy activity result callback retained for broad Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == CONFIRM_REQUEST) {
            status.text = if (resultCode == RESULT_OK && dpm.isResetPasswordTokenActive(admin)) {
                "ESCROW_ACTIVE: Android подтвердил активацию токена."
            } else {
                "Токен не активирован. Не перезагружай устройство до повторной активации."
            }
        }
    }

    private fun applyBootPolicy() {
        if (!dpm.isDeviceOwnerApp(packageName)) {
            status.text = "ОШИБКА: нет Device Owner."
            return
        }
        if (!dpm.isResetPasswordTokenActive(admin)) {
            status.text = "ОШИБКА: escrow token не активен."
            return
        }
        if (!confirmIrreversible.isChecked) {
            status.text = "Сначала отметь явное подтверждение необратимой политики."
            return
        }
        val currentPin = pin.text.toString()
        if (currentPin.isBlank()) {
            status.text = "Для сохранения PIN введи текущий PIN. Он не будет сохранён."
            return
        }
        val token = runCatching { loadEncryptedToken() }.getOrElse {
            status.text = "Не удалось расшифровать escrow token."
            return
        }
        try {
            val applied = dpm.resetPasswordWithToken(admin, currentPin, token, BOOT_FLAG)
            pin.text.clear()
            status.text = if (applied) {
                "BOOT_POLICY_APPLIED: Android API принял текущий PIN и флаг. Нужен отдельный согласованный reboot test; это ещё не доказывает CE unlock на Xiaomi."
            } else {
                "Android отклонил PIN или политику. Никакого успеха не заявлено."
            }
        } catch (e: Exception) {
            pin.text.clear()
            status.text = "Ошибка Android API: ${e.javaClass.simpleName}"
        } finally {
            token.fill(0)
        }
    }

    private fun refreshStatus() {
        val owner = dpm.isDeviceOwnerApp(packageName)
        val active = if (owner) runCatching { dpm.isResetPasswordTokenActive(admin) }.getOrDefault(false) else false
        status.text = "Device Owner: ${if (owner) "YES" else "NO"}\nEscrow token active: ${if (active) "YES" else "NO"}\nBoot flag applied: статус требует device-side policy verification."
    }

    private fun saveEncryptedToken(token: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(token)
        val packed = cipher.iv + encrypted
        prefs.edit().putString(TOKEN_KEY, Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
    }

    private fun loadEncryptedToken(): ByteArray {
        val packed = Base64.decode(prefs.getString(TOKEN_KEY, null) ?: error("No token"), Base64.NO_WRAP)
        require(packed.size > 12)
        val iv = packed.copyOfRange(0, 12)
        val encrypted = packed.copyOfRange(12, packed.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(encrypted)
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun match() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )
}
