const page = await Deno.readTextFile(
  new URL("../../../docs/operator/index.html", import.meta.url),
);
const app = await Deno.readTextFile(
  new URL("../../../docs/operator/app.js", import.meta.url),
);

function assert(condition: unknown, message: string): asserts condition {
  if (!condition) throw new Error(message);
}

Deno.test("static page loads its local app and declares a narrow CSP", () => {
  assert(
    page.includes('<script type="module" src="./app.js"></script>'),
    "local app script missing",
  );
  assert(page.includes("script-src 'self'"), "script CSP missing");
  assert(
    page.includes(
      "connect-src 'self' https://xevqbgjtxuveeqaiacvm.supabase.co",
    ),
    "Supabase connect CSP missing",
  );
  assert(
    !page.includes("nonce="),
    "static page must not use a fixed CSP nonce",
  );
});

Deno.test("browser app targets the PnS project and exposes no secret key", () => {
  assert(
    app.includes("https://xevqbgjtxuveeqaiacvm.supabase.co"),
    "wrong Supabase project URL",
  );
  assert(app.includes("publishableKey"), "public client key missing");
  assert(
    !app.includes("SUPABASE_SERVICE_ROLE_KEY"),
    "service-role env name must not appear",
  );
  assert(
    !app.includes("service_role"),
    "service-role credential must not appear",
  );
  assert(!app.includes("sb_secret_"), "secret key material must not appear");
});

Deno.test("browser app uses CORS endpoints and does not persist tokens or pairing code", () => {
  assert(
    app.includes('CONFIG.supabaseUrl + "/auth/v1/token?grant_type=password"'),
    "Auth endpoint missing",
  );
  assert(
    app.includes('CONFIG.supabaseUrl + "/functions/v1/pns-orchestrator"'),
    "operator API endpoint missing",
  );
  assert(
    app.includes("pns_pairing_cooldown_until"),
    "cooldown metadata missing",
  );
  assert(
    !app.includes('localStorage.setItem("access_token"'),
    "access token must not persist",
  );
  assert(
    !app.includes('localStorage.setItem("refresh_token"'),
    "refresh token must not persist",
  );
  assert(
    !app.includes('localStorage.setItem("pairing_code"'),
    "pairing code must not persist",
  );
});
