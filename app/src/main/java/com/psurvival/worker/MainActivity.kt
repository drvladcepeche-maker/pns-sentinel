package com.psurvival.worker

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.ScrollView
import android.widget.TextView
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import org.json.JSONObject

private data class GameTarget(val label: String, val packageName: String) {
    override fun toString(): String = "$label  ·  $packageName"
}

class MainActivity : Activity() {
    private lateinit var pairingCode: EditText
    private lateinit var workerInfo: TextView
    private lateinit var status: TextView
    private lateinit var gameTargetSpinner: Spinner
    private lateinit var gameAdapter: ArrayAdapter<GameTarget>
    private var gameTargets: List<GameTarget> = emptyList()

    private val defaultGamePackage = "com.global.ztmslg"
    private var recordedStepsRefresh: (() -> Unit)? = null

    private fun refreshRecordedSteps() { recordedStepsRefresh?.invoke() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("worker", MODE_PRIVATE)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 28, 32, 28)
        }
        root.addView(TextView(this).apply {
            text = "PNS Sentinel Worker"
            textSize = 24f
        })
        root.addView(TextView(this).apply {
            text = "Введи одноразовый код сопряжения, выданный PNS Sentinel. Токен устройства будет получен автоматически и сохранён локально."
            textSize = 14f
        })
        pairingCode = EditText(this).apply {
            hint = "Код сопряжения pnsp_…"
            setSingleLine(true)
            setText("")
        }
        root.addView(pairingCode, matchWidth())
        root.addView(Button(this).apply {
            text = "Сопрячь устройство с PNS Sentinel"
            setOnClickListener { pairWithSentinel() }
        }, matchWidth())
        workerInfo = TextView(this).apply {
            val savedId = prefs.getString("worker_id", "").orEmpty()
            text = if (savedId.isBlank()) "Worker ещё не сопряжён" else "Текущий Worker ID: $savedId"
            textSize = 12f
            setTextIsSelectable(true)
        }
        root.addView(workerInfo, matchWidth())

        root.addView(TextView(this).apply {
            text = "Экземпляр игры"
            textSize = 20f
        }, matchWidth())
        root.addView(TextView(this).apply {
            text = "Выбери оригинал или клон. Выбор сохраняется и используется также для удалённых заданий запуска игры."
            textSize = 14f
        }, matchWidth())

        gameTargetSpinner = Spinner(this)
        gameTargets = discoverGameTargets()
        gameAdapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, gameTargets).also {
            it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        gameTargetSpinner.adapter = gameAdapter
        val savedTarget = prefs.getString("selected_game_package", defaultGamePackage).orEmpty()
        val selectedIndex = gameTargets.indexOfFirst { it.packageName == savedTarget }
            .takeIf { it >= 0 }
            ?: gameTargets.indexOfFirst { it.packageName == defaultGamePackage }.coerceAtLeast(0)
        gameTargetSpinner.setSelection(selectedIndex)
        root.addView(gameTargetSpinner, matchWidth())
        gameTargetSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                gameTargets.getOrNull(position)?.let { target ->
                    prefs.edit().putString("selected_game_package", target.packageName).apply()
                    status.text = "Выбран экземпляр игры: ${target.label} (${target.packageName})"
                }
            }
        }
        root.addView(Button(this).apply {
            text = "Обновить список оригинала и клона"
            setOnClickListener {
                val previous = selectedGamePackage()
                gameTargets = discoverGameTargets()
                gameAdapter.clear()
                gameAdapter.addAll(gameTargets)
                val index = gameTargets.indexOfFirst { it.packageName == previous }
                    .takeIf { it >= 0 }
                    ?: gameTargets.indexOfFirst { it.packageName == defaultGamePackage }.coerceAtLeast(0)
                gameTargetSpinner.setSelection(index)
                status.text = "Найдено подходящих вариантов: ${gameTargets.size}. Если клон не появился, Android может изолировать его в отдельном профиле."
            }
        }, matchWidth())
        root.addView(Button(this).apply {
            text = "Проверить, установлен ли выбранный экземпляр"
            setOnClickListener { status.text = checkGameInstalled() }
        }, matchWidth())
        root.addView(Button(this).apply {
            text = "Открыть выбранную игру — вход через Google"
            setOnClickListener {
                val result = launchGame()
                status.text = result ?: "Игра открыта. На её экране выбери штатный вход через Google и подтверди нужный аккаунт."
            }
        }, matchWidth())
        root.addView(Button(this).apply {
            text = "Открыть выбранную игру — вход по email"
            setOnClickListener {
                val result = launchGame()
                status.text = result ?: "Игра открыта. На её экране выбери вход по email и введи данные непосредственно в игре."
            }
        }, matchWidth())

        root.addView(TextView(this).apply {
            text = "Запись действий в сценарий"
            textSize = 20f
        }, matchWidth())
        root.addView(TextView(this).apply {
            text = "Запись сохраняет нажатия, которые Android передаёт службе доступности, в координаты относительно экрана. Запускай запись, перейди в игру и выполняй нужные действия вручную, затем останови запись и скопируй JSON. Пароли и поля ввода не записываются. Если игра рисует интерфейс Unity без доступных узлов, Android может не сообщать о нажатиях — тогда сценарий останется пустым."
            textSize = 14f
        }, matchWidth())
        root.addView(Button(this).apply {
            text = "Начать новую запись"
            setOnClickListener {
                prefs.edit()
                    .putBoolean("record_game_actions", true)
                    .putString("recorded_game_steps", "[]")
                    .remove("record_last_event_time")
                    .apply()
                status.text = "Запись включена. Перейди в выбранную игру и выполни нужные действия."
                refreshRecordedSteps()
            }
        }, matchWidth())
        root.addView(Button(this).apply {
            text = "Остановить запись"
            setOnClickListener {
                prefs.edit().putBoolean("record_game_actions", false).remove("record_last_event_time").apply()
                status.text = "Запись остановлена."
                refreshRecordedSteps()
            }
        }, matchWidth())
        root.addView(Button(this).apply {
            text = "Обновить JSON сценария"
            setOnClickListener { refreshRecordedSteps() }
        }, matchWidth())
        root.addView(Button(this).apply {
            text = "Скопировать JSON сценария"
            setOnClickListener {
                val json = prefs.getString("recorded_game_steps", "[]").orEmpty()
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("PNS Sentinel Worker recorded scenario", json))
                status.text = "JSON сценария скопирован. Его можно передать боту как daily_steps после проверки."
                refreshRecordedSteps()
            }
        }, matchWidth())
        root.addView(Button(this).apply {
            text = "Скопировать команду для Telegram"
            setOnClickListener {
                val json = prefs.getString("recorded_game_steps", "[]").orEmpty()
                val steps = runCatching { org.json.JSONArray(json) }.getOrNull()
                if (steps == null || steps.length() == 0) {
                    status.text = "Сценарий пуст: сначала запиши игровые действия."
                } else {
                    val command = "/set daily_steps $json"
                    val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("PNS Sentinel Worker Telegram command", command))
                    status.text = "Команда /set daily_steps скопирована. Проверь сценарий перед отправкой боту."
                }
            }
        }, matchWidth())
        val recordingOutput = TextView(this).apply {
            textSize = 12f
            setTextIsSelectable(true)
            text = "Записанных шагов пока нет."
        }
        root.addView(recordingOutput, matchWidth())
        fun updateRecordingOutput() {
            val raw = prefs.getString("recorded_game_steps", "[]").orEmpty()
            val steps = runCatching { org.json.JSONArray(raw) }.getOrNull()
            recordingOutput.text = if (steps == null || steps.length() == 0) {
                "Записанных шагов пока нет. Учти: не все игровые интерфейсы передают нажатия в AccessibilityService."
            } else {
                "Записано шагов: ${steps.length()}\n" + runCatching {
                    org.json.JSONArray(raw).let { arr ->
                        val pretty = org.json.JSONArray()
                        for (i in 0 until arr.length()) pretty.put(arr.getJSONObject(i))
                        pretty.toString(2)
                    }
                }.getOrDefault(raw)
            }
        }
        // Keep the local function available to the buttons created above through a property callback.
        recordedStepsRefresh = { updateRecordingOutput() }
        updateRecordingOutput()

        root.addView(Button(this).apply {
            text = "Открыть настройки службы доступности"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }, matchWidth())

        root.addView(Button(this).apply {
            text = "Разрешить доступ к статистике трафика игры"
            setOnClickListener {
                runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                    .onFailure { status.text = "Не удалось открыть Usage Access: ${it.message}" }
            }
        }, matchWidth())
        root.addView(TextView(this).apply {
            text = "Сетевой канал диагностики"
            textSize = 20f
        }, matchWidth())
        root.addView(TextView(this).apply {
            text = "Канал перенаправляет трафик только выбранной игры через локальный SOCKS5-маршрутизатор. Остальные приложения и соединение Worker не перенаправляются. Запуск требует системного разрешения Android. На этом этапе передаются только счётчики туннеля, содержимое пакетов не сохраняется."
            textSize = 14f
        }, matchWidth())
        root.addView(Button(this).apply {
            text = "Запустить сетевой канал выбранной игры"
            setOnClickListener { requestNetworkDiagnostics() }
        }, matchWidth())
        root.addView(Button(this).apply {
            text = "Остановить сетевой канал"
            setOnClickListener {
                val stop = Intent(this@MainActivity, PnsNetworkVpnService::class.java)
                    .setAction(PnsNetworkVpnService.ACTION_STOP)
                startService(stop)
                status.text = "Отправлена команда остановки сетевого канала."
            }
        }, matchWidth())

        root.addView(Button(this).apply {
            text = "Проверить доступность API"
            setOnClickListener {
                Thread {
                    val result = runCatching {
                        val connection = URL("${BuildConfig.SUPABASE_URL}/functions/v1/pns-worker")
                            .openConnection() as HttpURLConnection
                        connection.requestMethod = "GET"
                        connection.connectTimeout = 8000
                        connection.readTimeout = 8000
                        connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                        val code = connection.responseCode
                        connection.disconnect()
                        "API ответил HTTP $code"
                    }.getOrElse { "Ошибка API: ${it.message}" }
                    runOnUiThread { status.text = result }
                }.start()
            }
        }, matchWidth())
        status = TextView(this).apply {
            text = "Исполнитель запускается только после включения службы доступности."
            textSize = 14f
        }
        root.addView(status, matchWidth())
        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        }
        setContentView(scrollView)
    }

    private fun requestNetworkDiagnostics() {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NETWORK_NOTIFICATION_REQUEST_CODE)
            return
        }
        val target = selectedGamePackage()
        if (target == packageName) {
            status.text = "Нельзя перенаправлять сам Worker через его диагностический туннель."
            return
        }
        val permission = VpnService.prepare(this)
        if (permission != null) {
            startActivityForResult(permission, NETWORK_VPN_REQUEST_CODE)
        } else {
            startNetworkDiagnosticsService()
        }
    }

    private fun startNetworkDiagnosticsService() {
        val intent = Intent(this, PnsNetworkVpnService::class.java)
            .setAction(PnsNetworkVpnService.ACTION_START)
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
            status.text = "Запрос запуска сетевого канала отправлен. Android покажет постоянное уведомление при активном туннеле."
        } catch (error: Exception) {
            status.text = "Не удалось запустить сетевой канал: ${error.message}"
        }
    }

    @Deprecated("Uses the Android runtime permission result contract")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != NETWORK_NOTIFICATION_REQUEST_CODE) return
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            requestNetworkDiagnostics()
        } else {
            status.text = "Для сетевого канала требуется разрешение уведомлений: оно обеспечивает видимый статус активного VPN."
        }
    }

    @Deprecated("Uses the Android VPN consent activity result contract")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != NETWORK_VPN_REQUEST_CODE) return
        if (resultCode == Activity.RESULT_OK) {
            startNetworkDiagnosticsService()
        } else {
            status.text = "Разрешение Android на VPN не предоставлено; сетевой канал не запускался."
        }
    }

    private fun pairWithSentinel() {
        val code = pairingCode.text.toString().trim()
        if (!Regex("^pnsp_[0-9a-f]{24}$").matches(code)) {
            status.text = "Код должен иметь формат pnsp_ и 24 шестнадцатеричных символа."
            return
        }
        val gamePackage = selectedGamePackage()
        val prefs = getSharedPreferences("worker", MODE_PRIVATE)
        pairingCode.isEnabled = false
        status.text = "Выполняется одноразовое сопряжение…"
        Thread {
            val workerId = "pns_android_${UUID.randomUUID()}"
            val capabilities = JSONObject()
                .put("protocol", "pns-worker/0.1")
                .put("app_version", BuildConfig.VERSION_NAME)
                .put("game_package", gamePackage)
                .put("features", org.json.JSONArray()
                    .put("task_claim")
                    .put("task_heartbeat")
                    .put("task_report")
                    .put("ui_snapshot")
                    .put("screenshot_ocr"))
            val body = JSONObject()
                .put("action", "enroll")
                .put("pairing_code", code)
                .put("worker_id", workerId)
                .put("capabilities", capabilities)
            val result = runCatching {
                val connection = URL("${BuildConfig.SUPABASE_URL}/functions/v1/pns-worker")
                    .openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = "POST"
                    connection.connectTimeout = 10_000
                    connection.readTimeout = 20_000
                    connection.doOutput = true
                    connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val codeStatus = connection.responseCode
                    val stream = if (codeStatus in 200..299) connection.inputStream else connection.errorStream
                    val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                    val parsed = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
                    if (codeStatus !in 200..299 || !parsed.optBoolean("ok")) {
                        val error = parsed.optString("error").ifBlank { "HTTP $codeStatus" }
                        throw IllegalStateException("Сопряжение отклонено: $error")
                    }
                    val returnedId = parsed.optString("worker_id")
                    val workerToken = parsed.optString("worker_token")
                    if (returnedId != workerId || !PnsWorkerTokenValidator.isNewEnrollmentToken(workerToken)) {
                        throw IllegalStateException("Сервер вернул некорректные данные Worker")
                    }
                    prefs.edit()
                        .putString("worker_id", returnedId)
                        .putString("token", workerToken)
                        .putString("selected_game_package", gamePackage)
                        .apply()
                    "Сопряжение завершено. Worker ID: $returnedId. Включи службу доступности, если она ещё выключена."
                } finally {
                    connection.disconnect()
                }
            }.getOrElse { "Ошибка сопряжения: ${it.message ?: "неизвестная ошибка"}" }
            runOnUiThread {
                pairingCode.isEnabled = true
                if (result.startsWith("Сопряжение завершено")) {
                    pairingCode.setText("")
                    workerInfo.text = "Текущий Worker ID: ${prefs.getString("worker_id", "").orEmpty()}"
                }
                status.text = result
            }
        }.start()
    }

    private fun discoverGameTargets(): List<GameTarget> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(launcherIntent, 0)
            .mapNotNull { resolveInfo ->
                val activityInfo = resolveInfo.activityInfo ?: return@mapNotNull null
                val packageName = activityInfo.packageName
                val label = resolveInfo.loadLabel(packageManager)?.toString().orEmpty()
                val normalized = label.lowercase(java.util.Locale.ROOT)
                val isGame = packageName == defaultGamePackage ||
                    packageName.contains("ztmslg", ignoreCase = true) ||
                    (normalized.contains("puzzle") && normalized.contains("survival")) ||
                    (normalized.contains("пазл") && normalized.contains("выжив"))
                if (isGame) GameTarget(label.ifBlank { packageName }, packageName) else null
            }
            .distinctBy { it.packageName }
            .sortedWith(compareBy<GameTarget> { it.packageName != defaultGamePackage }.thenBy { it.label })
            .ifEmpty { listOf(GameTarget("Puzzles & Survival (пакет по умолчанию)", defaultGamePackage)) }
    }

    private fun selectedGamePackage(): String {
        return gameTargets.getOrNull(gameTargetSpinner.selectedItemPosition)?.packageName
            ?: getSharedPreferences("worker", MODE_PRIVATE)
                .getString("selected_game_package", defaultGamePackage).orEmpty()
    }

    private fun checkGameInstalled(): String {
        val packageName = selectedGamePackage()
        return try {
            packageManager.getPackageInfo(packageName, 0)
            "Выбранный экземпляр обнаружен: $packageName"
        } catch (_: PackageManager.NameNotFoundException) {
            "Выбранный экземпляр не обнаружен: $packageName. Обнови список и проверь, виден ли клон Android."
        } catch (error: Exception) {
            "Не удалось проверить игру: ${error.message}"
        }
    }

    private fun launchGame(): String? {
        val packageName = selectedGamePackage()
        val launch = packageManager.getLaunchIntentForPackage(packageName)
            ?: return checkGameInstalled()
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            startActivity(launch)
            null
        } catch (error: Exception) {
            "Не удалось открыть игру: ${error.message}"
        }
    }

    companion object {
        private const val NETWORK_VPN_REQUEST_CODE = 7401
        private const val NETWORK_NOTIFICATION_REQUEST_CODE = 7402
    }

    private fun matchWidth() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )
}
