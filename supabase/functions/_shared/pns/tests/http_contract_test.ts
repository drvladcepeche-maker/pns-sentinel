import { assert, assertEquals, assertMatch } from "jsr:@std/assert";
import { buildScenario } from "../scenarios.ts";

const OWNER_ID = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
const TASK_ID = "11111111-1111-4111-8111-111111111111";
const WORKER_ID = "http-test-worker";
const WORKER_TOKEN = `pnsw_${"A".repeat(43)}`; // Legacy base64url token remains valid during rotation.

function jsonResponse(value: unknown, status = 200): Response {
  return new Response(JSON.stringify(value), {
    status,
    headers: { "content-type": "application/json" },
  });
}

async function sha256Hex(value: string): Promise<string> {
  const digest = await crypto.subtle.digest(
    "SHA-256",
    new TextEncoder().encode(value),
  );
  return Array.from(
    new Uint8Array(digest),
    (byte) => byte.toString(16).padStart(2, "0"),
  ).join("");
}

Deno.test("PNS Sentinel operator and Worker handlers enforce their HTTP contracts", async () => {
  const oldUrl = Deno.env.get("SUPABASE_URL");
  const oldAnon = Deno.env.get("SUPABASE_ANON_KEY");
  const oldService = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  let ownerActive = true;
  let rateLimited = false;
  let workerEnabled = true;
  const rpcCalls: Array<{ name: string; body: Record<string, unknown> }> = [];
  const databaseQueries: string[] = [];

  const mockSupabase = Deno.serve(
    { hostname: "127.0.0.1", port: 0, onListen: () => {} },
    async (req) => {
      const url = new URL(req.url);
      if (url.pathname === "/auth/v1/user") {
        return req.headers.get("authorization") === "Bearer valid-owner-token"
          ? jsonResponse({ id: OWNER_ID })
          : jsonResponse({ message: "invalid token" }, 401);
      }
      if (!url.pathname.startsWith("/rest/v1/")) {
        return jsonResponse({ message: "not found" }, 404);
      }
      const resource = url.pathname.slice("/rest/v1/".length);
      if (resource.startsWith("rpc/")) {
        const name = resource.slice(4);
        const body = await req.json() as Record<string, unknown>;
        rpcCalls.push({ name, body });
        switch (name) {
          case "pns_create_task":
            return jsonResponse({
              task: { id: TASK_ID, status: "queued" },
              created: true,
            });
          case "pns_cancel_task":
            return jsonResponse({ cancelled: true, status: "cancelled" });
          case "pns_check_pairing_rate_limit":
            return jsonResponse({
              allowed: !rateLimited,
              retry_after_seconds: 42,
            });
          case "pns_enroll_worker":
            return jsonResponse({
              owner_id: OWNER_ID,
              worker_id: body.p_worker_id,
            });
          case "pns_heartbeat_worker":
          case "pns_append_task_progress":
            return jsonResponse(true);
          case "pns_claim_next_task":
            return jsonResponse([{
              id: TASK_ID,
              task_type: "inspect_quests",
              payload: {
                schema_version: 1,
                game_package: "com.global.ztmslg",
                scenario_name: "quests_overview",
                safety_class: "read_only",
                steps: buildScenario("quests_overview", "com.global.ztmslg"),
              },
              attempts: 1,
              max_attempts: 3,
              lease_expires_at: "2026-12-03T18:00:00.000Z",
            }]);
          case "pns_heartbeat_task":
            return jsonResponse("2026-12-03T18:00:00.000Z");
          case "pns_report_task":
            return jsonResponse({ status: "succeeded" });
          default:
            return jsonResponse([]);
        }
      }
      databaseQueries.push(`${req.method} ${url.pathname}${url.search}`);
      if (resource === "pns_owners") {
        const requestedOwner = url.searchParams.get("owner_id")?.replace(
          "eq.",
          "",
        );
        return jsonResponse(
          ownerActive && requestedOwner === OWNER_ID
            ? [{ owner_id: OWNER_ID }]
            : [],
        );
      }
      if (resource === "pns_workers" && req.method === "GET") {
        const expectedHash = await sha256Hex(WORKER_TOKEN);
        return jsonResponse(
          workerEnabled &&
            url.searchParams.get("token_hash") === `eq.${expectedHash}`
            ? [{ worker_id: WORKER_ID, owner_id: OWNER_ID }]
            : [],
        );
      }
      if (resource === "pns_workers" && req.method === "PATCH") {
        const patch = await req.json() as Record<string, unknown>;
        if (patch.enabled === false) workerEnabled = false;
        return jsonResponse([{ worker_id: WORKER_ID }]);
      }
      if (resource.startsWith("pns_tasks")) return jsonResponse([]);
      return jsonResponse({ message: "unhandled mock route" }, 404);
    },
  );

  const mockAddress = mockSupabase.addr as Deno.NetAddr;
  Deno.env.set("SUPABASE_URL", `http://127.0.0.1:${mockAddress.port}`);
  Deno.env.set("SUPABASE_ANON_KEY", "test-anon-key");
  Deno.env.set("SUPABASE_SERVICE_ROLE_KEY", "test-service-role-key");

  let operatorServer: Deno.HttpServer | undefined;
  let workerServer: Deno.HttpServer | undefined;
  try {
    const operatorModule = await import(
      "../../../pns-sentinel/index.ts"
    );
    const legacyOperatorModule = await import(
      "../../../pns-orchestrator/index.ts"
    );
    const workerModule = await import("../../../pns-worker/index.ts");
    operatorServer = Deno.serve(
      { hostname: "127.0.0.1", port: 0, onListen: () => {} },
      operatorModule.createPnsSentinelHandler,
    );
    workerServer = Deno.serve(
      { hostname: "127.0.0.1", port: 0, onListen: () => {} },
      workerModule.createPnsWorkerHandler,
    );
    const operatorUrl = `http://127.0.0.1:${
      (operatorServer.addr as Deno.NetAddr).port
    }`;
    const workerUrl = `http://127.0.0.1:${
      (workerServer.addr as Deno.NetAddr).port
    }`;

    const operatorHealth = await fetch(operatorUrl);
    assertEquals(operatorHealth.status, 200);
    assertEquals(await operatorHealth.json(), {
      ok: true,
      service: "pns-sentinel",
      configured: true,
    });

    const allowedOrigin = "https://drvladcepeche-maker.github.io";
    const allowedPreflight = await operatorModule.createPnsSentinelHandler(
      new Request("http://127.0.0.1/preflight", {
        method: "OPTIONS",
        headers: { origin: allowedOrigin },
      }),
    );
    assertEquals(allowedPreflight.status, 204);
    assertEquals(
      allowedPreflight.headers.get("access-control-allow-origin"),
      allowedOrigin,
    );
    const rejectedPreflight = await operatorModule.createPnsSentinelHandler(
      new Request("http://127.0.0.1/preflight", {
        method: "OPTIONS",
        headers: { origin: "https://untrusted.example" },
      }),
    );
    assertEquals(rejectedPreflight.status, 403);
    assertEquals(
      rejectedPreflight.headers.get("access-control-allow-origin"),
      null,
    );

    const legacyHealth = await legacyOperatorModule
      .createPnsOrchestratorHandler(
        new Request("http://127.0.0.1/legacy-health"),
      );
    assertEquals(legacyHealth.status, 200);
    assertEquals(await legacyHealth.json(), {
      ok: true,
      service: "pns-sentinel",
      configured: true,
    });

    const noOwnerToken = await fetch(operatorUrl, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ action: "list_tasks" }),
    });
    assertEquals(noOwnerToken.status, 401);

    const invalidOwnerToken = await fetch(operatorUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: "Bearer invalid-owner-token",
      },
      body: JSON.stringify({ action: "list_tasks" }),
    });
    assertEquals(invalidOwnerToken.status, 401);

    ownerActive = false;
    const inactiveOwner = await fetch(operatorUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: "Bearer valid-owner-token",
      },
      body: JSON.stringify({ action: "list_tasks" }),
    });
    assertEquals(inactiveOwner.status, 401);
    ownerActive = true;

    const steps = buildScenario("quests_overview", "com.global.ztmslg");
    assert(steps);
    const createTask = await fetch(operatorUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: "Bearer valid-owner-token",
      },
      body: JSON.stringify({
        action: "create_task",
        task: {
          schema_version: 1,
          task_type: "inspect_quests",
          idempotency_key: "http-contract-0001",
          payload: {
            schema_version: 1,
            game_package: "com.global.ztmslg",
            scenario_name: "quests_overview",
            safety_class: "read_only",
            steps,
          },
        },
      }),
    });
    assertEquals(createTask.status, 201);
    assertEquals((await createTask.json()).created, true);
    const createRpc = rpcCalls.find((call) => call.name === "pns_create_task");
    assert(createRpc);
    assertEquals(createRpc.body.p_owner_id, OWNER_ID);
    assertEquals(createRpc.body.p_idempotency_key, "http-contract-0001");

    const cancelTask = await fetch(operatorUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: "Bearer valid-owner-token",
      },
      body: JSON.stringify({ action: "cancel_task", task_id: TASK_ID }),
    });
    assertEquals(cancelTask.status, 200);
    assertEquals((await cancelTask.json()).status, "cancelled");
    const cancelRpc = rpcCalls.find((call) => call.name === "pns_cancel_task");
    assert(cancelRpc);
    assertEquals(cancelRpc.body.p_owner_id, OWNER_ID);

    const crossOwnerRead = await fetch(operatorUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: "Bearer valid-owner-token",
      },
      body: JSON.stringify({ action: "get_task", task_id: TASK_ID }),
    });
    assertEquals(crossOwnerRead.status, 404);
    assert(
      databaseQueries.some((query) =>
        query.includes("owner_id=eq." + OWNER_ID)
      ),
    );

    const workerHealth = await fetch(workerUrl);
    assertEquals(workerHealth.status, 200);
    assertEquals(await workerHealth.json(), {
      ok: true,
      service: "pns-worker",
      configured: true,
    });

    const invalidWorker = await fetch(workerUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer pnsw_${"b".repeat(64)}`,
      },
      body: JSON.stringify({ action: "heartbeat" }),
    });
    assertEquals(invalidWorker.status, 401);

    const heartbeat = await fetch(workerUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${WORKER_TOKEN}`,
      },
      body: JSON.stringify({ action: "heartbeat" }),
    });
    assertEquals(heartbeat.status, 200);
    assertEquals((await heartbeat.json()).worker_id, WORKER_ID);
    assert(databaseQueries.some((query) => query.includes("token_hash=eq.")));

    const reportedCapabilities = {
      protocol: "pns-worker/0.1",
      app_version: "1.0.14-pns-sentinel",
      game_package: "com.global.ztmslg",
      features: ["task_claim", "task_heartbeat", "task_report"],
    };
    const patchesBeforeHeartbeat = databaseQueries.filter((query) =>
      query.startsWith("PATCH /rest/v1/pns_workers")
    ).length;
    const workerHeartbeat = await fetch(workerUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${WORKER_TOKEN}`,
      },
      body: JSON.stringify({
        action: "heartbeat",
        capabilities: reportedCapabilities,
      }),
    });
    assertEquals(workerHeartbeat.status, 200);
    assertEquals((await workerHeartbeat.json()).ok, true);
    const heartbeatRpc = rpcCalls.filter((call) =>
      call.name === "pns_heartbeat_worker"
    ).at(-1);
    assert(heartbeatRpc);
    assertEquals(heartbeatRpc.body.p_worker_id, WORKER_ID);
    assertEquals(heartbeatRpc.body.p_capabilities, {
      protocol: "pns-worker/0.1",
      app_version: "1.0.14-pns-sentinel",
      game_package: "com.global.ztmslg",
    });
    assertEquals(
      databaseQueries.filter((query) =>
        query.startsWith("PATCH /rest/v1/pns_workers")
      ).length,
      patchesBeforeHeartbeat,
      "Heartbeat must not write capabilities through a second service-role PATCH.",
    );

    const legacyHeartbeat = await fetch(workerUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${WORKER_TOKEN}`,
      },
      body: JSON.stringify({
        action: "heartbeat",
        capabilities: {
          protocol: "pns-worker-v0.1",
          app_version: "1.0.10-pns-sentinel",
          game_package: "com.global.ztmslg",
        },
      }),
    });
    assertEquals(legacyHeartbeat.status, 200);
    const legacyHeartbeatRpc = rpcCalls.filter((call) =>
      call.name === "pns_heartbeat_worker"
    ).at(-1);
    assertEquals(legacyHeartbeatRpc?.body.p_capabilities, {
      protocol: "pns-worker/0.1",
      app_version: "1.0.10-pns-sentinel",
      game_package: "com.global.ztmslg",
    });

    const forgedCapabilities = await fetch(workerUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${WORKER_TOKEN}`,
      },
      body: JSON.stringify({
        action: "heartbeat",
        capabilities: {
          ...reportedCapabilities,
          can_execute_unreviewed_tasks: true,
        },
      }),
    });
    assertEquals(forgedCapabilities.status, 400);
    assertEquals((await forgedCapabilities.json()).error, "invalid_worker_metadata");

    const claim = await fetch(workerUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${WORKER_TOKEN}`,
      },
      body: JSON.stringify({ action: "claim" }),
    });
    assertEquals(claim.status, 200);
    const claimBody = await claim.json();
    assertEquals(claimBody.task.id, TASK_ID);
    assertEquals(claimBody.task.scenario_name, "quests_overview");

    const timelineReport = await fetch(workerUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${WORKER_TOKEN}`,
      },
      body: JSON.stringify({
        action: "complete",
        task_id: TASK_ID,
        result: { agent_event_timeline_included: true, agent_event_count: 3 },
        evidence: [{
          evidence_type: "agent_event_timeline",
          payload: {
            events: [
              { sequence: 1, channel: "apk", kind: "installed_apk_inventory" },
              { sequence: 2, channel: "visual", kind: "game_ui_observation" },
              { sequence: 3, channel: "network", kind: "per_uid_aggregate_counters" },
            ],
            temporal_candidates: [{
              event_sequence: 2,
              related_sequences: [1, 3],
              confidence: "temporal_candidate_only",
            }],
          },
        }],
      }),
    });
    assertEquals(timelineReport.status, 200);
    const timelineRpc = rpcCalls.filter((call) =>
      call.name === "pns_report_task"
    ).at(-1);
    assert(timelineRpc);
    assertEquals(
      (timelineRpc.body.p_evidence as Array<Record<string, unknown>>)[0].evidence_type,
      "agent_event_timeline",
    );

    const rejectedEvidence = await fetch(workerUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${WORKER_TOKEN}`,
      },
      body: JSON.stringify({
        action: "complete",
        task_id: TASK_ID,
        result: {},
        evidence: [{ evidence_type: "unknown_timeline", payload: {} }],
      }),
    });
    assertEquals(rejectedEvidence.status, 400);
    assertEquals((await rejectedEvidence.json()).error, "invalid_evidence");

    const revokeWorker = await fetch(operatorUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: "Bearer valid-owner-token",
      },
      body: JSON.stringify({ action: "revoke_worker", worker_id: WORKER_ID }),
    });
    assertEquals(revokeWorker.status, 200);
    const revokedHeartbeat = await fetch(workerUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: `Bearer ${WORKER_TOKEN}`,
      },
      body: JSON.stringify({ action: "heartbeat" }),
    });
    assertEquals(revokedHeartbeat.status, 401);

    const missingClientIdentity = await fetch(workerUrl, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({
        action: "enroll",
        pairing_code: "pnsp-test-code",
        worker_id: "new-worker",
      }),
    });
    assertEquals(missingClientIdentity.status, 503);
    assertEquals(
      (await missingClientIdentity.json()).error,
      "client_identity_unavailable",
    );

    rateLimited = true;
    const throttledEnroll = await fetch(workerUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "cf-connecting-ip": "192.0.2.10",
      },
      body: JSON.stringify({
        action: "enroll",
        pairing_code: "pnsp-test-code",
        worker_id: "new-worker",
      }),
    });
    assertEquals(throttledEnroll.status, 429);
    assertEquals(throttledEnroll.headers.get("retry-after"), "42");
    rateLimited = false;

    const forgedEnrollment = await fetch(workerUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "cf-connecting-ip": "192.0.2.11",
      },
      body: JSON.stringify({
        action: "enroll",
        pairing_code: "pnsp-test-code",
        worker_id: "forged-worker",
        capabilities: {
          protocol: "pns-worker/0.1",
          app_version: "1.0.14-pns-sentinel",
          game_package: "com.global.ztmslg",
          can_execute_unreviewed_tasks: true,
        },
      }),
    });
    assertEquals(forgedEnrollment.status, 400);
    assertEquals((await forgedEnrollment.json()).error, "invalid_enrollment_request");

    const enroll = await fetch(workerUrl, {
      method: "POST",
      headers: {
        "content-type": "application/json",
        "cf-connecting-ip": "192.0.2.11",
      },
      body: JSON.stringify({
        action: "enroll",
        pairing_code: "pnsp-test-code",
        worker_id: "new-worker",
      }),
    });
    assertEquals(enroll.status, 200);
    const enrollBody = await enroll.json();
    assertMatch(enrollBody.worker_token, /^pnsw_[0-9a-f]{64}$/);
    const enrollmentRpc = rpcCalls.find((call) =>
      call.name === "pns_enroll_worker"
    );
    assert(enrollmentRpc);
    assertEquals(
      enrollmentRpc.body.p_token_hash,
      await sha256Hex(enrollBody.worker_token),
    );
    assertEquals(
      JSON.stringify(rpcCalls).includes(enrollBody.worker_token),
      false,
      "The raw Worker token must not be sent to the database.",
    );
  } finally {
    await workerServer?.shutdown();
    await operatorServer?.shutdown();
    await mockSupabase.shutdown();
    if (oldUrl === undefined) Deno.env.delete("SUPABASE_URL");
    else Deno.env.set("SUPABASE_URL", oldUrl);
    if (oldAnon === undefined) Deno.env.delete("SUPABASE_ANON_KEY");
    else Deno.env.set("SUPABASE_ANON_KEY", oldAnon);
    if (oldService === undefined) Deno.env.delete("SUPABASE_SERVICE_ROLE_KEY");
    else Deno.env.set("SUPABASE_SERVICE_ROLE_KEY", oldService);
  }
});
