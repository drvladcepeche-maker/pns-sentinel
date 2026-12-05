import { assert, assertEquals, assertMatch } from "jsr:@std/assert";
import { buildScenario } from "../scenarios.ts";

const enabled = Deno.env.get("PNS_SUPABASE_INTEGRATION") === "1";
const baseUrl = Deno.env.get("SUPABASE_URL") ?? "";
const anonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";

Deno.test({
  name:
    "live Supabase: Auth, owner isolation, pairing, Worker queue and revocation",
  ignore: !enabled,
  fn: async () => {
    assert(
      baseUrl && anonKey && serviceKey,
      "local Supabase environment is required",
    );
    const createdUsers: string[] = [];

    async function request(
      path: string,
      options: {
        method?: string;
        body?: unknown;
        token?: string;
        apiKey?: string;
        clientIp?: string;
      } = {},
    ): Promise<{ response: Response; data: Record<string, unknown> }> {
      const headers = new Headers({
        apikey: options.apiKey ?? anonKey,
      });
      if (path.startsWith("/rest/v1/")) {
        headers.set(
          options.method === "GET" ? "accept-profile" : "content-profile",
          "psurvival",
        );
      }
      if (options.token) {
        headers.set("authorization", `Bearer ${options.token}`);
      }
      if (options.clientIp) headers.set("cf-connecting-ip", options.clientIp);
      if (options.body !== undefined) {
        headers.set("content-type", "application/json");
      }
      const response = await fetch(`${baseUrl}${path}`, {
        method: options.method ?? "GET",
        headers,
        body: options.body === undefined
          ? undefined
          : JSON.stringify(options.body),
      });
      const raw = await response.text();
      let data: Record<string, unknown> = {};
      if (raw) {
        try {
          data = JSON.parse(raw) as Record<string, unknown>;
        } catch {
          data = { raw };
        }
      }
      return { response, data };
    }

    async function createUser(
      label: string,
    ): Promise<{ id: string; email: string; password: string }> {
      const suffix = crypto.randomUUID();
      const email = `pns-${label}-${suffix}@example.test`;
      const password = `Pns!${suffix}aA9`;
      const created = await request("/auth/v1/admin/users", {
        method: "POST",
        apiKey: serviceKey,
        token: serviceKey,
        body: { email, password, email_confirm: true },
      });
      const id = String(created.data.id ?? "");
      if (id) createdUsers.push(id);
      assert(
        created.response.status === 200 || created.response.status === 201,
        `Auth admin user creation failed: HTTP ${created.response.status} ${
          JSON.stringify(created.data)
        }`,
      );
      assertMatch(id, /^[0-9a-f-]{36}$/i);
      return { id, email, password };
    }

    async function signIn(
      user: { email: string; password: string },
    ): Promise<string> {
      const signedIn = await request("/auth/v1/token?grant_type=password", {
        method: "POST",
        body: user,
      });
      assertEquals(
        signedIn.response.status,
        200,
        `Auth password sign-in failed: ${JSON.stringify(signedIn.data)}`,
      );
      const token = String(signedIn.data.access_token ?? "");
      assert(token.length > 20, "Auth must return an access token");
      return token;
    }

    async function enrollOwner(ownerId: string): Promise<void> {
      const inserted = await request("/rest/v1/pns_owners", {
        method: "POST",
        apiKey: serviceKey,
        token: serviceKey,
        body: { owner_id: ownerId },
      });
      assert(
        inserted.response.status === 201 || inserted.response.status === 204,
        `Owner enrollment failed: HTTP ${inserted.response.status} ${
          JSON.stringify(inserted.data)
        }`,
      );
    }

    try {
      const operatorHealth = await request("/functions/v1/pns-sentinel", {
        token: anonKey,
      });
      assertEquals(operatorHealth.response.status, 200);
      assertEquals(operatorHealth.data.service, "pns-sentinel");
      assertEquals(operatorHealth.data.configured, true);

      const workerHealth = await request("/functions/v1/pns-worker");
      assertEquals(workerHealth.response.status, 200);
      assertEquals(workerHealth.data.service, "pns-worker");
      assertEquals(workerHealth.data.configured, true);

      const missingOperatorAuth = await request(
        "/functions/v1/pns-sentinel",
        {
          method: "POST",
          body: { action: "list_tasks" },
        },
      );
      assertEquals(missingOperatorAuth.response.status, 401);

      const ownerA = await createUser("owner-a");
      const ownerB = await createUser("owner-b");
      const unregistered = await createUser("unregistered");
      await enrollOwner(ownerA.id);
      await enrollOwner(ownerB.id);
      const ownerAToken = await signIn(ownerA);
      const ownerBToken = await signIn(ownerB);
      const unregisteredToken = await signIn(unregistered);

      const pairing = await request("/functions/v1/pns-sentinel", {
        method: "POST",
        token: ownerAToken,
        body: { action: "create_pairing_code", label: "CI Integration Worker" },
      });
      assertEquals(pairing.response.status, 200, JSON.stringify(pairing.data));
      const pairingCode = String(pairing.data.pairing_code ?? "");
      assertMatch(pairingCode, /^pnsp_[0-9a-f]{24}$/);

      const missingClientIp = await request("/functions/v1/pns-worker", {
        method: "POST",
        body: {
          action: "enroll",
          pairing_code: pairingCode,
          worker_id: `pns-ci-${crypto.randomUUID()}`,
        },
      });
      assertEquals(missingClientIp.response.status, 503);
      assertEquals(missingClientIp.data.error, "client_identity_unavailable");

      const invalidPairingCode = `pnsp_${
        crypto.randomUUID().replaceAll("-", "")
      }`;
      const rateLimitIp = "192.0.2.90";
      for (let attempt = 1; attempt <= 8; attempt++) {
        const rejected = await request("/functions/v1/pns-worker", {
          method: "POST",
          clientIp: rateLimitIp,
          body: {
            action: "enroll",
            pairing_code: invalidPairingCode,
            worker_id: `pns-invalid-${attempt}`,
          },
        });
        assertEquals(
          rejected.response.status,
          401,
          `Invalid pairing attempt ${attempt} should be rejected after rate check`,
        );
      }
      const throttled = await request("/functions/v1/pns-worker", {
        method: "POST",
        clientIp: rateLimitIp,
        body: {
          action: "enroll",
          pairing_code: invalidPairingCode,
          worker_id: "pns-invalid-9",
        },
      });
      assertEquals(throttled.response.status, 429);
      assert(Number(throttled.response.headers.get("retry-after")) > 0);

      const workerId = `pns-ci-${crypto.randomUUID()}`;
      const enrolled = await request("/functions/v1/pns-worker", {
        method: "POST",
        clientIp: "192.0.2.91",
        body: {
          action: "enroll",
          pairing_code: pairingCode,
          worker_id: workerId,
        },
      });
      assertEquals(
        enrolled.response.status,
        200,
        JSON.stringify(enrolled.data),
      );
      assertEquals(enrolled.data.worker_id, workerId);
      const workerToken = String(enrolled.data.worker_token ?? "");
      assertMatch(workerToken, /^pnsw_[0-9a-f]{64}$/);

      const steps = buildScenario("quests_overview", "com.global.ztmslg");
      assert(steps);
      const idempotencyKey = `pns-ci-${crypto.randomUUID()}`;
      const taskRequest = {
        action: "create_task",
        task: {
          schema_version: 1,
          task_type: "inspect_quests",
          idempotency_key: idempotencyKey,
          payload: {
            schema_version: 1,
            game_package: "com.global.ztmslg",
            scenario_name: "quests_overview",
            safety_class: "read_only",
            steps,
          },
        },
      };
      const createdTask = await request("/functions/v1/pns-sentinel", {
        method: "POST",
        token: ownerAToken,
        body: taskRequest,
      });
      assertEquals(
        createdTask.response.status,
        201,
        JSON.stringify(createdTask.data),
      );
      const task = createdTask.data.task as Record<string, unknown>;
      const taskId = String(task?.id ?? "");
      assertMatch(taskId, /^[0-9a-f-]{36}$/i);

      const duplicateTask = await request("/functions/v1/pns-sentinel", {
        method: "POST",
        token: ownerAToken,
        body: taskRequest,
      });
      assertEquals(duplicateTask.response.status, 200);
      assertEquals(duplicateTask.data.created, false);
      assertEquals(
        (duplicateTask.data.task as Record<string, unknown>).id,
        taskId,
      );

      const workerAuth = { token: workerToken };
      // Seed an owner-managed grant; a Worker heartbeat must not be able to replace it.
      const seededCapabilities = await request(
        `/rest/v1/pns_workers?worker_id=eq.${encodeURIComponent(workerId)}`,
        {
          method: "PATCH",
          apiKey: serviceKey,
          token: serviceKey,
          body: {
            capabilities: {
              features: ["legacy_self_reported"],
              read_only: false,
              scenarios: ["unreviewed_scenario"],
            },
          },
        },
      );
      assert(
        seededCapabilities.response.status === 200 ||
          seededCapabilities.response.status === 204,
        `Worker fixture setup failed: HTTP ${seededCapabilities.response.status}`,
      );
      const refreshedCapabilities = {
        protocol: "pns-worker/0.1",
        app_version: "1.0.14-pns-sentinel",
        game_package: "com.global.ztmslg",
        // Legacy clients may still send this field; it is deliberately discarded.
        features: ["execute_purchases", "unreviewed_scenario"],
      };
      const heartbeat = await request("/functions/v1/pns-worker", {
        method: "POST",
        ...workerAuth,
        body: {
          action: "heartbeat",
          capabilities: refreshedCapabilities,
        },
      });
      assertEquals(
        heartbeat.response.status,
        200,
        JSON.stringify(heartbeat.data),
      );
      const storedCapabilities = await request(
        `/rest/v1/pns_workers?select=capabilities&worker_id=eq.${
          encodeURIComponent(workerId)
        }`,
        { method: "GET", apiKey: serviceKey, token: serviceKey },
      );
      assertEquals(storedCapabilities.response.status, 200);
      const storedWorkerRows = storedCapabilities.data as unknown as Array<
        Record<string, unknown>
      >;
      assertEquals(storedWorkerRows.length, 1);
      assertEquals(storedWorkerRows[0].capabilities, {
        protocol: "pns-worker/0.1",
        app_version: "1.0.14-pns-sentinel",
        game_package: "com.global.ztmslg",
      });

      const forgedCapabilities = await request("/functions/v1/pns-worker", {
        method: "POST",
        ...workerAuth,
        body: {
          action: "heartbeat",
          capabilities: {
            ...refreshedCapabilities,
            can_execute_unreviewed_tasks: true,
          },
        },
      });
      assertEquals(forgedCapabilities.response.status, 400);
      assertEquals(forgedCapabilities.data.error, "invalid_worker_metadata");

      const claim = await request("/functions/v1/pns-worker", {
        method: "POST",
        ...workerAuth,
        body: { action: "claim" },
      });
      assertEquals(claim.response.status, 200, JSON.stringify(claim.data));
      const claimedTask = claim.data.task as Record<string, unknown>;
      assertEquals(claimedTask.id, taskId);
      assertEquals(claimedTask.scenario_name, "quests_overview");

      const taskHeartbeat = await request("/functions/v1/pns-worker", {
        method: "POST",
        ...workerAuth,
        body: { action: "heartbeat_task", task_id: taskId },
      });
      assertEquals(taskHeartbeat.response.status, 200);

      const progress = await request("/functions/v1/pns-worker", {
        method: "POST",
        ...workerAuth,
        body: {
          action: "progress",
          task_id: taskId,
          details: { phase: "integration_test" },
        },
      });
      assertEquals(progress.response.status, 200);

      const completed = await request("/functions/v1/pns-worker", {
        method: "POST",
        ...workerAuth,
        body: {
          action: "complete",
          task_id: taskId,
          result: { integration_test: true },
        },
      });
      assertEquals(
        completed.response.status,
        200,
        JSON.stringify(completed.data),
      );
      assertEquals(
        (completed.data.report as Record<string, unknown>).status,
        "succeeded",
      );

      const taskForOwner = await request("/functions/v1/pns-sentinel", {
        method: "POST",
        token: ownerAToken,
        body: { action: "get_task", task_id: taskId },
      });
      assertEquals(taskForOwner.response.status, 200);
      assertEquals(
        (taskForOwner.data.task as Record<string, unknown>).status,
        "succeeded",
      );

      const crossOwnerRead = await request("/functions/v1/pns-sentinel", {
        method: "POST",
        token: ownerBToken,
        body: { action: "get_task", task_id: taskId },
      });
      assertEquals(crossOwnerRead.response.status, 404);

      const unregisteredOwnerRead = await request(
        "/functions/v1/pns-sentinel",
        {
          method: "POST",
          token: unregisteredToken,
          body: { action: "list_tasks" },
        },
      );
      assertEquals(unregisteredOwnerRead.response.status, 401);

      const revoke = await request("/functions/v1/pns-sentinel", {
        method: "POST",
        token: ownerAToken,
        body: { action: "revoke_worker", worker_id: workerId },
      });
      assertEquals(revoke.response.status, 200);
      const revokedHeartbeat = await request("/functions/v1/pns-worker", {
        method: "POST",
        ...workerAuth,
        body: { action: "heartbeat" },
      });
      assertEquals(revokedHeartbeat.response.status, 401);
    } finally {
      for (const userId of createdUsers.reverse()) {
        await request(`/auth/v1/admin/users/${userId}`, {
          method: "DELETE",
          apiKey: serviceKey,
          token: serviceKey,
        }).catch(() => undefined);
      }
    }
  },
});
