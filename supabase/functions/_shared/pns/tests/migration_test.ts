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
    await db.query("insert into public.pns_owners(owner_id) values ($1),($2)", [
      ownerA,
      ownerB,
    ]);
    await db.query(
      "insert into public.pns_workers(worker_id,owner_id,token_hash) values ($1,$2,$3),($4,$5,$6)",
      ["worker-a", ownerA, "a".repeat(64), "worker-b", ownerB, "b".repeat(64)],
    );

    const payload = {
      schema_version: 1,
      scenario_name: "quests_overview",
      safety_class: "read_only",
    };
    const created = await db.query<{ id: string }>(
      "insert into public.pns_tasks(owner_id,task_type,payload,idempotency_key,max_attempts) values ($1,'inspect_quests',$2::jsonb,'pns-test-0001',2) returning id",
      [ownerA, JSON.stringify(payload)],
    );
    const taskId = created.rows[0].id;

    const claimed = await db.query<
      { id: string; status: string; attempts: number }
    >("select * from public.pns_claim_next_task($1,$2)", ["worker-a", 90]);
    assertEquals(claimed.rows.length, 1);
    assertEquals(claimed.rows[0].id, taskId);
    assertEquals(claimed.rows[0].status, "running");
    assertEquals(claimed.rows[0].attempts, 1);

    await expectRejected(
      db.query(
        "insert into public.pns_tasks(owner_id,assigned_worker_id,task_type,payload,idempotency_key) values ($1,'worker-b','inspect_quests',$2::jsonb,'pns-cross-0001')",
        [ownerA, JSON.stringify(payload)],
      ),
      "A task owned by A must not be assignable to B's Worker.",
    );

    await expectRejected(
      db.query(
        "insert into public.pns_tasks(owner_id,task_type,payload,idempotency_key) values ($1,'inspect_quests',$2::jsonb,'pns-test-0001')",
        [ownerA, JSON.stringify(payload)],
      ),
      "Duplicate owner-scoped idempotency keys must be rejected.",
    );

    await db.query(
      "update public.pns_tasks set lease_expires_at=now()-interval '1 second' where id=$1",
      [taskId],
    );
    const reclaimed = await db.query<{ id: string; attempts: number }>(
      "select * from public.pns_claim_next_task($1,$2)",
      ["worker-a", 90],
    );
    assertEquals(reclaimed.rows.length, 1);
    assertEquals(reclaimed.rows[0].id, taskId);
    assertEquals(reclaimed.rows[0].attempts, 2);

    const events = await db.query<{ event_type: string }>(
      "select event_type from public.pns_task_events where task_id=$1 order by created_at",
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

    const rls = await db.query<{ relname: string; relrowsecurity: boolean }>(
      "select relname, relrowsecurity from pg_class where relname in ('pns_owners','pns_workers','pns_tasks','pns_task_events','pns_task_evidence','pns_schedules') order by relname",
    );
    assertEquals(rls.rows.length, 6);
    assertEquals(rls.rows.every((row) => row.relrowsecurity === true), true);

    const grants = await db.query<
      { table_name: string; grantee: string; privilege_type: string }
    >(
      "select table_name, grantee, privilege_type from information_schema.role_table_grants where table_schema='public' and table_name like 'pns_%' and grantee in ('anon','authenticated')",
    );
    assertEquals(grants.rows.length, 0);
  } finally {
    await db.close();
  }
});
