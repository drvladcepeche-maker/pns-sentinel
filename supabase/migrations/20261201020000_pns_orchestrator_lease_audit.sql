-- Preserve the identity of the Worker whose lease expired.
-- The previous implementation cleared assigned_worker_id before writing the
-- lease_expired event, which lost this audit field.

create or replace function psurvival.pns_claim_next_task(
  p_worker_id text,
  p_lease_seconds integer default 90
)
returns setof psurvival.pns_tasks
language plpgsql
security definer
set search_path = pg_catalog
as $$
declare
  v_owner_id uuid;
  v_task psurvival.pns_tasks%rowtype;
begin
  if p_worker_id is null or length(p_worker_id) < 1 or length(p_worker_id) > 128 then
    raise exception 'invalid worker id' using errcode = '22023';
  end if;
  if p_lease_seconds is null or p_lease_seconds < 15 or p_lease_seconds > 600 then
    raise exception 'lease must be between 15 and 600 seconds' using errcode = '22023';
  end if;

  select w.owner_id into v_owner_id
  from psurvival.pns_workers w
  join psurvival.pns_owners o on o.owner_id = w.owner_id
  where w.worker_id = p_worker_id
    and w.enabled = true
    and w.revoked_at is null
    and o.status = 'active';

  if v_owner_id is null then
    raise exception 'worker is not enabled or owner is inactive' using errcode = '42501';
  end if;

  with expired as materialized (
    select t.id, t.owner_id, t.assigned_worker_id as previous_worker_id,
           t.attempts, t.max_attempts
    from psurvival.pns_tasks t
    where t.owner_id = v_owner_id
      and t.status = 'running'
      and t.lease_expires_at is not null
      and t.lease_expires_at <= now()
    for update skip locked
  ),
  recovered as (
    update psurvival.pns_tasks t
    set status = case when e.attempts >= e.max_attempts then 'failed' else 'queued' end,
        assigned_worker_id = null,
        lease_expires_at = null,
        finished_at = case when e.attempts >= e.max_attempts then now() else null end,
        last_error = 'Worker lease expired before completion',
        updated_at = now()
    from expired e
    where t.id = e.id
    returning t.id, t.owner_id, e.previous_worker_id, t.status, t.attempts
  )
  insert into psurvival.pns_task_events(task_id, owner_id, worker_id, event_type, details)
  select r.id, r.owner_id, r.previous_worker_id,
         case when r.status = 'failed' then 'failed' else 'lease_expired' end,
         jsonb_build_object('attempts', r.attempts, 'reason', 'lease_expired')
  from recovered r;

  select t.* into v_task
  from psurvival.pns_tasks t
  where t.owner_id = v_owner_id
    and t.status = 'queued'
    and t.scheduled_at <= now()
    and t.attempts < t.max_attempts
    and (t.assigned_worker_id is null or t.assigned_worker_id = p_worker_id)
  order by t.priority desc, t.scheduled_at asc, t.created_at asc
  for update skip locked
  limit 1;

  if not found then
    update psurvival.pns_workers
    set last_seen_at = now(), updated_at = now()
    where worker_id = p_worker_id;
    return;
  end if;

  update psurvival.pns_tasks
  set status = 'running',
      assigned_worker_id = p_worker_id,
      started_at = coalesce(started_at, now()),
      lease_expires_at = now() + make_interval(secs => p_lease_seconds),
      attempts = attempts + 1,
      updated_at = now()
  where id = v_task.id
  returning * into v_task;

  insert into psurvival.pns_task_events(task_id, owner_id, worker_id, event_type, details)
  values (
    v_task.id, v_owner_id, p_worker_id, 'claimed',
    jsonb_build_object('attempt', v_task.attempts, 'lease_expires_at', v_task.lease_expires_at)
  );

  update psurvival.pns_workers
  set last_seen_at = now(), updated_at = now()
  where worker_id = p_worker_id;

  return next v_task;
end;
$$;

revoke all on function psurvival.pns_claim_next_task(text, integer) from public, anon, authenticated;
grant execute on function psurvival.pns_claim_next_task(text, integer) to service_role;
