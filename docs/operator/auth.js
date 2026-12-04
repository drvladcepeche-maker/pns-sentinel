export function parseRecoveryCallback(href) {
  const url = new URL(href);
  const fragment = new URLSearchParams(
    url.hash.startsWith("#") ? url.hash.slice(1) : url.hash,
  );
  const type = fragment.get("type") || url.searchParams.get("type") || "";
  const accessToken = fragment.get("access_token") || "";
  const refreshToken = fragment.get("refresh_token") || "";
  const tokenHash = url.searchParams.get("token_hash") || "";
  const code = url.searchParams.get("code") || "";
  const error = fragment.get("error_description") || fragment.get("error") ||
    url.searchParams.get("error_description") ||
    url.searchParams.get("error") || "";
  return {
    type,
    accessToken,
    refreshToken,
    expiresIn: Number(fragment.get("expires_in") || 3600),
    tokenHash,
    code,
    error,
    isRecovery: type === "recovery" && Boolean(
      (accessToken && refreshToken) || tokenHash || code,
    ),
  };
}

export async function createPkcePair() {
  const random = new Uint8Array(32);
  crypto.getRandomValues(random);
  const verifier = base64UrlEncode(random);
  const digest = await crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode(verifier),
  );
  return { verifier, challenge: base64UrlEncode(new Uint8Array(digest)) };
}

function base64UrlEncode(bytes) {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replaceAll("+", "-").replaceAll("/", "_").replace(
    /=+$/g,
    "",
  );
}

export function cleanRecoveryCallbackUrl(href) {
  const url = new URL(href);
  url.hash = "";
  for (
    const key of [
      "type",
      "token_hash",
      "token",
      "code",
      "error",
      "error_code",
      "error_description",
    ]
  ) {
    url.searchParams.delete(key);
  }
  return url.pathname + url.search;
}

export function readPkceVerifier(stored, now = Date.now()) {
  if (!stored) return null;
  try {
    const parsed = JSON.parse(stored);
    if (
      typeof parsed?.verifier !== "string" ||
      parsed.verifier.length < 43 ||
      typeof parsed.createdAt !== "number" ||
      !Number.isFinite(parsed.createdAt) ||
      now - parsed.createdAt < 0 ||
      now - parsed.createdAt > 10 * 60 * 1000
    ) {
      return null;
    }
    return parsed.verifier;
  } catch {
    return null;
  }
}
