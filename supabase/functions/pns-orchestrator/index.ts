import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { validatePnsTaskCreate } from "../_shared/pns/task_contract.ts";
import { planDailyQuestActions, validateQuestObservations } from "../_shared/pns/quest_action_planner.ts";
import { pnsCorsHeaders, withPnsCors } from "./cors.ts";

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
function randomCode(prefix: string): string {
  const bytes = crypto.getRandomValues(new Uint8Array(32));
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return prefix +
    btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}
async function readBody(req: Request): Promise<Record<string, unknown> | null> {
  const raw = await req.text();
  if (new TextEncoder().encode(raw).byteLength > 32768) return null;
  try {
    const value = JSON.parse(raw);
    return value && typeof value === "object" && !Array.isArray(value)
      ? value
      : null;
  } catch {
    return null;
  }
}
async function ownerFromRequest(req: Request): Promise<string | null> {
  const auth = req.headers.get("authorization") ?? "";
  const match = auth.match(/^Bearer\s+([^\s]+)$/i);
  if (!match || !SUPABASE_URL || !SERVICE_KEY) return null;
  const response = await fetch(`${SUPABASE_URL}/auth/v1/user`, {
    headers: { apikey: SERVICE_KEY, authorization: `Bearer ${match[1]}` },
  });
  if (!response.ok) return null;
  const user = await response.json() as { id?: string };
  if (!user.id) return null;
  const owners = await db<Array<{ owner_id: string; status: string }>>(
    `pns_owners?select=owner_id,status&owner_id=eq.${
      encodeURIComponent(user.id)
    }&limit=1`,
  );
  return owners[0]?.status === "active" ? owners[0].owner_id : null;
}

async function handleRequest(req: Request): Promise<Response> {
  if (req.method === "GET") {
    return json({
      ok: true,
      service: "pns-orchestrator",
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
    const ownerId = await ownerFromRequest(req);
    if (!ownerId) return fail("unauthorized_or_pns_owner_inactive", 401);
    const action = body.action;
    if (action === "plan_daily_quests") {
      if (!validateQuestObservations(body.observations)) {
        return fail("invalid_quest_observations", 400);
      }
      return json({
        ok: true,
        planner: "pns_daily_quest_intents_v1",
        plan: planDailyQuestActions(body.observations),
      });
    }
    if (action === "create_task") {
      const validation = validatePnsTaskCreate(body.task);
      if (!validation.ok) {
        return json({
          ok: false,
          error: "invalid_task",
          details: validation.errors,
        }, 400);
      }
      const task = validation.value;
      const result = await db<
        { task: Record<string, unknown>; created: boolean }
      >(
        "rpc/pns_create_task",
        "POST",
        {
          p_owner_id: ownerId,
          p_task_type: task.task_type,
          p_payload: task.payload,
          p_idempotency_key: task.idempotency_key,
        },
      );
      return json({ ok: true, task: result.task, created: result.created });
    }
    if (action === "get_task") {
      if (typeof body.task_id !== "string") return fail("invalid_task_id", 400);
      const rows = await db<Record<string, unknown>[]>(
        `pns_tasks?select=id,task_type,payload,status,priority,scheduled_at,attempts,max_attempts,created_at,started_at,finished_at,result,last_error&owner_id=eq.${
          encodeURIComponent(ownerId)
        }&id=eq.${encodeURIComponent(body.task_id)}&limit=1`,
      );
      return rows[0]
        ? json({ ok: true, task: rows[0] })
        : fail("task_not_found", 404);
    }
    if (action === "list_tasks") {
      const limit = Number.isInteger(body.limit)
        ? Math.max(1, Math.min(50, Number(body.limit)))
        : 20;
      const rows = await db<Record<string, unknown>[]>(
        `pns_tasks?select=id,task_type,status,priority,scheduled_at,attempts,max_attempts,created_at,finished_at,last_error&owner_id=eq.${
          encodeURIComponent(ownerId)
        }&order=created_at.desc&limit=${limit}`,
      );
      return json({ ok: true, tasks: rows });
    }
    if (action === "cancel_task") {
      if (typeof body.task_id !== "string") return fail("invalid_task_id", 400);
      const result = await db<Record<string, unknown>>(
        "rpc/pns_cancel_task",
        "POST",
        {
          p_owner_id: ownerId,
          p_task_id: body.task_id,
        },
      );
      return json({ ok: true, result });
    }
    if (action === "create_pairing_code") {
      const label = typeof body.label === "string"
        ? body.label.trim().slice(0, 120)
        : "PnS Android Worker";
      if (!label) return fail("invalid_worker_label", 400);
      const code = randomCode("pnsp_");
      const expiresAt = await db<string>(
        "rpc/pns_create_pairing_code",
        "POST",
        {
          p_owner_id: ownerId,
          p_code_hash: await digest(code),
          p_label: label,
          p_ttl_seconds: 300,
        },
      );
      return json({
        ok: true,
        pairing_code: code,
        expires_at: expiresAt,
        single_use: true,
      });
    }
    if (action === "revoke_worker") {
      if (typeof body.worker_id !== "string" || body.worker_id.length > 128) {
        return fail("invalid_worker_id", 400);
      }
      const revoked = await db<boolean>("rpc/pns_revoke_worker", "POST", {
        p_owner_id: ownerId,
        p_worker_id: body.worker_id,
      });
      if (!revoked) return fail("worker_not_found", 404);
      return json({ ok: true, worker_id: body.worker_id, revoked: true });
    }
    return fail("unsupported_action", 400);
  } catch (error) {
    const message = error instanceof Error ? error.message : "";
    if (message.includes("idempotency key already used")) {
      return fail("idempotency_conflict", 409);
    }
    if (message.includes("only queued tasks")) {
      return fail("task_not_cancellable", 409);
    }
    if (message.includes("task not found")) return fail("task_not_found", 404);
    const databaseCode = message.match(/^database_http_\d+/)?.[0];
    console.error(
      "pns-orchestrator request failed",
      databaseCode ?? "internal_error",
    );
    return fail("internal_error", 500);
  }
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    const headers = pnsCorsHeaders(req.headers.get("origin"));
    if (!headers["access-control-allow-origin"]) {
      return new Response(null, { status: 403 });
    }
    return new Response(null, { status: 204, headers });
  }
  return withPnsCors(await handleRequest(req), req.headers.get("origin"));
});
