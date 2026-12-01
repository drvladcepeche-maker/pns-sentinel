import {
  cleanRecoveryCallbackUrl,
  createPkcePair,
  parseRecoveryCallback,
  readPkceVerifier,
} from "../../../docs/operator/auth.js";

function assert(condition: unknown, message: string): asserts condition {
  if (!condition) throw new Error(message);
}

Deno.test("parses implicit recovery session from URL fragment", () => {
  const result = parseRecoveryCallback(
    "https://example.test/operator/#access_token=access123&refresh_token=refresh123&type=recovery&expires_in=3600",
  );
  assert(result.isRecovery, "recovery session not detected");
  assert(result.accessToken === "access123", "access token missing");
  assert(result.refreshToken === "refresh123", "refresh token missing");
  assert(result.expiresIn === 3600, "expiry was not parsed");
});

Deno.test("parses token-hash recovery callback", () => {
  const result = parseRecoveryCallback(
    "https://example.test/operator/?type=recovery&token_hash=one-time-hash",
  );
  assert(result.isRecovery, "token-hash recovery not detected");
  assert(result.tokenHash === "one-time-hash", "token hash missing");
});

Deno.test("parses PKCE recovery callback code", () => {
  const result = parseRecoveryCallback(
    "https://example.test/operator/?code=one-time-code",
  );
  assert(result.code === "one-time-code", "PKCE auth code missing");
});

Deno.test("generates an S256 PKCE verifier and challenge", async () => {
  const pair = await createPkcePair();
  assert(pair.verifier.length >= 43, "verifier is too short");
  assert(pair.challenge.length === 43, "S256 challenge has an invalid length");
  assert(!/[+/=]/.test(pair.challenge), "challenge is not base64url encoded");
});

Deno.test("does not treat unrelated auth callbacks as password recovery", () => {
  const result = parseRecoveryCallback(
    "https://example.test/operator/#access_token=a&refresh_token=b&type=magiclink",
  );
  assert(!result.isRecovery, "magic link was misclassified as recovery");
});

Deno.test("cleans recovery parameters and fragments from visible URL", () => {
  const clean = cleanRecoveryCallbackUrl(
    "https://example.test/operator/?type=recovery&token_hash=secret&keep=1#access_token=secret&refresh_token=secret",
  );
  assert(clean === "/operator/?keep=1", "recovery credentials remain in URL");
});

Deno.test("reads a fresh structured PKCE verifier", () => {
  const stored = JSON.stringify({ verifier: "v".repeat(43), createdAt: 1000 });
  assert(
    readPkceVerifier(stored, 2000) === "v".repeat(43),
    "fresh verifier rejected",
  );
});

Deno.test("rejects expired or malformed PKCE verifier", () => {
  const expired = JSON.stringify({ verifier: "v".repeat(43), createdAt: 1000 });
  assert(
    readPkceVerifier(expired, 1000 + 10 * 60 * 1000 + 1) === null,
    "expired verifier accepted",
  );
  assert(
    readPkceVerifier("not-json", 2000) === null,
    "malformed verifier accepted",
  );
});
