export function parseRecoveryCallback(href) {
  const url = new URL(href);
  const fragment = new URLSearchParams(url.hash.startsWith("#") ? url.hash.slice(1) : url.hash);
  const type = fragment.get("type") || url.searchParams.get("type") || "";
  const accessToken = fragment.get("access_token") || "";
  const refreshToken = fragment.get("refresh_token") || "";
  const tokenHash = url.searchParams.get("token_hash") || "";
  const error = fragment.get("error_description") || fragment.get("error") ||
    url.searchParams.get("error_description") || url.searchParams.get("error") || "";
  return {
    type,
    accessToken,
    refreshToken,
    expiresIn: Number(fragment.get("expires_in") || 3600),
    tokenHash,
    error,
    isRecovery: type === "recovery" && Boolean(
      (accessToken && refreshToken) || tokenHash
    ),
  };
}

export function cleanRecoveryCallbackUrl(href) {
  const url = new URL(href);
  url.hash = "";
  for (const key of ["type", "token_hash", "token", "code", "error", "error_code", "error_description"]) {
    url.searchParams.delete(key);
  }
  return url.pathname + url.search;
}
