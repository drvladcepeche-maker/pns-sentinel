export const PNS_SENTINEL_ALLOWED_ORIGIN =
  "https://drvladcepeche-maker.github.io";

export function pnsSentinelCorsHeaders(
  origin: string | null,
): Record<string, string> {
  if (origin !== PNS_SENTINEL_ALLOWED_ORIGIN) return {};
  return {
    "access-control-allow-origin": PNS_SENTINEL_ALLOWED_ORIGIN,
    "access-control-allow-methods": "GET, POST, OPTIONS",
    "access-control-allow-headers": "authorization, apikey, content-type",
    "access-control-max-age": "600",
    "vary": "Origin",
  };
}

export function withPnsSentinelCors(
  response: Response,
  origin: string | null,
): Response {
  const headers = new Headers(response.headers);
  for (
    const name of [
      "access-control-allow-origin",
      "access-control-allow-methods",
      "access-control-allow-headers",
      "access-control-max-age",
    ]
  ) headers.delete(name);
  headers.delete("vary");
  for (const [name, value] of Object.entries(pnsSentinelCorsHeaders(origin))) {
    headers.set(name, value);
  }
  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers,
  });
}
