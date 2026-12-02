import {
  PNS_OPERATOR_ALLOWED_ORIGIN,
  pnsCorsHeaders,
  withPnsCors,
} from "./cors.ts";

function assert(condition: unknown, message: string): asserts condition {
  if (!condition) throw new Error(message);
}

Deno.test("only the exact GitHub Pages origin receives CORS access", () => {
  const headers = pnsCorsHeaders(PNS_OPERATOR_ALLOWED_ORIGIN);
  assert(
    headers["access-control-allow-origin"] === PNS_OPERATOR_ALLOWED_ORIGIN,
    "expected exact allow-origin",
  );
  assert(
    String(headers["access-control-allow-origin"]) !== "*",
    "wildcard CORS is forbidden",
  );
  assert(
    headers["access-control-allow-methods"] === "GET, POST, OPTIONS",
    "unexpected allowed methods",
  );
  assert(
    headers["access-control-allow-headers"] ===
      "authorization, apikey, content-type",
    "unexpected allowed headers",
  );
});

Deno.test("other origins receive no CORS permission", () => {
  const headers = pnsCorsHeaders("https://example.invalid");
  assert(
    Object.keys(headers).length === 0,
    "unexpected CORS headers for untrusted origin",
  );
});

Deno.test("CORS wrapper preserves response status and body", async () => {
  const response = withPnsCors(
    new Response("denied", { status: 401 }),
    PNS_OPERATOR_ALLOWED_ORIGIN,
  );
  assert(response.status === 401, "response status changed");
  assert(
    response.headers.get("access-control-allow-origin") ===
      PNS_OPERATOR_ALLOWED_ORIGIN,
    "CORS header missing",
  );
  assert(await response.text() === "denied", "response body changed");
});
