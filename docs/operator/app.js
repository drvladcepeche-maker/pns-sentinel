"use strict";
const CONFIG = Object.freeze({
  supabaseUrl: "https://xevqbgjtxuveeqaiacvm.supabase.co",
  publishableKey: "sb_publishable_SJMrOazzL4h91DQ2nQaeaQ_FRyGSP7Y",
});
const $ = (id) => document.getElementById(id);
let session = null;
let cooldownUntil = Number(
  localStorage.getItem("pns_pairing_cooldown_until") || 0,
);
let countdownHandle = null;
let issueBusy = false;

function setStatus(id, message) {
  $(id).textContent = message;
}
function showLogin(message = "") {
  $("login-panel").classList.remove("hidden");
  $("operator-panel").classList.add("hidden");
  setStatus("login-status", message);
  session = null;
  $("pairing-code").textContent = "";
  $("pairing-result").classList.add("hidden");
}
function showOperator(email) {
  $("login-panel").classList.add("hidden");
  $("operator-panel").classList.remove("hidden");
  $("owner-email").textContent = email || "Активный владелец PnS";
  updateCooldown();
}
function authMessage(payload) {
  const message = String(
    payload?.msg || payload?.message || payload?.error_description ||
      payload?.error || "",
  );
  if (/invalid login credentials/i.test(message)) {
    return "Неверный email или пароль.";
  }
  if (/email not confirmed/i.test(message)) {
    return "Email учётной записи не подтверждён.";
  }
  if (/too many requests|rate limit/i.test(message)) {
    return "Слишком много попыток входа. Повторите позже.";
  }
  return "Не удалось выполнить вход. Проверьте данные и доступность Supabase Auth.";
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
    CONFIG.supabaseUrl + "/functions/v1/pns-orchestrator",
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
  } catch {
    showLogin("Ошибка соединения. Проверьте сеть и повторите вход.");
  } finally {
    $("login-button").disabled = false;
  }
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
      "Код создан. Введите его в PnS Worker на Redmi 10C. Код одноразовый.",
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
      "Код скопирован. Используйте его в PnS Worker до истечения срока.",
    );
  } catch {
    setStatus(
      "issue-status",
      "Автокопирование недоступно. Выделите и скопируйте код вручную.",
    );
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
