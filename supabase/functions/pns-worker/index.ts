import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import {
  boundedString,
  DatabaseError,
  db,
  isRecord,
  isUuid,
  json,
  preflight,
  randomHex,
  readJson,
  rpc,
  serviceKey,
  sha256Hex,
} from "../_shared/pns/runtime.ts";

const MAX_REQUEST_BYTES = 160 * 1024;
const TOKEN_PATTERN = /^pnsw_(?:[0-9a-f]{64}|[A-Za-z0-9_-]{40,100})$/;
const WORKER_ID_PATTERN = /^[A-Za-z0-9._:-]{1,128}$/;
const EVIDENCE_TYPES = new Set([
  "ui_snapshot",
  "ocr",
  "screen_classification",
  "worker_diagnostic",
  "agent_event_timeline",
]);

function hasExactKeys(
  value: Record<string, unknown>,
  required: string[],
  optional: string[] = [],
): boolean {
  const keys = Object.keys(value);
  return required.every((key) => keys.includes(key)) &&
    keys.every((key) => required.includes(key) || optional.includes(key));
}

function workerMetadata(value: unknown): Record<string, string> | null {
  if (!isRecord(value)) return null;
  const allowedKeys = new Set([
    "protocol",
    "app_version",
    "game_package",
    // Older Worker builds send this field. It is validated for compatibility,
    // then deliberately discarded because feature grants are owner-managed.
    "features",
  ]);
  if (Object.keys(value).some((key) => !allowedKeys.has(key))) return null;
  if (
    typeof value.protocol !== "string" ||
    !["pns-worker/0.1", "pns-worker-v0.1"].includes(value.protocol) ||
    typeof value.app_version !== "string" ||
    !/^[0-9]+\.[0-9]+\.[0-9]+-pns-sentinel$/.test(value.app_version) ||
    value.game_package !== "com.global.ztmslg"
  ) return null;
  if (
    value.features !== undefined &&
    (!Array.isArray(value.features) ||
      value.features.length > 16 ||
      value.features.some((item) =>
        typeof item !== "string" || item.length > 64
      ))
  ) return null;
  return {
    protocol: "pns-worker/0.1",
    app_version: value.app_version,
    game_package: value.game_package,
  };
}

type WorkerRecord = { worker_id: string; owner_id: string };

async function authenticateWorker(req: Request): Promise<WorkerRecord | null> {
  const match = (req.headers.get("authorization") ?? "").match(
    /^Bearer\s+(\S+)$/i,
  );
  if (!match || !TOKEN_PATTERN.test(match[1])) return null;
  const tokenHash = await sha256Hex(match[1]);
  const workers = await db<WorkerRecord[]>(
    `pns_workers?select=worker_id,owner_id&token_hash=eq.${tokenHash}&enabled=eq.true&revoked_at=is.null&limit=1`,
  );
  const worker = workers[0];
  if (!worker) return null;
  const owners = await db<Array<{ owner_id: string }>>(
    `pns_owners?select=owner_id&owner_id=eq.${worker.owner_id}&status=eq.active&limit=1`,
  );
  return owners.length ? worker : null;
}

function evidenceForRpc(
  value: unknown,
): Array<{ evidence_type: string; payload: Record<string, unknown> }> | null {
  if (value === undefined) return [];
  if (!Array.isArray(value) || value.length > 5) return null;
  const result: Array<
    { evidence_type: string; payload: Record<string, unknown> }
  > = [];
  let total = 0;
  for (const item of value) {
    if (
      !isRecord(item) ||
      Object.keys(item).sort().join(",") !== "evidence_type,payload" ||
      typeof item.evidence_type !== "string" ||
      !EVIDENCE_TYPES.has(item.evidence_type) || !isRecord(item.payload)
    ) return null;
    const encoded = JSON.stringify(item.payload);
    total += new TextEncoder().encode(encoded).length;
    if (total > 128 * 1024) return null;
    result.push({ evidence_type: item.evidence_type, payload: item.payload });
  }
  return result;
}

export const createPnsWorkerHandler = async (req: Request) => {
  if (req.method === "OPTIONS") return preflight();
  if (req.method === "GET") {
    return json({
      ok: true,
      service: "pns-worker",
      configured: Boolean(serviceKey()),
    });
  }
  if (req.method !== "POST") {
    return json({ ok: false, error: "method_not_allowed" }, 405);
  }
  if (!serviceKey()) {
    return json({ ok: false, error: "service_unavailable" }, 503);
  }

  const body = await readJson(req, MAX_REQUEST_BYTES);
  if (!body) {
    return json({ ok: false, error: "invalid_or_oversized_json" }, 400);
  }
  const action = body.action;

  try {
    if (action === "enroll") {
      if (
        !hasExactKeys(body, ["action", "pairing_code", "worker_id"], [
          "capabilities",
        ])
      ) {
        return json({ ok: false, error: "invalid_request_fields" }, 400);
      }
      const code = boundedString(body.pairing_code, 80);
      const workerId = typeof body.worker_id === "string" &&
          WORKER_ID_PATTERN.test(body.worker_id)
        ? body.worker_id
        : null;
      const capabilities = body.capabilities === undefined
        ? {}
        : workerMetadata(body.capabilities);
      if (!code || !workerId || capabilities === null) {
        return json({ ok: false, error: "invalid_enrollment_request" }, 400);
      }
      const clientAddress = req.headers.get("cf-connecting-ip");
      if (!clientAddress) {
        return json({ ok: false, error: "client_identity_unavailable" }, 503);
      }
      const codeHash = await sha256Hex(code);
      const rateLimit = await rpc<{
        allowed: boolean;
        retry_after_seconds: number;
      }>("pns_check_pairing_rate_limit", {
        p_client_hash: await sha256Hex(clientAddress),
        p_code_hash: codeHash,
      });
      if (!rateLimit.allowed) {
        return new Response(
          JSON.stringify({
            ok: false,
            error: "pairing_rate_limited",
          }),
          {
            status: 429,
            headers: {
              "content-type": "application/json; charset=utf-8",
              "cache-control": "no-store",
              "retry-after": String(rateLimit.retry_after_seconds),
              "access-control-allow-origin": "*",
              "access-control-expose-headers": "retry-after",
            },
          },
        );
      }
      const token = `pnsw_${randomHex(32)}`;
      const enrolled = await rpc<{ owner_id: string; worker_id: string }>(
        "pns_enroll_worker",
        {
          p_code_hash: codeHash,
          p_worker_id: workerId,
          p_token_hash: await sha256Hex(token),
          p_capabilities: capabilities,
        },
      );
      return json({
        ok: true,
        worker_id: enrolled.worker_id,
        worker_token: token,
      });
    }

    const worker = await authenticateWorker(req);
    if (!worker) return json({ ok: false, error: "unauthorized" }, 401);

    if (action === "heartbeat") {
      if (!hasExactKeys(body, ["action"], ["capabilities"])) {
        return json({ ok: false, error: "invalid_request_fields" }, 400);
      }
      const metadata = body.capabilities === undefined
        ? null
        : workerMetadata(body.capabilities);
      if (body.capabilities !== undefined && metadata === null) {
        return json({ ok: false, error: "invalid_worker_metadata" }, 400);
      }
      const ok = await rpc<boolean>("pns_heartbeat_worker", {
        p_worker_id: worker.worker_id,
        p_capabilities: metadata,
      });
      if (!ok) return json({ ok: false, error: "worker_disabled" }, 403);
      return json({ ok: true, worker_id: worker.worker_id });
    }

    if (action === "claim") {
      if (!hasExactKeys(body, ["action"])) {
        return json({ ok: false, error: "invalid_request_fields" }, 400);
      }
      const tasks = await rpc<Array<Record<string, unknown>>>(
        "pns_claim_next_task",
        {
          p_worker_id: worker.worker_id,
          p_lease_seconds: 90,
        },
      );
      const claimed = tasks?.[0];
      if (!claimed) return json({ ok: true, task: null });
      const payload = isRecord(claimed.payload) ? claimed.payload : {};
      return json({
        ok: true,
        task: {
          id: claimed.id,
          task_type: claimed.task_type,
          schema_version: payload.schema_version,
          game_package: payload.game_package,
          scenario_name: payload.scenario_name,
          safety_class: payload.safety_class,
          steps: payload.steps,
          attempt: claimed.attempts,
          max_attempts: claimed.max_attempts,
          lease_expires_at: claimed.lease_expires_at,
        },
      });
    }

    if (action === "heartbeat_task") {
      if (!hasExactKeys(body, ["action", "task_id"])) {
        return json({ ok: false, error: "invalid_request_fields" }, 400);
      }
      if (!isUuid(body.task_id)) {
        return json({ ok: false, error: "invalid_task_id" }, 400);
      }
      const lease = await rpc<string>("pns_heartbeat_task", {
        p_worker_id: worker.worker_id,
        p_task_id: body.task_id,
        p_lease_seconds: 90,
      });
      return json({
        ok: true,
        task_id: body.task_id,
        lease_expires_at: lease,
      });
    }

    if (action === "progress") {
      if (!hasExactKeys(body, ["action", "task_id", "details"])) {
        return json({ ok: false, error: "invalid_request_fields" }, 400);
      }
      if (!isUuid(body.task_id) || !isRecord(body.details)) {
        return json({ ok: false, error: "invalid_progress_request" }, 400);
      }
      const encoded = JSON.stringify(body.details);
      if (new TextEncoder().encode(encoded).length > 4096) {
        return json({ ok: false, error: "progress_too_large" }, 413);
      }
      await rpc<boolean>("pns_append_task_progress", {
        p_worker_id: worker.worker_id,
        p_task_id: body.task_id,
        p_details: body.details,
      });
      return json({ ok: true, task_id: body.task_id });
    }

    if (action === "complete" || action === "fail") {
      const required = action === "complete"
        ? ["action", "task_id", "result"]
        : ["action", "task_id", "error"];
      const optional = action === "complete"
        ? ["evidence"]
        : ["evidence", "retryable", "error_code"];
      if (!hasExactKeys(body, required, optional)) {
        return json({ ok: false, error: "invalid_request_fields" }, 400);
      }
      if (!isUuid(body.task_id)) {
        return json({ ok: false, error: "invalid_task_id" }, 400);
      }
      const evidenceItems = evidenceForRpc(body.evidence);
      if (!evidenceItems) {
        return json({ ok: false, error: "invalid_evidence" }, 400);
      }
      const evidence = await Promise.all(evidenceItems.map(async (item) => ({
        ...item,
        sha256: await sha256Hex(JSON.stringify(item.payload)),
      })));
      if (action === "complete" && !isRecord(body.result)) {
        return json({ ok: false, error: "result_object_required" }, 400);
      }
      if (action === "fail" && !boundedString(body.error, 500)) {
        return json({ ok: false, error: "error_message_required" }, 400);
      }
      if (
        action === "fail" && body.retryable !== undefined &&
        typeof body.retryable !== "boolean"
      ) {
        return json({ ok: false, error: "invalid_retryable_flag" }, 400);
      }
      const errorCode = body.error_code === undefined
        ? null
        : boundedString(body.error_code, 64);
      if (
        body.error_code !== undefined &&
        (!errorCode || !/^[a-z][a-z0-9_]{0,63}$/.test(errorCode))
      ) {
        return json({ ok: false, error: "invalid_error_code" }, 400);
      }
      const result = await rpc<Record<string, unknown>>("pns_report_task", {
        p_worker_id: worker.worker_id,
        p_task_id: body.task_id,
        p_report_status: action === "complete" ? "succeeded" : "failed",
        p_result: action === "complete" ? body.result : null,
        p_error_code: errorCode,
        p_error: action === "fail" ? String(body.error).slice(0, 500) : null,
        p_retryable: action === "fail" && body.retryable === true,
        p_evidence: evidence,
      });
      return json({ ok: true, report: result });
    }

    return json({ ok: false, error: "unknown_action" }, 400);
  } catch (error) {
    const message = error instanceof Error ? error.message : "unknown";
    if (error instanceof DatabaseError) {
      if (error.code === "42501") {
        return json({ ok: false, error: "unauthorized" }, 401);
      }
      if (error.code === "40001") {
        return json({ ok: false, error: "lease_conflict" }, 409);
      }
      if (error.code === "22023") {
        return json({ ok: false, error: "invalid_request" }, 400);
      }
      if (error.code === "23505") {
        return json({ ok: false, error: "worker_conflict" }, 409);
      }
    }
    console.error("pns_worker_request_failed", message.slice(0, 120));
    return json({ ok: false, error: "request_failed" }, 502);
  }
};

if (import.meta.main) Deno.serve(createPnsWorkerHandler);
