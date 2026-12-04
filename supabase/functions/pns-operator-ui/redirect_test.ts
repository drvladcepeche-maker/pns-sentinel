import { operatorUiResponse, PNS_OPERATOR_UI_URL } from "./redirect.ts";

function assert(condition: unknown, message: string): asserts condition {
  if (!condition) throw new Error(message);
}

Deno.test("GET and HEAD redirect to the static PnS operator page", () => {
  for (const method of ["GET", "HEAD"]) {
    const response = operatorUiResponse(method);
    assert(response.status === 302, "expected HTTP 302");
    assert(
      response.headers.get("location") === PNS_OPERATOR_UI_URL,
      "unexpected redirect target",
    );
    assert(
      response.headers.get("cache-control") === "no-store",
      "redirect must not be cached",
    );
  }
});

Deno.test("non-read methods are rejected", () => {
  const response = operatorUiResponse("POST");
  assert(response.status === 405, "expected HTTP 405");
  assert(
    response.headers.get("allow") === "GET, HEAD",
    "unexpected allowed methods",
  );
});
