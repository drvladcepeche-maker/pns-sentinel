"use strict";
import {
  cleanRecoveryCallbackUrl,
  createPkcePair,
  parseRecoveryCallback,
  readPkceVerifier,
} from "./auth.js";

const CONFIG = Object.freeze({
  supabaseUrl: "https://xevqbgjtxuveeqaiacvm.supabase.co",
  publishableKey: "sb_publishable_SJMrOazzL4h91DQ2nQaeaQ_FRyGSP7Y",
});
const $ = (id) => document.getElementById(id);
const PKCE_VERIFIER_KEY = "pns_operator_recovery_code_verifier";
let session = null;
let cooldownUntil = Number(
  localStorage.getItem("pns_pairing_cooldown_until") || 0,
);
let countdownHandle = null;
let issueBusy = false;
let snapshotBusy = false;
let snapshotSubmitted = false;
let taskStatusBusy = false;
const DAILY_QUEST_DATE = new Intl.DateTimeFormat("en-CA", {
  timeZone: "Europe/Moscow",
}).format(new Date());
const DAILY_QUEST_STORAGE_KEY = "pns_daily_quests_redmi10c_" + DAILY_QUEST_DATE;
const DAILY_QUEST_IDEMPOTENCY_KEY = "pns-daily-quests-redmi10c-" +
  DAILY_QUEST_DATE;
let currentTaskId =
  localStorage.getItem(DAILY_QUEST_STORAGE_KEY + "_task_id") || "";
let dailyQuestBusy = false;
let dailyQuestSubmitted =
  localStorage.getItem(DAILY_QUEST_STORAGE_KEY + "_submitted") === "true";

function setStatus(id, message) {
  $(id).textContent = message;
}
function showLogin(message = "") {
  $("login-panel").classList.remove("hidden");
  $("operator-panel").classList.add("hidden");
  $("recovery-panel").classList.add("hidden");
  setStatus("login-status", message);
  session = null;
  $("pairing-code").textContent = "";
  $("pairing-result").classList.add("hidden");
}
function showRecovery(message = "") {
  $("login-panel").classList.add("hidden");
  $("operator-panel").classList.add("hidden");
  $("recovery-panel").classList.remove("hidden");
  setStatus("recovery-status", message);
  session = session || null;
}
function showOperator(email) {
  $("login-panel").classList.add("hidden");
  $("recovery-panel").classList.add("hidden");
  $("operator-panel").classList.remove("hidden");
  $("owner-email").textContent = email || "Активный владелец PNS Sentinel";
  updateCooldown();
  $("daily-quests-button").disabled = !session || dailyQuestSubmitted;
  $("check-task-button").disabled = !session || !currentTaskId;
  if (dailyQuestSubmitted) {
    setStatus(
      "daily-quests-status",
      "Задача на эту дату уже отправлена из этого браузера. Повтор не создаётся.",
    );
  }
}
function authMessage(payload) {
  const message = String(
    payload?.msg || payload?.message || payload?.error_description ||
      payload?.error || "",
  );
  if (/invalid login credentials/i.test(message)) {
    return "Неверный email или пароль. Если пароль забыт, запросите ссылку для восстановления.";
  }
  if (/email not confirmed/i.test(message)) {
    return "Email учётной записи не подтверждён.";
  }
  if (/too many requests|rate limit/i.test(message)) {
    return "Слишком много попыток. Повторите позже.";
  }
  if (/redirect.*not allowed|invalid redirect/i.test(message)) {
    return "Supabase Auth не разрешил адрес возврата. Требуется добавить адрес панели в Redirect URLs.";
  }
  return "Не удалось выполнить запрос Supabase Auth. Проверьте сеть и настройки Auth.";
}
async function readJson(response) {
  try {
    return await response.json();
  } catch {
    return {};
  }
}
function saveCooldown(timestamp) {
  cooldownUntil = timestamp;
  if (timestamp > Date.now()) {
    localStorage.setItem("pns_pairing_cooldown_until", String(timestamp));
  } else localStorage.removeItem("pns_pairing_cooldown_until");
  updateCooldown();
}
function updateCooldown() {
  if (countdownHandle !== null) {
    clearInterval(countdownHandle);
    countdownHandle = null;
  }
  const button = $("issue-button");
  if (!button) return;
  const tick = () => {
    const remaining = Math.max(0, cooldownUntil - Date.now());
    if (remaining <= 0) {
      cooldownUntil = 0;
      localStorage.removeItem("pns_pairing_cooldown_until");
      if (countdownHandle !== null) clearInterval(countdownHandle);
      countdownHandle = null;
      $("pairing-result").classList.add("hidden");
      setStatus("issue-status", "Можно запросить новый код привязки.");
      button.disabled = issueBusy || !session;
      return;
    }
    button.disabled = true;
    const seconds = Math.ceil(remaining / 1000);
    setStatus(
      "issue-status",
      "Повторная выдача будет доступна через " + Math.floor(seconds / 60) +
        ":" + String(seconds % 60).padStart(2, "0") + ".",
    );
  };
  tick();
  if (cooldownUntil > Date.now()) countdownHandle = setInterval(tick, 1000);
}
function setIssueBusy(value) {
  issueBusy = value;
  $("issue-button").disabled = value || !session || cooldownUntil > Date.now();
}
async function refreshSession() {
  if (!session) throw new Error("session_missing");
  if (Date.now() < session.expiresAt - 45000) return;
  const response = await fetch(
    CONFIG.supabaseUrl + "/auth/v1/token?grant_type=refresh_token",
    {
      method: "POST",
      headers: {
        "apikey": CONFIG.publishableKey,
        "content-type": "application/json",
      },
      body: JSON.stringify({ refresh_token: session.refreshToken }),
      cache: "no-store",
    },
  );
  const payload = await readJson(response);
  if (!response.ok || !payload.access_token || !payload.refresh_token) {
    session = null;
    throw new Error("session_expired");
  }
  session = {
    accessToken: payload.access_token,
    refreshToken: payload.refresh_token,
    expiresAt: Date.now() + Number(payload.expires_in || 3600) * 1000,
    email: payload.user?.email || session.email,
  };
}
async function operatorRequest(action, fields = {}) {
  await refreshSession();
  const response = await fetch(
    CONFIG.supabaseUrl + "/functions/v1/pns-sentinel",
    {
      method: "POST",
      headers: {
        "apikey": CONFIG.publishableKey,
        "authorization": "Bearer " + session.accessToken,
        "content-type": "application/json",
      },
      body: JSON.stringify({ ...fields, action }),
      cache: "no-store",
    },
  );
  return { response, payload: await readJson(response) };
}

async function refreshExistingTaskStatus() {
  if (!session || taskStatusBusy) return;
  if (!currentTaskId) {
    setStatus("task-status", "Нет сохранённой задачи для проверки.");
    $("check-task-button").disabled = true;
    return;
  }
  taskStatusBusy = true;
  $("check-task-button").disabled = true;
  setStatus("task-status", "Запрашиваю серверный статус существующей задачи…");
  try {
    const { response, payload } = await operatorRequest("get_task", {
      task_id: currentTaskId,
    });
    if (response.status === 401) {
      showLogin("Сессия недействительна. Войдите снова.");
      return;
    }
    if (response.status === 404) {
      setStatus(
        "task-status",
        "Задача не найдена в доступной очереди PNS Sentinel (404). Новую не создаю.",
      );
      return;
    }
    if (!response.ok || payload.ok !== true || !payload.task) {
      setStatus(
        "task-status",
        "Не удалось получить серверный статус (HTTP " + response.status + ").",
      );
      return;
    }
    const task = payload.task;
    const parts = [
      "ID: " + task.id,
      "Статус: " + task.status,
      "Попытки: " + task.attempts + "/" + task.max_attempts,
      task.started_at ? "Старт: " + task.started_at : "",
      task.finished_at ? "Завершение: " + task.finished_at : "",
      task.last_error ? "Ошибка: " + task.last_error : "",
      task.result
        ? "Результат: " + JSON.stringify(task.result).slice(0, 1800)
        : "Результат Worker пока отсутствует.",
    ].filter(Boolean);
    setStatus("task-status", parts.join("\\n"));
  } catch {
    setStatus(
      "task-status",
      "Связь прервана; серверный статус не подтверждён.",
    );
  } finally {
    taskStatusBusy = false;
    $("check-task-button").disabled = !session;
  }
}
$("check-task-button").addEventListener("click", refreshExistingTaskStatus);

async function establishRecoverySession(href) {
  const callback = parseRecoveryCallback(href);
  const cleanUrl = cleanRecoveryCallbackUrl(href);
  if (callback.error) {
    localStorage.removeItem(PKCE_VERIFIER_KEY);
    history.replaceState(null, "", cleanUrl);
    showLogin(
      "Ссылка восстановления недействительна или истекла. Запросите новую.",
    );
    return false;
  }

  let payload;
  if (callback.code) {
    const verifier = readPkceVerifier(
      localStorage.getItem(PKCE_VERIFIER_KEY),
    );
    if (!verifier) {
      localStorage.removeItem(PKCE_VERIFIER_KEY);
      history.replaceState(null, "", cleanUrl);
      showLogin(
        "Не найдена временная сессия восстановления в этом браузере. Запросите новую ссылку и откройте её в том же браузере.",
      );
      return false;
    }
    const response = await fetch(
      CONFIG.supabaseUrl + "/auth/v1/token?grant_type=pkce",
      {
        method: "POST",
        headers: {
          "apikey": CONFIG.publishableKey,
          "content-type": "application/json",
        },
        body: JSON.stringify({
          auth_code: callback.code,
          code_verifier: verifier,
        }),
        cache: "no-store",
      },
    );
    payload = await readJson(response);
    localStorage.removeItem(PKCE_VERIFIER_KEY);
    if (!response.ok) {
      history.replaceState(null, "", cleanUrl);
      showLogin(
        "Ссылка восстановления недействительна или истекла. Запросите новую.",
      );
      return false;
    }
  } else if (
    callback.accessToken && callback.refreshToken && callback.isRecovery
  ) {
    payload = {
      access_token: callback.accessToken,
      refresh_token: callback.refreshToken,
      expires_in: callback.expiresIn,
    };
  } else if (callback.tokenHash && callback.type === "recovery") {
    const response = await fetch(CONFIG.supabaseUrl + "/auth/v1/verify", {
      method: "POST",
      headers: {
        "apikey": CONFIG.publishableKey,
        "content-type": "application/json",
      },
      body: JSON.stringify({ type: "recovery", token: callback.tokenHash }),
      cache: "no-store",
    });
    payload = await readJson(response);
    if (!response.ok) {
      history.replaceState(null, "", cleanUrl);
      showLogin(
        "Ссылка восстановления недействительна или истекла. Запросите новую.",
      );
      return false;
    }
  } else {
    return false;
  }

  if (!payload?.access_token || !payload?.refresh_token) {
    history.replaceState(null, "", cleanUrl);
    showLogin(
      "Supabase Auth не вернул сессию восстановления. Запросите новую ссылку.",
    );
    return false;
  }
  session = {
    accessToken: payload.access_token,
    refreshToken: payload.refresh_token,
    expiresAt: Date.now() + Number(payload.expires_in || 3600) * 1000,
    email: payload.user?.email || "",
  };
  history.replaceState(null, "", cleanUrl);
  showRecovery("Введите новый пароль и подтвердите его.");
  return true;
}

$("login-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  const email = $("email").value.trim();
  const password = $("password").value;
  $("password").value = "";
  $("login-button").disabled = true;
  setStatus("login-status", "Проверяю учётную запись…");
  try {
    const response = await fetch(
      CONFIG.supabaseUrl + "/auth/v1/token?grant_type=password",
      {
        method: "POST",
        headers: {
          "apikey": CONFIG.publishableKey,
          "content-type": "application/json",
        },
        body: JSON.stringify({ email, password }),
        cache: "no-store",
      },
    );
    const payload = await readJson(response);
    if (!response.ok || !payload.access_token || !payload.refresh_token) {
      setStatus("login-status", authMessage(payload));
      return;
    }
    session = {
      accessToken: payload.access_token,
      refreshToken: payload.refresh_token,
      expiresAt: Date.now() + Number(payload.expires_in || 3600) * 1000,
      email: payload.user?.email || email,
    };
    const userResponse = await fetch(CONFIG.supabaseUrl + "/auth/v1/user", {
      headers: {
        "apikey": CONFIG.publishableKey,
        "authorization": "Bearer " + session.accessToken,
      },
      cache: "no-store",
    });
    const user = await readJson(userResponse);
    if (
      !userResponse.ok || !user.id ||
      (user.email && user.email.toLowerCase() !== email.toLowerCase())
    ) {
      showLogin("Не удалось подтвердить пользовательскую сессию.");
      return;
    }
    session.email = user.email || email;
    const ownerCheck = await operatorRequest("list_tasks", { limit: 1 });
    if (!ownerCheck.response.ok || ownerCheck.payload.ok !== true) {
      showLogin(
        ownerCheck.response.status === 401
          ? "Эта учётная запись не активирована как владелец PnS."
          : "Не удалось проверить права владельца. Попробуйте позже.",
      );
      return;
    }
    showOperator(session.email);
    await refreshExistingTaskStatus();
  } catch {
    showLogin("Ошибка соединения. Проверьте сеть и повторите вход.");
  } finally {
    $("login-button").disabled = false;
  }
});

$("forgot-password-button").addEventListener("click", async () => {
  const email = $("email").value.trim();
  if (!email) {
    setStatus("login-status", "Сначала укажите email учётной записи.");
    $("email").focus();
    return;
  }
  const button = $("forgot-password-button");
  button.disabled = true;
  setStatus("login-status", "Отправляю ссылку восстановления…");
  try {
    const { verifier, challenge } = await createPkcePair();
    localStorage.setItem(
      PKCE_VERIFIER_KEY,
      JSON.stringify({ verifier, createdAt: Date.now() }),
    );
    const redirectTo = window.location.origin + window.location.pathname;
    const response = await fetch(
      CONFIG.supabaseUrl + "/auth/v1/recover?redirect_to=" +
        encodeURIComponent(redirectTo),
      {
        method: "POST",
        headers: {
          "apikey": CONFIG.publishableKey,
          "content-type": "application/json",
        },
        body: JSON.stringify({
          email,
          code_challenge: challenge,
          code_challenge_method: "s256",
        }),
        cache: "no-store",
      },
    );
    const payload = await readJson(response);
    if (!response.ok) {
      localStorage.removeItem(PKCE_VERIFIER_KEY);
      setStatus("login-status", authMessage(payload));
      return;
    }
    setStatus(
      "login-status",
      "Если для этого адреса есть учётная запись, Supabase отправит письмо со ссылкой восстановления. Проверьте входящие и папку «Спам».",
    );
  } catch {
    setStatus(
      "login-status",
      "Не удалось связаться с Supabase Auth. Повторите позже.",
    );
  } finally {
    button.disabled = false;
  }
});

$("recovery-form").addEventListener("submit", async (event) => {
  event.preventDefault();
  const password = $("new-password").value;
  const confirmation = $("confirm-password").value;
  $("new-password").value = "";
  $("confirm-password").value = "";
  if (password.length < 8) {
    setStatus(
      "recovery-status",
      "Пароль должен содержать не менее 8 символов.",
    );
    return;
  }
  if (password !== confirmation) {
    setStatus("recovery-status", "Пароли не совпадают.");
    return;
  }
  $("save-password-button").disabled = true;
  setStatus("recovery-status", "Обновляю пароль…");
  try {
    await refreshSession();
    const response = await fetch(CONFIG.supabaseUrl + "/auth/v1/user", {
      method: "PUT",
      headers: {
        "apikey": CONFIG.publishableKey,
        "authorization": "Bearer " + session.accessToken,
        "content-type": "application/json",
      },
      body: JSON.stringify({ password }),
      cache: "no-store",
    });
    const payload = await readJson(response);
    if (!response.ok || !payload.id) {
      setStatus("recovery-status", authMessage(payload));
      return;
    }
    session = null;
    showLogin("Пароль обновлён. Войдите с новым паролем.");
  } catch {
    setStatus(
      "recovery-status",
      "Сессия восстановления истекла. Запросите новую ссылку.",
    );
  } finally {
    $("save-password-button").disabled = false;
  }
});

$("cancel-recovery-button").addEventListener("click", () => {
  session = null;
  $("new-password").value = "";
  $("confirm-password").value = "";
  showLogin("Восстановление отменено.");
});

$("logout-button").addEventListener("click", async () => {
  const current = session;
  session = null;
  if (current?.accessToken) {
    try {
      await fetch(CONFIG.supabaseUrl + "/auth/v1/logout", {
        method: "POST",
        headers: {
          "apikey": CONFIG.publishableKey,
          "authorization": "Bearer " + current.accessToken,
        },
        cache: "no-store",
      });
    } catch {
      /* Local session is cleared even if the logout request cannot reach Auth. */
    }
  }
  $("password").value = "";
  $("pairing-code").textContent = "";
  $("pairing-result").classList.add("hidden");
  showLogin("Сессия завершена.");
});

$("issue-button").addEventListener("click", async () => {
  if (!session || issueBusy || cooldownUntil > Date.now()) return;
  setIssueBusy(true);
  $("pairing-result").classList.add("hidden");
  setStatus("issue-status", "Запрашиваю одноразовый код…");
  const fallbackExpiry = Date.now() + 300000;
  saveCooldown(fallbackExpiry);
  try {
    const label = $("worker-label").value.trim();
    const { response, payload } = await operatorRequest("create_pairing_code", {
      label,
    });
    if (response.status === 401) {
      saveCooldown(0);
      showLogin(
        "Сессия недействительна или учётная запись больше не является владельцем PnS. Войдите снова.",
      );
      return;
    }
    if (response.status === 400) {
      saveCooldown(0);
      setStatus("issue-status", "Проверьте название устройства.");
      return;
    }
    if (
      !response.ok || payload.ok !== true ||
      typeof payload.pairing_code !== "string" ||
      typeof payload.expires_at !== "string"
    ) {
      setStatus(
        "issue-status",
        "Результат запроса не подтверждён. Для защиты от повторного выпуска подождите 5 минут.",
      );
      return;
    }
    const expiry = Date.parse(payload.expires_at);
    if (!Number.isFinite(expiry)) {
      setStatus(
        "issue-status",
        "Код создан, но срок действия не удалось прочитать. Не запрашивайте новый код 5 минут.",
      );
      return;
    }
    saveCooldown(expiry);
    $("pairing-code").textContent = payload.pairing_code;
    $("pairing-result").classList.remove("hidden");
    $("pairing-expiry").textContent = "Истекает: " +
      new Date(expiry).toLocaleString();
    setStatus(
      "issue-status",
      "Код создан. Введите его в PNS Sentinel Worker на Redmi 10C. Код одноразовый.",
    );
  } catch {
    setStatus(
      "issue-status",
      "Связь прервана, результат неизвестен. Чтобы не создать дубликат, повторная выдача заблокирована на 5 минут.",
    );
  } finally {
    setIssueBusy(false);
    updateCooldown();
  }
});

$("copy-button").addEventListener("click", async () => {
  const code = $("pairing-code").textContent;
  if (!code) return;
  try {
    await navigator.clipboard.writeText(code);
    setStatus(
      "issue-status",
      "Код скопирован. Используйте его в PNS Sentinel Worker до истечения срока.",
    );
  } catch {
    setStatus(
      "issue-status",
      "Автокопирование недоступно. Выделите и скопируйте код вручную.",
    );
  }
});

$("daily-quests-button").addEventListener("click", async () => {
  if (!session || dailyQuestBusy || dailyQuestSubmitted) return;
  dailyQuestBusy = true;
  dailyQuestSubmitted = true;
  localStorage.setItem(DAILY_QUEST_STORAGE_KEY + "_submitted", "true");
  $("daily-quests-button").disabled = true;
  setStatus("daily-quests-status", "Передаю сценарий PNS Sentinel Worker…");
  try {
    const { response, payload } = await operatorRequest("create_task", {
      task: {
        schema_version: 1,
        task_type: "execute_daily_quests",
        idempotency_key: DAILY_QUEST_IDEMPOTENCY_KEY,
        payload: {
          schema_version: 1,
          game_package: "com.global.ztmslg",
          scenario_name: "daily_quests",
          safety_class: "bounded_claims",
          steps: [
            { type: "launch_app", package_name: "com.global.ztmslg" },
            { type: "wait", duration_ms: 8000 },
            { type: "ensure_city" },
            { type: "tap_ocr_word", text: "Квесты" },
            { type: "wait", duration_ms: 1200 },
            { type: "assert_screen", category: "quests" },
            { type: "tap_ocr_word", text: "Суточный" },
            { type: "wait", duration_ms: 1200 },
            { type: "assert_screen", category: "quests" },
            { type: "daily_quest_claims", max_claims: 5 },
            { type: "capture_ui" },
          ],
        },
      },
    });
    if (response.status === 401) {
      dailyQuestSubmitted = false;
      localStorage.removeItem(DAILY_QUEST_STORAGE_KEY + "_submitted");
      showLogin(
        "Сессия недействительна или права владельца отозваны. Войдите снова.",
      );
      return;
    }
    dailyQuestSubmitted = true;
    if (response.status === 409) {
      setStatus(
        "daily-quests-status",
        "Задача с этим ключом уже существует. Повторно не отправляю.",
      );
      return;
    }
    if (!response.ok || payload.ok !== true || !payload.task) {
      if (
        response.status >= 400 && response.status < 500 &&
        response.status !== 409
      ) {
        dailyQuestSubmitted = false;
        localStorage.removeItem(DAILY_QUEST_STORAGE_KEY + "_submitted");
      }
      setStatus(
        "daily-quests-status",
        "Сервер не подтвердил создание задачи. Повтор не выполняю, чтобы исключить дублирование.",
      );
      return;
    }
    const taskId = typeof payload.task.id === "string" ? payload.task.id : "";
    if (taskId) {
      currentTaskId = taskId;
      localStorage.setItem(DAILY_QUEST_STORAGE_KEY + "_task_id", taskId);
    }
    setStatus(
      "daily-quests-status",
      "Сценарий ежедневных квестов поставлен в очередь" +
        (taskId ? " (ID: " + taskId + ")" : "") +
        ". Worker выполнит его и отправит отчёт.",
    );
  } catch {
    dailyQuestSubmitted = true;
    setStatus(
      "daily-quests-status",
      "Связь прервана; результат неизвестен. Повтор не выполняю, чтобы исключить дублирование.",
    );
  } finally {
    dailyQuestBusy = false;
    $("daily-quests-button").disabled = !session || dailyQuestSubmitted;
  }
});

$("snapshot-button").addEventListener("click", async () => {
  if (!session || snapshotBusy || snapshotSubmitted) return;
  snapshotBusy = true;
  $("snapshot-button").disabled = true;
  setStatus("snapshot-status", "Отправляю read-only задачу на Redmi 10C…");
  try {
    const { response, payload } = await operatorRequest("create_task", {
      task: {
        schema_version: 1,
        task_type: "observe_screen",
        idempotency_key: "pns-screen-snapshot-redmi10c-20261201-01",
        payload: {
          schema_version: 1,
          game_package: "com.global.ztmslg",
          scenario_name: "screen_snapshot",
          safety_class: "read_only",
          steps: [
            { type: "launch_app", package_name: "com.global.ztmslg" },
            { type: "wait", duration_ms: 8000 },
            { type: "capture_ui" },
          ],
        },
      },
    });
    if (response.status === 401) {
      showLogin(
        "Сессия недействительна или права владельца отозваны. Войдите снова.",
      );
      return;
    }
    if (response.status === 409) {
      snapshotSubmitted = true;
      setStatus(
        "snapshot-status",
        "Задача с этим ключом уже существует. Повторно не отправляю.",
      );
      return;
    }
    if (!response.ok || payload.ok !== true || !payload.task) {
      setStatus(
        "snapshot-status",
        "Сервер не подтвердил создание задачи. Повторная отправка заблокирована в этой вкладке; проверьте список задач.",
      );
      snapshotSubmitted = true;
      return;
    }
    snapshotSubmitted = true;
    const taskId = typeof payload.task.id === "string" ? payload.task.id : "";
    if (taskId) currentTaskId = taskId;
    setStatus(
      "snapshot-status",
      "Read-only задача создана" + (taskId ? " (ID: " + taskId + ")" : "") +
        ". Worker получит её через очередь.",
    );
  } catch {
    snapshotSubmitted = true;
    setStatus(
      "snapshot-status",
      "Связь прервана; результат неизвестен. Повтор не выполняю, чтобы исключить дублирование.",
    );
  } finally {
    snapshotBusy = false;
    $("snapshot-button").disabled = !session || snapshotSubmitted;
  }
});

window.addEventListener("pagehide", () => {
  session = null;
});
window.addEventListener("pageshow", (event) => {
  if (event.persisted) {
    showLogin("Сессия сброшена после возврата на страницу. Войдите снова.");
  }
});

if (cooldownUntil <= Date.now()) saveCooldown(0);
else updateCooldown();

await establishRecoverySession(window.location.href).catch(() => {
  localStorage.removeItem(PKCE_VERIFIER_KEY);
  showLogin("Не удалось завершить восстановление. Запросите новую ссылку.");
});
