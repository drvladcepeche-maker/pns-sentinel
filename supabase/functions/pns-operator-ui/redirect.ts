export const PNS_OPERATOR_UI_URL =
  "https://drvladcepeche-maker.github.io/psurvival-bot/operator/";

export function operatorUiResponse(method: string): Response {
  if (method === "GET" || method === "HEAD") {
    return new Response(null, {
      status: 302,
      headers: {
        "location": PNS_OPERATOR_UI_URL,
        "cache-control": "no-store",
      },
    });
  }
  return new Response("Method not allowed", {
    status: 405,
    headers: {
      "allow": "GET, HEAD",
      "cache-control": "no-store",
      "content-type": "text/plain; charset=utf-8",
    },
  });
}
