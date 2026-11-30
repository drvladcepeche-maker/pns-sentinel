import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const SUPABASE_URL = Deno.env.get("SUPABASE_URL") ?? "";
const SERVICE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
    },
  });
const fail = (code: string, status: number) =>
  json({ ok: false, error: code }, status);
async function db<T>(path: string, method = "GET", body?: unknown): Promise<T> {
  if (!SUPABASE_URL || !SERVICE_KEY) throw new Error("server_not_configured");
  const headers: Record<string, string> = {
    apikey: SERVICE_KEY,
    authorization: `Bearer ${SERVICE_KEY}`,
    "content-type": "application/json",
    prefer: "return=representation",
  };
  if (method === "GET") headers["accept-profile"] = "psurvival";
  else headers["content-profile"] = "psurvival";
  const response = await fetch(`${SUPABASE_URL}/rest/v1/${path}`, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const raw = await response.text();
  if (!response.ok) {
    let detail = "";
    try {
      const parsed = JSON.parse(raw) as { message?: unknown };
      if (typeof parsed.message === "string") detail = parsed.message;
    } catch {
      // Keep the database error opaque when the response is not JSON.
    }
    throw new Error(`database_http_${response.status}:${detail}`);
  }
  return (raw ? JSON.parse(raw) : null) as T;
}
async function digest(value: string): Promise<string> {
  const bytes = await crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode(value),
  );
  return Array.from(
    new Uint8Array(bytes),
    (b) => b.toString(16).padStart(2, "0"),
  ).join("");
}
function randomSecret(prefix: string): string {
  const bytes = crypto.getRandomValues(new Uint8Array(32));
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return prefix +
    btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}
async function readBody(req: Request): Promise<Record<string, unknown> | null> {
  const raw = await req.text();
  if (new TextEncoder().encode(raw).byteLength > 160 * 1024) return null;
  try {
    const value = JSON.parse(raw);
    return value && typeof value === "object" && !Array.isArray(value)
      ? value
      : null;
  } catch {
    return null;
  }
}
async function workerFromRequest(req: Request) {
  const match = (req.headers.get("authorization") ?? "").match(
    /^Bearer\s+(pnsw_[A-Za-z0-9_-]{40,100})$/,
  );
  if (!match) return null;
  const hash = await digest(match[1]);
  const rows = await db<
    Array<{ worker_id: string; owner_id: string; enabled: boolean }>
  >(
    `pns_workers?select=worker_id,owner_id,enabled&token_hash=eq.${hash}&enabled=eq.true&revoked_at=is.null&limit=1`,
  );
  return rows[0] ?? null;
}
async function evidenceItems(
  value: unknown,
): Promise<Record<string, unknown>[] | null> {
  if (value === undefined) return [];
  if (!Array.isArray(value) || value.length > 5) return null;
  const result: Record<string, unknown>[] = [];
  for (const item of value) {
    if (!item || typeof item !== "object" || Array.isArray(item)) return null;
    const evidence = item as Record<string, unknown>;
    const kind = evidence.evidence_type;
    const payload = evidence.payload;
    if (
      !["ui_snapshot", "ocr", "screen_classification", "worker_diagnostic"]
        .includes(String(kind)) ||
      !payload || typeof payload !== "object" || Array.isArray(payload)
    ) return null;
    const encoded = JSON.stringify(payload);
    const size = new TextEncoder().encode(encoded).byteLength;
    if (size < 1 || size > 128 * 1024) return null;
    result.push({
      evidence_type: kind,
      payload,
      sha256: await digest(encoded),
    });
  }
  if (
    new TextEncoder().encode(JSON.stringify(result)).byteLength > 128 * 1024
  ) return null;
  return result;
}
Deno.serve(async (req: Request) => {
  if (req.method === "GET") {
    return json({
      ok: true,
      service: "pns-worker",
      contract: "0.1",
      configured: Boolean(SUPABASE_URL && SERVICE_KEY),
    });
  }
  if (req.method !== "POST") return fail("method_not_allowed", 405);
  let body: Record<string, unknown> | null;
  try {
    body = await readBody(req);
  } catch {
    return fail("invalid_request", 400);
  }
  if (!body) return fail("invalid_request_or_payload_too_large", 400);
  try {
    if (body.action === "enroll") {
      const code = typeof body.pairing_code === "string"
        ? body.pairing_code
        : "";
      if (!/^pnsp_[A-Za-z0-9_-]{40,100}$/.test(code)) {
        return fail("pairing_code_invalid", 400);
      }
      const workerId = `pns_android_${crypto.randomUUID()}`;
      const token = randomSecret("pnsw_");
      const capabilities =
        body.capabilities && typeof body.capabilities === "object" &&
          !Array.isArray(body.capabilities)
          ? body.capabilities
          : {};
      if (
        new TextEncoder().encode(JSON.stringify(capabilities)).byteLength > 4096
      ) return fail("invalid_capabilities", 400);
      await db("rpc/pns_enroll_worker", "POST", {
        p_code_hash: await digest(code),
        p_worker_id: workerId,
        p_token_hash: await digest(token),
        p_capabilities: capabilities,
      });
      return json({
        ok: true,
        worker_id: workerId,
        token,
        token_format: "pnsw_",
        token_shown_once: true,
      });
    }
    const worker = await workerFromRequest(req);
    if (!worker) return fail("unauthorized", 401);
    const action = body.action;
    if (action === "heartbeat") {
      const alive = await db<boolean>("rpc/pns_heartbeat_worker", "POST", {
        p_worker_id: worker.worker_id,
      });
      if (!alive) return fail("worker_disabled", 403);
      if (
        body.capabilities && typeof body.capabilities === "object" &&
        !Array.isArray(body.capabilities)
      ) {
        if (
          new TextEncoder().encode(JSON.stringify(body.capabilities))
            .byteLength > 4096
        ) return fail("invalid_capabilities", 400);
        await db(
          `pns_workers?worker_id=eq.${
            encodeURIComponent(worker.worker_id)
          }&owner_id=eq.${encodeURIComponent(worker.owner_id)}`,
          "PATCH",
          {
            capabilities: body.capabilities,
            updated_at: new Date().toISOString(),
          },
        );
      }
      return json({ ok: true, heartbeat: true });
    }
    if (action === "claim") {
      const rows = await db<Record<string, unknown>[]>(
        "rpc/pns_claim_next_task",
        "POST",
        {
          p_worker_id: worker.worker_id,
          p_lease_seconds: 90,
        },
      );
      return json({ ok: true, task: rows?.[0] ?? null });
    }
    if (action === "heartbeat_task") {
      if (typeof body.task_id !== "string") return fail("invalid_task_id", 400);
      const lease = await db<string>("rpc/pns_heartbeat_task", "POST", {
        p_worker_id: worker.worker_id,
        p_task_id: body.task_id,
        p_lease_seconds: 90,
      });
      return json({ ok: true, lease_expires_at: lease });
    }
    if (action === "complete" || action === "fail") {
      if (typeof body.task_id !== "string") return fail("invalid_task_id", 400);
      const evidence = await evidenceItems(body.evidence);
      if (!evidence) return fail("invalid_evidence", 400);
      const success = action === "complete";
      const result = await db<Record<string, unknown>>(
        "rpc/pns_report_task",
        "POST",
        {
          p_worker_id: worker.worker_id,
          p_task_id: body.task_id,
          p_report_status: success ? "succeeded" : "failed",
          p_result: success && body.result && typeof body.result === "object" &&
              !Array.isArray(body.result)
            ? body.result
            : null,
          p_error_code: typeof body.error_code === "string"
            ? body.error_code.slice(0, 80)
            : null,
          p_error: success
            ? null
            : (typeof body.error === "string"
              ? body.error.slice(0, 500)
              : "worker_failure"),
          p_retryable: !success && body.retryable === true,
          p_evidence: evidence,
        },
      );
      return json({ ok: true, report: result });
    }
    if (action === "progress") {
      if (
        typeof body.task_id !== "string" || typeof body.progress !== "object" ||
        !body.progress || Array.isArray(body.progress)
      ) return fail("invalid_progress", 400);
      const detail = JSON.stringify(body.progress);
      if (new TextEncoder().encode(detail).byteLength > 8192) {
        return fail("progress_too_large", 413);
      }
      await db<boolean>("rpc/pns_append_task_progress", "POST", {
        p_worker_id: worker.worker_id,
        p_task_id: body.task_id,
        p_details: body.progress,
      });
      return json({ ok: true, progress_recorded: true });
    }
    return fail("unsupported_action", 400);
  } catch (error) {
    const message = error instanceof Error ? error.message : "";
    if (message.includes("pairing code is invalid")) {
      return fail("pairing_code_invalid_or_expired", 401);
    }
    if (
      message.includes("task is not leased") ||
      message.includes("lease has expired")
    ) return fail("task_not_leased", 409);
    if (message.includes("Worker is not enabled")) {
      return fail("worker_disabled", 403);
    }
    const databaseCode = message.match(/^database_http_\d+/)?.[0];
    console.error(
      "pns-worker request failed",
      databaseCode ?? "internal_error",
    );
    return fail("internal_error", 500);
  }
});
