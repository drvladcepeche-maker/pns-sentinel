-- Atomic owner-scoped cancellation for tasks that have not been leased.
-- Running tasks are deliberately not force-stopped by the operator API.
create or replace function psurvival.pns_cancel_task(
  p_owner_id uuid,
  p_task_id uuid
)
returns jsonb
language plpgsql
security definer
set search_path = pg_catalog
as $$
declare
  v_task psurvival.pns_tasks%rowtype;
begin
  update psurvival.pns_tasks t
  set status = 'cancelled',
      finished_at = now(),
      updated_at = now()
  where t.id = p_task_id
    and t.owner_id = p_owner_id
    and t.status = 'queued'
    and t.assigned_worker_id is null
  returning t.* into v_task;

  if found then
    insert into psurvival.pns_task_events(task_id, owner_id, event_type, details)
    values (v_task.id, p_owner_id, 'cancelled', jsonb_build_object('reason', 'operator_request'));
    return jsonb_build_object('cancelled', true, 'status', 'cancelled');
  end if;

  select t.* into v_task
  from psurvival.pns_tasks t
  where t.id = p_task_id and t.owner_id = p_owner_id;

  if not found then
    return jsonb_build_object('cancelled', false, 'status', null);
  end if;

  return jsonb_build_object('cancelled', false, 'status', v_task.status);
end;
$$;

revoke all on function psurvival.pns_cancel_task(uuid, uuid) from public, anon, authenticated;
grant execute on function psurvival.pns_cancel_task(uuid, uuid) to service_role;


-- Append progress only while the reporting Worker still owns a live lease.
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
  v_task psurvival.pns_tasks%rowtype;
begin
  if p_details is null or jsonb_typeof(p_details) <> 'object'
    or octet_length(p_details::text) > 4096 then
    raise exception 'progress details must be an object no larger than 4 KiB'
      using errcode = '22023';
  end if;

  select w.owner_id into v_owner_id
  from psurvival.pns_workers w
  join psurvival.pns_owners o on o.owner_id = w.owner_id
  where w.worker_id = p_worker_id
    and w.enabled = true and w.revoked_at is null and o.status = 'active';

  if v_owner_id is null then
    raise exception 'Worker is not enabled or owner is inactive' using errcode = '42501';
  end if;

  select t.* into v_task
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

revoke all on function psurvival.pns_append_task_progress(text, uuid, jsonb) from public, anon, authenticated;
grant execute on function psurvival.pns_append_task_progress(text, uuid, jsonb) to service_role;
