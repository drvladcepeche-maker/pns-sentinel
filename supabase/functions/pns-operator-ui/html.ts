export function renderOperatorHtml(
  publishableKey: string,
  nonce: string,
): string {
  const scriptEscapes: Record<string, string> = {
    "<": "\\u003c",
    ">": "\\u003e",
    "&": "\\u0026",
    "\u2028": "\\u2028",
    "\u2029": "\\u2029",
  };
  const config = JSON.stringify({ publishableKey }).replace(
    /[<>&\u2028\u2029]/g,
    (char) => scriptEscapes[char] ?? char,
  );

  return `<!doctype html>
<html lang="ru">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <meta name="color-scheme" content="light dark">
  <title>PnS Operator</title>
  <style>
    :root { color-scheme: light dark; font-family: system-ui, sans-serif; }
    * { box-sizing: border-box; }
    body { margin: 0; min-height: 100vh; background: Canvas; color: CanvasText; }
    main { width: min(100% - 32px, 560px); margin: 7vh auto; }
    h1 { margin: 0 0 8px; font-size: 1.7rem; }
    p { line-height: 1.5; }
    .muted { opacity: .72; }
    .panel { border: 1px solid color-mix(in srgb, CanvasText 22%, transparent); border-radius: 14px; padding: 22px; margin-top: 18px; }
    label { display: block; margin: 14px 0 6px; font-weight: 600; }
    input { width: 100%; padding: 12px; border: 1px solid color-mix(in srgb, CanvasText 35%, transparent); border-radius: 8px; background: Canvas; color: CanvasText; font: inherit; }
    button { padding: 11px 16px; border: 0; border-radius: 8px; background: #2563eb; color: white; font: inherit; font-weight: 650; cursor: pointer; }
    button.secondary { background: transparent; color: CanvasText; border: 1px solid color-mix(in srgb, CanvasText 35%, transparent); }
    button:disabled { opacity: .5; cursor: not-allowed; }
    .actions { display: flex; gap: 10px; flex-wrap: wrap; margin-top: 18px; }
    .status { min-height: 1.5em; margin: 14px 0 0; overflow-wrap: anywhere; }
    .code { margin: 16px 0; padding: 16px; border-radius: 10px; background: color-mix(in srgb, CanvasText 8%, Canvas); font: 600 1.1rem ui-monospace, monospace; overflow-wrap: anywhere; user-select: all; }
    .hidden { display: none !important; }
    .notice { border-left: 3px solid #64748b; padding-left: 12px; }
    footer { margin-top: 28px; font-size: .86rem; opacity: .7; }
  </style>
</head>
<body>
  <main>
    <h1>PnS Operator</h1>
    <p class="muted">Управление подключением собственного Android Worker к Puzzles &amp; Survival.</p>

    <section id="login-panel" class="panel">
      <h2>Вход владельца</h2>
      <p class="notice">Доступ только для заранее назначенного владельца PnS. Регистрация новых пользователей здесь отключена.</p>
      <form id="login-form">
        <label for="email">Email Supabase Auth</label>
        <input id="email" name="email" type="email" autocomplete="username" required>
        <label for="password">Пароль</label>
        <input id="password" name="password" type="password" autocomplete="current-password" required>
        <div class="actions"><button id="login-button" type="submit">Войти</button></div>
      </form>
      <p id="login-status" class="status" role="status" aria-live="polite"></p>
    </section>

    <section id="operator-panel" class="panel hidden">
      <div class="actions" style="justify-content:space-between;align-items:center;margin-top:0">
        <div>
          <strong>Сессия владельца</strong>
          <div id="owner-email" class="muted"></div>
        </div>
        <button id="logout-button" class="secondary" type="button">Выйти</button>
      </div>
      <hr style="border:0;border-top:1px solid color-mix(in srgb, CanvasText 20%, transparent);margin:20px 0">
      <h2>Подключить Worker</h2>
      <p>Создаёт одноразовый код привязки на 5 минут. Код можно использовать только один раз.</p>
      <label for="worker-label">Название устройства</label>
      <input id="worker-label" type="text" maxlength="120" value="Redmi 10C Worker" autocomplete="off">
      <div class="actions">
        <button id="issue-button" type="button">Создать код привязки</button>
      </div>
      <div id="pairing-result" class="hidden" aria-live="polite">
        <div class="code" id="pairing-code"></div>
        <div class="actions"><button id="copy-button" class="secondary" type="button">Копировать код</button></div>
        <p id="pairing-expiry" class="muted"></p>
      </div>
      <p id="issue-status" class="status" role="status" aria-live="polite"></p>
    </section>

    <footer>Секретный ключ Supabase не используется в браузере. Пользовательский токен и код привязки не сохраняются в browser storage. В хранилище браузера записывается только временная блокировка повторной выдачи кода.</footer>
  </main>

  <script nonce="${nonce}">
    "use strict";
    const CONFIG = ${config};
    const $ = (id) => document.getElementById(id);
    let session = null;
    let cooldownUntil = Number(localStorage.getItem("pns_pairing_cooldown_until") || 0);
    let countdownHandle = null;
    let issueBusy = false;

    function setStatus(id, message) { $(id).textContent = message; }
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
      const message = String(payload?.msg || payload?.message || payload?.error_description || payload?.error || "");
      if (/invalid login credentials/i.test(message)) return "Неверный email или пароль.";
      if (/email not confirmed/i.test(message)) return "Email учётной записи не подтверждён.";
      if (/too many requests|rate limit/i.test(message)) return "Слишком много попыток входа. Повторите позже.";
      return "Не удалось выполнить вход. Проверьте данные и доступность Supabase Auth.";
    }
    async function readJson(response) {
      try { return await response.json(); } catch { return {}; }
    }
    function saveCooldown(timestamp) {
      cooldownUntil = timestamp;
      if (timestamp > Date.now()) localStorage.setItem("pns_pairing_cooldown_until", String(timestamp));
      else localStorage.removeItem("pns_pairing_cooldown_until");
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
        setStatus("issue-status", "Повторная выдача будет доступна через " + Math.floor(seconds / 60) + ":" + String(seconds % 60).padStart(2, "0") + ".");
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
      const response = await fetch("/auth/v1/token?grant_type=refresh_token", {
        method: "POST",
        headers: { "apikey": CONFIG.publishableKey, "content-type": "application/json" },
        body: JSON.stringify({ refresh_token: session.refreshToken }),
        cache: "no-store"
      });
      const payload = await readJson(response);
      if (!response.ok || !payload.access_token || !payload.refresh_token) {
        session = null;
        throw new Error("session_expired");
      }
      session = {
        accessToken: payload.access_token,
        refreshToken: payload.refresh_token,
        expiresAt: Date.now() + Number(payload.expires_in || 3600) * 1000,
        email: payload.user?.email || session.email
      };
    }
    async function operatorRequest(action, fields = {}) {
      await refreshSession();
      const response = await fetch("/functions/v1/pns-orchestrator", {
        method: "POST",
        headers: {
          "apikey": CONFIG.publishableKey,
          "authorization": "Bearer " + session.accessToken,
          "content-type": "application/json"
        },
        body: JSON.stringify({ ...fields, action }),
        cache: "no-store"
      });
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
        const response = await fetch("/auth/v1/token?grant_type=password", {
          method: "POST",
          headers: { "apikey": CONFIG.publishableKey, "content-type": "application/json" },
          body: JSON.stringify({ email, password }),
          cache: "no-store"
        });
        const payload = await readJson(response);
        if (!response.ok || !payload.access_token || !payload.refresh_token) {
          setStatus("login-status", authMessage(payload));
          return;
        }
        session = {
          accessToken: payload.access_token,
          refreshToken: payload.refresh_token,
          expiresAt: Date.now() + Number(payload.expires_in || 3600) * 1000,
          email: payload.user?.email || email
        };
        const userResponse = await fetch("/auth/v1/user", {
          headers: { "apikey": CONFIG.publishableKey, "authorization": "Bearer " + session.accessToken },
          cache: "no-store"
        });
        const user = await readJson(userResponse);
        if (!userResponse.ok || !user.id || (user.email && user.email.toLowerCase() !== email.toLowerCase())) {
          showLogin("Не удалось подтвердить пользовательскую сессию.");
          return;
        }
        session.email = user.email || email;
        const ownerCheck = await operatorRequest("list_tasks", { limit: 1 });
        if (!ownerCheck.response.ok || ownerCheck.payload.ok !== true) {
          showLogin(ownerCheck.response.status === 401
            ? "Эта учётная запись не активирована как владелец PnS."
            : "Не удалось проверить права владельца. Попробуйте позже.");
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
          await fetch("/auth/v1/logout", {
            method: "POST",
            headers: { "apikey": CONFIG.publishableKey, "authorization": "Bearer " + current.accessToken },
            cache: "no-store"
          });
        } catch { /* Local session is cleared even if the logout request cannot reach Auth. */ }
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
        const { response, payload } = await operatorRequest("create_pairing_code", { label });
        if (response.status === 401) {
          saveCooldown(0);
          showLogin("Сессия недействительна или учётная запись больше не является владельцем PnS. Войдите снова.");
          return;
        }
        if (response.status === 400) {
          saveCooldown(0);
          setStatus("issue-status", "Проверьте название устройства.");
          return;
        }
        if (!response.ok || payload.ok !== true || typeof payload.pairing_code !== "string" || typeof payload.expires_at !== "string") {
          setStatus("issue-status", "Результат запроса не подтверждён. Для защиты от повторного выпуска подождите 5 минут.");
          return;
        }
        const expiry = Date.parse(payload.expires_at);
        if (!Number.isFinite(expiry)) {
          setStatus("issue-status", "Код создан, но срок действия не удалось прочитать. Не запрашивайте новый код 5 минут.");
          return;
        }
        saveCooldown(expiry);
        $("pairing-code").textContent = payload.pairing_code;
        $("pairing-result").classList.remove("hidden");
        $("pairing-expiry").textContent = "Истекает: " + new Date(expiry).toLocaleString();
        setStatus("issue-status", "Код создан. Введите его в PnS Worker на Redmi 10C. Код одноразовый.");
      } catch {
        setStatus("issue-status", "Связь прервана, результат неизвестен. Чтобы не создать дубликат, повторная выдача заблокирована на 5 минут.");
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
        setStatus("issue-status", "Код скопирован. Используйте его в PnS Worker до истечения срока.");
      } catch {
        setStatus("issue-status", "Автокопирование недоступно. Выделите и скопируйте код вручную.");
      }
    });

    window.addEventListener("pagehide", () => { session = null; });
    window.addEventListener("pageshow", (event) => {
      if (event.persisted) showLogin("Сессия сброшена после возврата на страницу. Войдите снова.");
    });
    if (cooldownUntil <= Date.now()) saveCooldown(0);
    else updateCooldown();
  </script>
</body>
</html>`;
}
