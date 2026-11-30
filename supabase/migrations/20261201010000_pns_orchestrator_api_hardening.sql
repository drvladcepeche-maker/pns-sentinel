-- PnS Orchestrator API hardening: atomic progress and owner-scoped revocation.
-- Additive only; legacy Telegram tables and schedules are not modified.

create or replace function psurvival.pns_append_task_progress(
  p_worker_id text,
  p_task_id uuid,
  p_details jsonb
)
returns boolean
language plpgsql
security definer
set search_path = pg_catalog
as $$
declare
  v_owner_id uuid;
begin
  if p_details is null or jsonb_typeof(p_details) <> 'object'
    or octet_length(p_details::text) > 8192 then
    raise exception 'progress must be an object no larger than 8 KiB'
      using errcode = '22023';
  end if;

  select w.owner_id into v_owner_id
  from psurvival.pns_workers w
  join psurvival.pns_owners o on o.owner_id = w.owner_id
  where w.worker_id = p_worker_id
    and w.enabled = true
    and w.revoked_at is null
    and o.status = 'active';

  if v_owner_id is null then
    raise exception 'Worker is not enabled or owner is inactive'
      using errcode = '42501';
  end if;

  perform 1
  from psurvival.pns_tasks t
  where t.id = p_task_id
    and t.owner_id = v_owner_id
    and t.assigned_worker_id = p_worker_id
    and t.status = 'running'
    and t.lease_expires_at > now()
  for update;

  if not found then
    raise exception 'task is not leased to this Worker or lease has expired'
      using errcode = '40001';
  end if;

  insert into psurvival.pns_task_events(task_id, owner_id, worker_id, event_type, details)
  values (p_task_id, v_owner_id, p_worker_id, 'progress', p_details);

  update psurvival.pns_workers
  set last_seen_at = now(), updated_at = now()
  where worker_id = p_worker_id;

  return true;
end;
$$;

create or replace function psurvival.pns_revoke_worker(
  p_owner_id uuid,
  p_worker_id text
)
returns boolean
language plpgsql
security definer
set search_path = pg_catalog
as $$
begin
  update psurvival.pns_workers
  set enabled = false,
      revoked_at = coalesce(revoked_at, now()),
      updated_at = now()
  where owner_id = p_owner_id
    and worker_id = p_worker_id;

  return found;
end;
$$;

revoke all on function psurvival.pns_append_task_progress(text, uuid, jsonb) from public, anon, authenticated;
revoke all on function psurvival.pns_revoke_worker(uuid, text) from public, anon, authenticated;
grant execute on function psurvival.pns_append_task_progress(text, uuid, jsonb) to service_role;
grant execute on function psurvival.pns_revoke_worker(uuid, text) to service_role;
