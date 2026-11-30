import { renderOperatorHtml } from "./html.ts";

function assert(condition: unknown, message: string): asserts condition {
  if (!condition) throw new Error(message);
}

Deno.test("operator page embeds only a publishable key and escapes script context", () => {
  const html = renderOperatorHtml(
    "sb_publishable_example_key_123456789",
    "test-nonce",
  );
  assert(
    html.includes("sb_publishable_example_key_123456789"),
    "publishable key should be embedded",
  );
  assert(html.includes('nonce="test-nonce"'), "script nonce should be present");
  assert(
    !html.includes("SUPABASE_SERVICE_ROLE_KEY"),
    "service-role env name must not appear",
  );
  assert(
    !html.includes("SUPABASE_SECRET_KEYS"),
    "secret-key env name must not appear",
  );
  assert(
    !html.includes("service_role"),
    "service-role credential must not appear",
  );
  assert(!html.includes("sb_secret_"), "secret key material must not appear");
});

Deno.test("untrusted key text cannot break out of the inline script", () => {
  const html = renderOperatorHtml(
    "</script><script>alert(1)</script>",
    "nonce",
  );
  assert(
    !html.includes("</script><script>alert(1)</script>"),
    "raw script breakout must be escaped",
  );
  assert(
    html.includes("\\u003c/script\\u003e"),
    "less-than must be escaped in script JSON",
  );
});

Deno.test("operator page stores only cooldown metadata, not tokens or pairing code", () => {
  const html = renderOperatorHtml(
    "sb_publishable_example_key_123456789",
    "nonce",
  );
  assert(html.includes("let session = null"), "session should be memory-only");
  assert(
    html.includes("pns_pairing_cooldown_until"),
    "cooldown metadata should persist",
  );
  assert(
    !html.includes('localStorage.setItem("access_token"'),
    "access token must not persist",
  );
  assert(
    !html.includes('localStorage.setItem("refresh_token"'),
    "refresh token must not persist",
  );
  assert(
    !html.includes('localStorage.setItem("pairing_code"'),
    "pairing code must not persist",
  );
  assert(
    !html.includes("sessionStorage.setItem"),
    "session storage must not be used",
  );
});

Deno.test("operator page uses same-origin APIs and has no third-party runtime dependency", () => {
  const html = renderOperatorHtml(
    "sb_publishable_example_key_123456789",
    "nonce",
  );
  assert(
    !html.includes("https://"),
    "page must not load third-party resources",
  );
  assert(
    html.includes("/auth/v1/token?grant_type=password"),
    "Auth must use same-origin endpoint",
  );
  assert(
    html.includes("/functions/v1/pns-orchestrator"),
    "operator API must use same-origin endpoint",
  );
  assert(
    (html.match(/<script nonce=/g) ?? []).length === 1,
    "exactly one nonce-bound script expected",
  );
});
