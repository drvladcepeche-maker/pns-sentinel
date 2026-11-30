import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { renderOperatorHtml } from "./html.ts";

function publishableKey(): string | null {
  const raw = Deno.env.get("SUPABASE_PUBLISHABLE_KEYS");
  if (!raw) return null;
  try {
    const keys = JSON.parse(raw) as Record<string, unknown>;
    const value = keys.default;
    const candidate = typeof value === "string"
      ? value
      : Deno.env.get("SUPABASE_ANON_KEY");
    return typeof candidate === "string" && candidate.length >= 20 && !/\s/.test(candidate)
      ? candidate
      : null;
  } catch {
    const legacy = Deno.env.get("SUPABASE_ANON_KEY");
    return typeof legacy === "string" && legacy.length >= 20 && !/\s/.test(legacy)
      ? legacy
      : null;
  }
}

function nonce(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(18));
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary);
}

Deno.serve((req: Request) => {
  if (req.method !== "GET" && req.method !== "HEAD") {
    return new Response("Method not allowed", {
      status: 405,
      headers: { "allow": "GET, HEAD", "cache-control": "no-store" },
    });
  }

  const key = publishableKey();
  if (!key) {
    return new Response("Operator UI is not configured", {
      status: 503,
      headers: {
        "content-type": "text/plain; charset=utf-8",
        "cache-control": "no-store",
        "x-content-type-options": "nosniff",
      },
    });
  }

  const scriptNonce = nonce();
  const html = renderOperatorHtml(key, scriptNonce);
  const headers = new Headers({
    "content-type": "text/html; charset=utf-8",
    "cache-control": "no-store, max-age=0",
    "pragma": "no-cache",
    "x-content-type-options": "nosniff",
    "x-frame-options": "DENY",
    "referrer-policy": "no-referrer",
    "permissions-policy": "camera=(), microphone=(), geolocation=()",
    "content-security-policy": [
      "default-src 'none'",
      "script-src 'nonce-" + scriptNonce + "'",
      "style-src 'unsafe-inline'",
      "connect-src 'self'",
      "base-uri 'none'",
      "form-action 'none'",
      "frame-ancestors 'none'",
      "object-src 'none'",
    ].join("; "),
  });
  return new Response(req.method === "HEAD" ? null : html, { status: 200, headers });
});
