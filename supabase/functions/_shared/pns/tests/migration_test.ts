import { assert, assertEquals } from "jsr:@std/assert";
import { PGlite } from "npm:@electric-sql/pglite@0.6.1";

const migrationUrls = [
  new URL(
    "../../../../migrations/20261201000000_pns_survival_orchestrator.sql",
    import.meta.url,
  ),
  new URL(
    "../../../../migrations/20261203184030_pns_pairing_rate_limits.sql",
    import.meta.url,
  ),
  new URL(
    "../../../../migrations/20261203184100_pns_orchestrator_cancel_task.sql",
    import.meta.url,
  ),
  new URL(
    "../../../../migrations/20261205130000_pns_worker_heartbeat_metadata_allowlist.sql",
    import.meta.url,
  ),
  new URL(
    "../../../../migrations/20261205130200_pns_worker_clear_self_reported_capabilities.sql",
    import.meta.url,
  ),
];

async function expectRejected(
  operation: Promise<unknown>,
  label: string,
): Promise<void> {
  let rejected = false;
  try {
    await operation;
  } catch {
    rejected = true;
  }
  assert(rejected, label);
}

Deno.test("PNS Sentinel migration enforces owner-scoped queue and lease invariants", async () => {
  const db = new PGlite();
  try {
    await db.exec(`
      create role anon;
      create role authenticated;
      create role service_role bypassrls;
      create schema auth;
      create table auth.users (id uuid primary key);
    `);

    for (const migrationUrl of migrationUrls) {
      await db.exec(await Deno.readTextFile(migrationUrl));
    }

    const ownerA = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    const ownerB = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    await db.query("insert into auth.users(id) values ($1),($2)", [
      ownerA,
      ownerB,
    ]);
    await db.query(
      "insert into psurvival.pns_owners(owner_id) values ($1),($2)",
      [
        ownerA,
        ownerB,
      ],
    );
    await db.query(
      "insert into psurvival.pns_workers(worker_id,owner_id,token_hash) values ($1,$2,$3),($4,$5,$6)",
      ["worker-a", ownerA, "a".repeat(64), "worker-b", ownerB, "b".repeat(64)],
    );

    await db.query(
      "update psurvival.pns_workers set capabilities=$1::jsonb where worker_id=$2",
      [JSON.stringify({
        features: ["self_reported_feature"],
        read_only: false,
        scenarios: ["unreviewed_scenario"],
      }), "worker-a"],
    );
    const heartbeatMetadata = {
      protocol: "pns-worker/0.1",
      app_version: "1.0.14-pns-sentinel",
      game_package: "com.global.ztmslg",
    };
    const heartbeatAccepted = await db.query<{ accepted: boolean }>(
      "select psurvival.pns_heartbeat_worker($1,$2::jsonb) as accepted",
      ["worker-a", JSON.stringify(heartbeatMetadata)],
    );
    assertEquals(heartbeatAccepted.rows[0].accepted, true);
    const storedWorkerMetadata = await db.query<{ capabilities: Record<string, unknown> }>(
      "select capabilities from psurvival.pns_workers where worker_id=$1",
      ["worker-a"],
    );
    assertEquals(storedWorkerMetadata.rows[0].capabilities, heartbeatMetadata);
    await expectRejected(
      db.query(
        "select psurvival.pns_heartbeat_worker($1,$2::jsonb)",
        ["worker-a", JSON.stringify({
          ...heartbeatMetadata,
          features: ["owner_approved_read_only", "execute_purchases"],
        })],
      ),
      "Worker heartbeat must reject self-reported feature grants.",
    );
    await expectRejected(
      db.query(
        "select psurvival.pns_heartbeat_worker($1,$2::jsonb)",
        ["worker-a", JSON.stringify({
          ...heartbeatMetadata,
          privilege_override: true,
        })],
      ),
      "Worker heartbeat must reject unknown capability fields.",
    );

    const payload = {
      schema_version: 1,
      scenario_name: "quests_overview",
      safety_class: "read_only",
    };
    const created = await db.query<{ id: string }>(
      "insert into psurvival.pns_tasks(owner_id,task_type,payload,idempotency_key,max_attempts) values ($1,'inspect_quests',$2::jsonb,'pns-test-0001',2) returning id",
      [ownerA, JSON.stringify(payload)],
    );
    const taskId = created.rows[0].id;

    const claimed = await db.query<
      { id: string; status: string; attempts: number }
    >("select * from psurvival.pns_claim_next_task($1,$2)", ["worker-a", 90]);
    assertEquals(claimed.rows.length, 1);
    assertEquals(claimed.rows[0].id, taskId);
    assertEquals(claimed.rows[0].status, "running");
    assertEquals(claimed.rows[0].attempts, 1);

    await expectRejected(
      db.query(
        "insert into psurvival.pns_tasks(owner_id,assigned_worker_id,task_type,payload,idempotency_key) values ($1,'worker-b','inspect_quests',$2::jsonb,'pns-cross-0001')",
        [ownerA, JSON.stringify(payload)],
      ),
      "A task owned by A must not be assignable to B's Worker.",
    );

    await expectRejected(
      db.query(
        "insert into psurvival.pns_tasks(owner_id,task_type,payload,idempotency_key) values ($1,'inspect_quests',$2::jsonb,'pns-test-0001')",
        [ownerA, JSON.stringify(payload)],
      ),
      "Duplicate owner-scoped idempotency keys must be rejected.",
    );

    await db.query(
      "update psurvival.pns_tasks set lease_expires_at=now()-interval '1 second' where id=$1",
      [taskId],
    );
    const reclaimed = await db.query<{ id: string; attempts: number }>(
      "select * from psurvival.pns_claim_next_task($1,$2)",
      ["worker-a", 90],
    );
    assertEquals(reclaimed.rows.length, 1);
    assertEquals(reclaimed.rows[0].id, taskId);
    assertEquals(reclaimed.rows[0].attempts, 2);

    const events = await db.query<{ event_type: string }>(
      "select event_type from psurvival.pns_task_events where task_id=$1 order by created_at",
      [taskId],
    );
    assertEquals(
      events.rows.filter((row) => row.event_type === "claimed").length,
      2,
    );
    assertEquals(
      events.rows.some((row) => row.event_type === "lease_expired"),
      true,
    );

    const createdResult = await db.query<{
      result: { created: boolean; task: { id: string } };
    }>(
      "select psurvival.pns_create_task($1,'inspect_quests',$2::jsonb,'pns-create-0001',0,now(),2) as result",
      [ownerA, JSON.stringify(payload)],
    );
    assertEquals(createdResult.rows[0].result.created, true);
    const createdTaskId = createdResult.rows[0].result.task.id;

    const duplicateResult = await db.query<{
      result: { created: boolean; task: { id: string } };
    }>(
      "select psurvival.pns_create_task($1,'inspect_quests',$2::jsonb,'pns-create-0001',0,now(),2) as result",
      [ownerA, JSON.stringify(payload)],
    );
    assertEquals(duplicateResult.rows[0].result.created, false);
    assertEquals(duplicateResult.rows[0].result.task.id, createdTaskId);

    await expectRejected(
      db.query(
        "select psurvival.pns_create_task($1,'inspect_quests',$2::jsonb,'pns-create-0001',0,now(),2)",
        [
          ownerA,
          JSON.stringify({ ...payload, scenario_name: "events_overview" }),
        ],
      ),
      "An idempotency key cannot be reused with a different payload.",
    );

    const cancellable = await db.query<{ id: string }>(
      "insert into psurvival.pns_tasks(owner_id,task_type,payload,idempotency_key) values ($1,'inspect_quests',$2::jsonb,'pns-cancel-0001') returning id",
      [ownerA, JSON.stringify(payload)],
    );
    const cancelled = await db.query<
      { result: { cancelled: boolean; status: string } }
    >(
      "select psurvival.pns_cancel_task($1,$2) as result",
      [ownerA, cancellable.rows[0].id],
    );
    assertEquals(cancelled.rows[0].result.cancelled, true);
    assertEquals(cancelled.rows[0].result.status, "cancelled");
    const cannotCancelRunning = await db.query<
      { result: { cancelled: boolean; status: string } }
    >(
      "select psurvival.pns_cancel_task($1,$2) as result",
      [ownerA, taskId],
    );
    assertEquals(cannotCancelRunning.rows[0].result.cancelled, false);
    assertEquals(cannotCancelRunning.rows[0].result.status, "running");
    const cannotCancelOtherOwner = await db.query<
      { result: { cancelled: boolean; status: string | null } }
    >(
      "select psurvival.pns_cancel_task($1,$2) as result",
      [ownerB, cancellable.rows[0].id],
    );
    assertEquals(cannotCancelOtherOwner.rows[0].result.cancelled, false);
    assertEquals(cannotCancelOtherOwner.rows[0].result.status, null);

    const pairingHash = "c".repeat(64);
    const workerTokenHash = "d".repeat(64);
    await db.query(
      "select psurvival.pns_create_pairing_code($1,$2,$3,$4)",
      [ownerA, pairingHash, "Test Worker", 300],
    );
    const enrollment = await db.query<{
      result: { owner_id: string; worker_id: string };
    }>(
      "select psurvival.pns_enroll_worker($1,$2,$3,$4::jsonb) as result",
      [
        pairingHash,
        "worker-c",
        workerTokenHash,
        JSON.stringify({ api_version: 1 }),
      ],
    );
    assertEquals(enrollment.rows[0].result.owner_id, ownerA);
    assertEquals(enrollment.rows[0].result.worker_id, "worker-c");

    await expectRejected(
      db.query(
        "select psurvival.pns_enroll_worker($1,$2,$3,$4::jsonb)",
        [pairingHash, "worker-c-replay", "e".repeat(64), "{}"],
      ),
      "A pairing code must be single-use.",
    );

    const clientHash = "1".repeat(64);
    const rateCodeHash = "2".repeat(64);
    await db.query(
      "select psurvival.pns_create_pairing_code($1,$2,$3,$4)",
      [ownerA, rateCodeHash, "Rate Test Worker", 300],
    );
    for (let attempt = 1; attempt <= 8; attempt++) {
      const result = await db.query<{
        result: { allowed: boolean; retry_after_seconds: number };
      }>(
        "select psurvival.pns_check_pairing_rate_limit($1,$2) as result",
        [clientHash, rateCodeHash],
      );
      assertEquals(result.rows[0].result.allowed, true);
    }
    const blocked = await db.query<{
      result: { allowed: boolean; retry_after_seconds: number };
    }>(
      "select psurvival.pns_check_pairing_rate_limit($1,$2) as result",
      [clientHash, rateCodeHash],
    );
    assertEquals(blocked.rows[0].result.allowed, false);
    assert(blocked.rows[0].result.retry_after_seconds > 0);

    const otherClient = await db.query<{
      result: { allowed: boolean };
    }>(
      "select psurvival.pns_check_pairing_rate_limit($1,$2) as result",
      ["3".repeat(64), rateCodeHash],
    );
    assertEquals(otherClient.rows[0].result.allowed, false);

    const otherCode = await db.query<{
      result: { allowed: boolean };
    }>(
      "select psurvival.pns_check_pairing_rate_limit($1,$2) as result",
      [clientHash, "4".repeat(64)],
    );
    assertEquals(otherCode.rows[0].result.allowed, false);

    const telemetry = await db.query<{
      total_attempts: number;
      blocked_attempts: number;
      last_outcome: string;
    }>(
      "select total_attempts, blocked_attempts, last_outcome from psurvival.pns_pairing_rate_limits where bucket_type='client' and bucket_hash=$1",
      [clientHash],
    );
    assertEquals(telemetry.rows[0].total_attempts, 10);
    assertEquals(telemetry.rows[0].blocked_attempts, 2);
    assertEquals(telemetry.rows[0].last_outcome, "rate_limited");

    await db.query(
      "update psurvival.pns_pairing_rate_limits set window_started_at=now()-interval '6 minutes', blocked_until=null where bucket_type='client' and bucket_hash=$1",
      [clientHash],
    );
    const afterWindow = await db.query<{ result: { allowed: boolean } }>(
      "select psurvival.pns_check_pairing_rate_limit($1,$2) as result",
      [clientHash, "4".repeat(64)],
    );
    assertEquals(afterWindow.rows[0].result.allowed, true);

    const taskForReport = await db.query<{ id: string }>(
      "insert into psurvival.pns_tasks(owner_id,task_type,payload,idempotency_key) values ($1,'inspect_quests',$2::jsonb,'pns-report-0001') returning id",
      [ownerB, JSON.stringify(payload)],
    );
    const reportTaskId = taskForReport.rows[0].id;
    const reportClaim = await db.query<{ id: string }>(
      "select * from psurvival.pns_claim_next_task($1,$2)",
      ["worker-b", 90],
    );
    assertEquals(reportClaim.rows.length, 1);
    assertEquals(reportClaim.rows[0].id, reportTaskId);

    const heartbeat = await db.query<{ renewed: boolean }>(
      "select psurvival.pns_heartbeat_task($1,$2,$3) is not null as renewed",
      ["worker-b", reportTaskId, 120],
    );
    assertEquals(heartbeat.rows[0].renewed, true);
    const progress = await db.query<{ recorded: boolean }>(
      "select psurvival.pns_append_task_progress($1,$2,$3::jsonb) as recorded",
      [
        "worker-b",
        reportTaskId,
        JSON.stringify({ step: 2, state: "captured" }),
      ],
    );
    assertEquals(progress.rows[0].recorded, true);
    await expectRejected(
      db.query(
        "select psurvival.pns_append_task_progress($1,$2,$3::jsonb)",
        ["worker-a", reportTaskId, JSON.stringify({ step: 3 })],
      ),
      "Progress must be rejected when the task is leased to another Worker.",
    );

    const evidence = [{
      evidence_type: "ui_snapshot",
      payload: { package_name: "com.global.ztmslg", captured_at_ms: 1 },
      sha256: "f".repeat(64),
    }];
    const successReport = await db.query<{
      result: { status: string; objective_verification: string };
    }>(
      "select psurvival.pns_report_task($1,$2,'succeeded',$3::jsonb,null,null,false,$4::jsonb) as result",
      [
        "worker-b",
        reportTaskId,
        JSON.stringify({ executed_steps: 4 }),
        JSON.stringify(evidence),
      ],
    );
    assertEquals(successReport.rows[0].result.status, "succeeded");
    assertEquals(
      successReport.rows[0].result.objective_verification,
      "pending",
    );

    const evidenceCount = await db.query<{ count: number }>(
      "select count(*)::int as count from psurvival.pns_task_evidence where task_id=$1",
      [reportTaskId],
    );
    assertEquals(evidenceCount.rows[0].count, 1);

    const taskForRetry = await db.query<{ id: string }>(
      "insert into psurvival.pns_tasks(owner_id,task_type,payload,idempotency_key,max_attempts) values ($1,'inspect_quests',$2::jsonb,'pns-retry-0001',2) returning id",
      [ownerB, JSON.stringify(payload)],
    );
    const retryTaskId = taskForRetry.rows[0].id;
    const retryClaim1 = await db.query<{ id: string }>(
      "select * from psurvival.pns_claim_next_task($1,$2)",
      ["worker-b", 90],
    );
    assertEquals(retryClaim1.rows[0].id, retryTaskId);

    const retryReport1 = await db.query<{ result: { status: string } }>(
      "select psurvival.pns_report_task($1,$2,'failed',null,'screen_guard_failed','Expected quests screen, actual city',true,'[]'::jsonb) as result",
      ["worker-b", retryTaskId],
    );
    assertEquals(retryReport1.rows[0].result.status, "queued");

    const retryClaim2 = await db.query<{ id: string }>(
      "select * from psurvival.pns_claim_next_task($1,$2)",
      ["worker-b", 90],
    );
    assertEquals(retryClaim2.rows[0].id, retryTaskId);

    const retryReport2 = await db.query<{ result: { status: string } }>(
      "select psurvival.pns_report_task($1,$2,'failed',null,'screen_guard_failed','Second guarded attempt failed',true,'[]'::jsonb) as result",
      ["worker-b", retryTaskId],
    );
    assertEquals(retryReport2.rows[0].result.status, "failed");

    const retryEvents = await db.query<{ event_type: string }>(
      "select event_type from psurvival.pns_task_events where task_id=$1 order by created_at",
      [retryTaskId],
    );
    assertEquals(
      retryEvents.rows.some((row) => row.event_type === "retry_scheduled"),
      true,
    );
    assertEquals(
      retryEvents.rows.filter((row) => row.event_type === "failed").length,
      1,
    );

    const rls = await db.query<{ relname: string; relrowsecurity: boolean }>(
      "select c.relname, c.relrowsecurity from pg_class c join pg_namespace n on n.oid=c.relnamespace where n.nspname='psurvival' and c.relname in ('pns_owners','pns_workers','pns_pairing_codes','pns_pairing_rate_limits','pns_tasks','pns_task_events','pns_task_evidence','pns_schedules') order by c.relname",
    );
    assertEquals(rls.rows.length, 8);
    assertEquals(rls.rows.every((row) => row.relrowsecurity === true), true);

    const grants = await db.query<
      { table_name: string; grantee: string; privilege_type: string }
    >(
      "select table_name, grantee, privilege_type from information_schema.role_table_grants where table_schema='psurvival' and table_name like 'pns_%' and grantee in ('anon','authenticated')",
    );
    assertEquals(grants.rows.length, 0);

    const rateLimitFunction = await db.query<{
      prosecdef: boolean;
      anon_can_execute: boolean;
      authenticated_can_execute: boolean;
      service_role_can_execute: boolean;
    }>(`
      select p.prosecdef,
        has_function_privilege('anon', p.oid, 'execute') as anon_can_execute,
        has_function_privilege('authenticated', p.oid, 'execute') as authenticated_can_execute,
        has_function_privilege('service_role', p.oid, 'execute') as service_role_can_execute
      from pg_proc p
      join pg_namespace n on n.oid = p.pronamespace
      where n.nspname='psurvival' and p.proname='pns_check_pairing_rate_limit'
    `);
    assertEquals(rateLimitFunction.rows.length, 1);
    assertEquals(rateLimitFunction.rows[0].prosecdef, false);
    assertEquals(rateLimitFunction.rows[0].anon_can_execute, false);
    assertEquals(rateLimitFunction.rows[0].authenticated_can_execute, false);
    assertEquals(rateLimitFunction.rows[0].service_role_can_execute, true);

    const workerHeartbeatFunction = await db.query<{
      prosecdef: boolean;
      anon_can_execute: boolean;
      authenticated_can_execute: boolean;
      service_role_can_execute: boolean;
    }>(`
      select p.prosecdef,
        has_function_privilege('anon', p.oid, 'execute') as anon_can_execute,
        has_function_privilege('authenticated', p.oid, 'execute') as authenticated_can_execute,
        has_function_privilege('service_role', p.oid, 'execute') as service_role_can_execute
      from pg_proc p
      join pg_namespace n on n.oid = p.pronamespace
      where n.nspname='psurvival' and p.proname='pns_heartbeat_worker' and p.pronargs=2
    `);
    assertEquals(workerHeartbeatFunction.rows.length, 1);
    assertEquals(workerHeartbeatFunction.rows[0].prosecdef, true);
    assertEquals(workerHeartbeatFunction.rows[0].anon_can_execute, false);
    assertEquals(workerHeartbeatFunction.rows[0].authenticated_can_execute, false);
    assertEquals(workerHeartbeatFunction.rows[0].service_role_can_execute, true);
  } finally {
    await db.close();
  }
});
