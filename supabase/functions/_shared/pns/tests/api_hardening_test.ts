import { assert, assertEquals } from "jsr:@std/assert";
import { PGlite } from "npm:@electric-sql/pglite@0.6.1";

const first = new URL(
  "../../../../migrations/20261201000000_pns_survival_orchestrator.sql",
  import.meta.url,
);
const second = new URL(
  "../../../../migrations/20261201010000_pns_orchestrator_api_hardening.sql",
  import.meta.url,
);
const third = new URL(
  "../../../../migrations/20261201020000_pns_orchestrator_lease_audit.sql",
  import.meta.url,
);

Deno.test("PnS API hardening keeps progress atomic and revocation owner-scoped", async () => {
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
    await db.exec(await Deno.readTextFile(first));
    await db.exec(await Deno.readTextFile(second));
    await db.exec(await Deno.readTextFile(third));

    const owner = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    const other = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    await db.query("insert into auth.users(id) values ($1),($2)", [
      owner,
      other,
    ]);
    await db.query(
      "insert into psurvival.pns_owners(owner_id) values ($1),($2)",
      [owner, other],
    );
    await db.query(
      "insert into psurvival.pns_workers(worker_id,owner_id,token_hash) values ('worker-a',$1,$2),('worker-b',$3,$4)",
      [owner, "a".repeat(64), other, "b".repeat(64)],
    );
    const created = await db.query<{ id: string }>(
      "insert into psurvival.pns_tasks(owner_id,task_type,payload,idempotency_key) values ($1,'inspect_quests','{}'::jsonb,'pns-progress-01') returning id",
      [owner],
    );
    const taskId = created.rows[0].id;
    await db.query(
      "select * from psurvival.pns_claim_next_task('worker-a',90)",
    );
    const progress = await db.query<{ result: boolean }>(
      "select psurvival.pns_append_task_progress('worker-a',$1,'{\"step\":2}'::jsonb) as result",
      [taskId],
    );
    assertEquals(progress.rows[0].result, true);

    const event = await db.query<{ event_type: string; worker_id: string }>(
      "select event_type,worker_id from psurvival.pns_task_events where task_id=$1 and event_type='progress'",
      [taskId],
    );
    assertEquals(event.rows.length, 1);
    assertEquals(event.rows[0].worker_id, "worker-a");

    await db.query(
      "update psurvival.pns_tasks set lease_expires_at=now()-interval '1 second' where id=$1",
      [taskId],
    );
    let expiredRejected = false;
    try {
      await db.query(
        "select psurvival.pns_append_task_progress('worker-a',$1,'{}'::jsonb)",
        [taskId],
      );
    } catch {
      expiredRejected = true;
    }
    assert(expiredRejected, "expired lease must reject progress");
    const reclaimed = await db.query<{ id: string; attempts: number }>(
      "select * from psurvival.pns_claim_next_task('worker-a',90)",
    );
    assertEquals(reclaimed.rows.length, 1);
    assertEquals(reclaimed.rows[0].id, taskId);
    const leaseEvent = await db.query<{ worker_id: string | null }>(
      "select worker_id from psurvival.pns_task_events where task_id=$1 and event_type='lease_expired'",
      [taskId],
    );
    assertEquals(leaseEvent.rows[0].worker_id, "worker-a");

    const crossOwner = await db.query<{ result: boolean }>(
      "select psurvival.pns_revoke_worker($1,'worker-a') as result",
      [other],
    );
    assertEquals(crossOwner.rows[0].result, false);
    const own = await db.query<{ result: boolean }>(
      "select psurvival.pns_revoke_worker($1,'worker-a') as result",
      [owner],
    );
    assertEquals(own.rows[0].result, true);
    const revoked = await db.query<
      { enabled: boolean; revoked_at: string | null }
    >(
      "select enabled,revoked_at from psurvival.pns_workers where worker_id='worker-a'",
    );
    assertEquals(revoked.rows[0].enabled, false);
    assert(revoked.rows[0].revoked_at !== null);

    let claimRejected = false;
    try {
      await db.query(
        "select * from psurvival.pns_claim_next_task('worker-a',90)",
      );
    } catch {
      claimRejected = true;
    }
    assert(claimRejected, "revoked Worker must not claim tasks");

    const schemaAccess = await db.query<
      {
        anon_usage: boolean;
        authenticated_usage: boolean;
        service_usage: boolean;
      }
    >(
      "select has_schema_privilege('anon','psurvival','USAGE') as anon_usage, has_schema_privilege('authenticated','psurvival','USAGE') as authenticated_usage, has_schema_privilege('service_role','psurvival','USAGE') as service_usage",
    );
    assertEquals(schemaAccess.rows[0].anon_usage, false);
    assertEquals(schemaAccess.rows[0].authenticated_usage, false);
    assertEquals(schemaAccess.rows[0].service_usage, true);

    const grants = await db.query<{ grantee: string }>(
      "select grantee from information_schema.role_routine_grants where routine_schema='psurvival' and routine_name in ('pns_append_task_progress','pns_revoke_worker') and grantee in ('anon','authenticated')",
    );
    assertEquals(grants.rows.length, 0);
  } finally {
    await db.close();
  }
});
