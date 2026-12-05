import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import {
  boundedString,
  DatabaseError,
  db,
  isRecord,
  isUuid,
  json,
  randomHex,
  readJson,
  rpc,
  serviceKey,
  SUPABASE_URL,
} from "./runtime.ts";
import { pnsSentinelCorsHeaders, withPnsSentinelCors } from "./cors.ts";
import {
  isInteractiveWorkerCompatible,
  MIN_INTERACTIVE_WORKER_VERSION,
  validatePnsTaskCreate,
} from "./task_contract.ts";

const MAX_REQUEST_BYTES = 32 * 1024;

type AuthUser = { id: string };
type TaskRow = Record<string, unknown> & { id: string; status: string };

function hasExactKeys(
  value: Record<string, unknown>,
  required: string[],
  optional: string[] = [],
): boolean {
  const keys = Object.keys(value);
  return required.every((key) => keys.includes(key)) &&
    keys.every((key) => required.includes(key) || optional.includes(key));
}

async function authenticateOwner(req: Request): Promise<string | null> {
  const match = (req.headers.get("authorization") ?? "").match(
    /^Bearer\s+(\S+)$/i,
  );
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
  if (!match || !anonKey || !SUPABASE_URL) return null;
  const response = await fetch(`${SUPABASE_URL}/auth/v1/user`, {
    headers: { apikey: anonKey, authorization: `Bearer ${match[1]}` },
  });
  if (!response.ok) return null;
  const user = await response.json() as AuthUser;
  if (!user?.id || !isUuid(user.id)) return null;
  const owners = await db<Array<{ owner_id: string }>>(
    `pns_owners?select=owner_id&owner_id=eq.${user.id}&status=eq.active&limit=1`,
  );
  return owners.length ? user.id : null;
}

async function handleRequest(req: Request): Promise<Response> {
  if (req.method === "GET") {
    return json({
      ok: true,
      service: "pns-sentinel",
      configured: Boolean(serviceKey() && Deno.env.get("SUPABASE_ANON_KEY")),
    });
  }
  if (req.method !== "POST") {
    return json({ ok: false, error: "method_not_allowed" }, 405);
  }
  if (!serviceKey() || !Deno.env.get("SUPABASE_ANON_KEY")) {
    return json({ ok: false, error: "service_unavailable" }, 503);
  }

  const body = await readJson(req, MAX_REQUEST_BYTES);
  if (!body) {
    return json({ ok: false, error: "invalid_or_oversized_json" }, 400);
  }
  try {
    const ownerId = await authenticateOwner(req);
    if (!ownerId) {
      return json(
        { ok: false, error: "unauthorized_or_owner_not_enrolled" },
        401,
      );
    }

    switch (body.action) {
      case "create_task": {
        if (!hasExactKeys(body, ["action", "task"])) {
          return json({ ok: false, error: "invalid_request_fields" }, 400);
        }
        const validation = validatePnsTaskCreate(body.task);
        if (!validation.ok) {
          return json({
            ok: false,
            error: "invalid_task",
            details: validation.errors,
          }, 400);
        }
        const task = validation.value;
        if (task.payload.safety_class === "interactive_ui") {
          const workers = await db<Array<{
            worker_id: string;
            capabilities: unknown;
          }>>(
            `pns_workers?select=worker_id,capabilities&owner_id=eq.${ownerId}&enabled=eq.true&revoked_at=is.null`,
          );
          const incompatibleWorkers = workers.filter((worker) =>
            !isInteractiveWorkerCompatible(worker.capabilities, task.payload.game_package)
          );
          if (workers.length === 0 || incompatibleWorkers.length > 0) {
            return json({
              ok: false,
              error: "worker_upgrade_required",
              required_worker_version: MIN_INTERACTIVE_WORKER_VERSION,
              incompatible_worker_count: Math.max(incompatibleWorkers.length, workers.length === 0 ? 1 : 0),
            }, 409);
          }
        }
        const created = await rpc<{ task: TaskRow; created: boolean }> (
          "pns_create_task",
          {
            p_owner_id: ownerId,
            p_task_type: task.task_type,
            p_payload: task.payload,
            p_idempotency_key: task.idempotency_key,
            p_priority: 0,
            p_scheduled_at: new Date().toISOString(),
            p_max_attempts: 3,
          },
        );
        return json(
          { ok: true, task: created.task, created: created.created },
          created.created ? 201 : 200,
        );
      }
      case "get_task": {
        if (!hasExactKeys(body, ["action", "task_id"])) {
          return json({ ok: false, error: "invalid_request_fields" }, 400);
        }
        if (!isUuid(body.task_id)) {
          return json({ ok: false, error: "invalid_task_id" }, 400);
        }
        const rows = await db<TaskRow[]>(
          `pns_tasks?select=id,task_type,payload,status,priority,scheduled_at,attempts,max_attempts,lease_expires_at,started_at,finished_at,result,last_error,created_at,updated_at&id=eq.${body.task_id}&owner_id=eq.${ownerId}&limit=1`,
        );
        if (!rows.length) return json({ ok: false, error: "not_found" }, 404);
        const events = await db<Array<Record<string, unknown>>>(
          `pns_task_events?select=event_type,details,created_at&task_id=eq.${body.task_id}&owner_id=eq.${ownerId}&order=created_at.asc&limit=100`,
        );
        const evidence = await db<Array<Record<string, unknown>>>(
          `pns_task_evidence?select=id,attempt,evidence_type,payload_bytes,sha256,created_at&task_id=eq.${body.task_id}&owner_id=eq.${ownerId}&order=created_at.asc&limit=25`,
        );
        return json({ ok: true, task: rows[0], events, evidence });
      }
      case "list_tasks": {
        if (!hasExactKeys(body, ["action"], ["limit"])) {
          return json({ ok: false, error: "invalid_request_fields" }, 400);
        }
        if (body.limit !== undefined && !Number.isInteger(body.limit)) {
          return json({ ok: false, error: "invalid_limit" }, 400);
        }
        const limit = body.limit === undefined
          ? 20
          : Math.max(1, Math.min(50, Number(body.limit)));
        const rows = await db<TaskRow[]>(
          `pns_tasks?select=id,task_type,status,priority,scheduled_at,attempts,max_attempts,started_at,finished_at,last_error,created_at,updated_at&owner_id=eq.${ownerId}&order=created_at.desc&limit=${limit}`,
        );
        return json({ ok: true, tasks: rows });
      }
      case "cancel_task": {
        if (!hasExactKeys(body, ["action", "task_id"])) {
          return json({ ok: false, error: "invalid_request_fields" }, 400);
        }
        if (!isUuid(body.task_id)) {
          return json({ ok: false, error: "invalid_task_id" }, 400);
        }
        const result = await rpc<
          { cancelled: boolean; status: string | null }
        >(
          "pns_cancel_task",
          {
            p_owner_id: ownerId,
            p_task_id: body.task_id,
          },
        );
        if (!result.status) {
          return json({ ok: false, error: "not_found" }, 404);
        }
        if (!result.cancelled) {
          return json({
            ok: false,
            error: "task_not_cancellable",
            status: result.status,
          }, 409);
        }
        return json({ ok: true, task_id: body.task_id, status: "cancelled" });
      }
      case "create_pairing_code": {
        if (!hasExactKeys(body, ["action"], ["label"])) {
          return json({ ok: false, error: "invalid_request_fields" }, 400);
        }
        const label = body.label === undefined
          ? "PNS Sentinel Worker"
          : boundedString(body.label, 120);
        if (!label) {
          return json({ ok: false, error: "invalid_worker_label" }, 400);
        }
        const code = `pnsp_${randomHex(12)}`;
        const expiresAt = await rpc<string>("pns_create_pairing_code", {
          p_owner_id: ownerId,
          p_code_hash: await (async () => {
            const bytes = new TextEncoder().encode(code);
            const digest = await crypto.subtle.digest("SHA-256", bytes);
            return Array.from(
              new Uint8Array(digest),
              (b) => b.toString(16).padStart(2, "0"),
            ).join("");
          })(),
          p_label: label,
          p_ttl_seconds: 300,
        });
        return json({ ok: true, pairing_code: code, expires_at: expiresAt });
      }
      case "revoke_worker": {
        if (!hasExactKeys(body, ["action", "worker_id"])) {
          return json({ ok: false, error: "invalid_request_fields" }, 400);
        }
        const workerId = boundedString(body.worker_id, 128);
        if (!workerId || !/^[A-Za-z0-9._:-]+$/.test(workerId)) {
          return json({ ok: false, error: "invalid_worker_id" }, 400);
        }
        const changed = await db<Array<{ worker_id: string }>>(
          `pns_workers?worker_id=eq.${
            encodeURIComponent(workerId)
          }&owner_id=eq.${ownerId}&enabled=eq.true`,
          "PATCH",
          {
            enabled: false,
            revoked_at: new Date().toISOString(),
            updated_at: new Date().toISOString(),
          },
        );
        if (!changed.length) {
          return json({
            ok: false,
            error: "worker_not_found_or_already_revoked",
          }, 404);
        }
        return json({ ok: true, worker_id: workerId, revoked: true });
      }
      default:
        return json({ ok: false, error: "unknown_action" }, 400);
    }
  } catch (error) {
    const message = error instanceof Error ? error.message : "unknown";
    if (error instanceof DatabaseError && error.code === "23505") {
      return json({ ok: false, error: "idempotency_conflict" }, 409);
    }
    if (error instanceof DatabaseError && error.code === "42501") {
      return json({ ok: false, error: "owner_not_enrolled" }, 403);
    }
    console.error("pns_sentinel_request_failed", message.slice(0, 120));
    return json({ ok: false, error: "request_failed" }, 502);
  }
}

export const createPnsSentinelHandler = async (
  req: Request,
): Promise<Response> => {
  const origin = req.headers.get("origin");
  if (req.method === "OPTIONS") {
    const headers = pnsSentinelCorsHeaders(origin);
    if (!headers["access-control-allow-origin"]) {
      return new Response(null, { status: 403 });
    }
    return new Response(null, { status: 204, headers });
  }
  return withPnsSentinelCors(await handleRequest(req), origin);
};

if (import.meta.main) Deno.serve(createPnsSentinelHandler);
