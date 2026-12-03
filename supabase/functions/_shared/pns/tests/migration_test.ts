import { assert, assertEquals } from "jsr:@std/assert";
import { PGlite } from "npm:@electric-sql/pglite@0.6.1";

const migrationUrl = new URL(
  "../../../../migrations/20261201000000_pns_survival_orchestrator.sql",
  import.meta.url,
);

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

Deno.test("PnS Orchestrator migration enforces owner-scoped queue and lease invariants", async () => {
  const db = new PGlite();
  try {
    await db.exec(`
      create role anon;
      create role authenticated;
      create role service_role bypassrls;
      create role authenticator;
      create schema auth;
      create table auth.users (id uuid primary key);
    `);

    await db.exec(await Deno.readTextFile(migrationUrl));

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

    const schemaAccess = await db.query<
      {
        anon_usage: boolean;
        authenticated_usage: boolean;
        service_usage: boolean;
        authenticator_config: string[];
      }
    >(
      "select has_schema_privilege('anon','psurvival','USAGE') as anon_usage, has_schema_privilege('authenticated','psurvival','USAGE') as authenticated_usage, has_schema_privilege('service_role','psurvival','USAGE') as service_usage, rolconfig as authenticator_config from pg_roles where rolname='authenticator'",
    );
    assertEquals(schemaAccess.rows[0].anon_usage, false);
    assertEquals(schemaAccess.rows[0].authenticated_usage, false);
    assertEquals(schemaAccess.rows[0].service_usage, true);
    assert(
      schemaAccess.rows[0].authenticator_config.some((v) =>
        v.includes("pgrst.db_schemas=public, psurvival")
      ),
    );

    const rls = await db.query<{ relname: string; relrowsecurity: boolean }>(
      "select relname, relrowsecurity from pg_class where relname in ('pns_owners','pns_workers','pns_tasks','pns_task_events','pns_task_evidence','pns_schedules') order by relname",
    );
    assertEquals(rls.rows.length, 6);
    assertEquals(rls.rows.every((row) => row.relrowsecurity === true), true);

    const grants = await db.query<
      { table_name: string; grantee: string; privilege_type: string }
    >(
      "select table_name, grantee, privilege_type from information_schema.role_table_grants where table_schema='psurvival' and table_name like 'pns_%' and grantee in ('anon','authenticated')",
    );
    assertEquals(grants.rows.length, 0);

    const routineGrants = await db.query<
      { grantee: string; routine_name: string }
    >(
      "select grantee, routine_name from information_schema.role_routine_grants where routine_schema='psurvival' and grantee in ('PUBLIC','anon','authenticated')",
    );
    assertEquals(routineGrants.rows.length, 0);
  } finally {
    await db.close();
  }
});
