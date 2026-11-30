-- PnS Survival Orchestrator v1 foundation in its dedicated PostgreSQL schema.
create schema psurvival authorization postgres;

-- This migration is a draft in the feature branch only; do not apply to production
-- until the operator identity/enrollment and isolated test gates are accepted.

create table psurvival.pns_owners (
  owner_id uuid primary key references auth.users(id) on delete cascade,
  status text not null default 'active'
    check (status in ('active', 'suspended')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table psurvival.pns_workers (
  worker_id text primary key
    check (length(worker_id) between 1 and 128),
  owner_id uuid not null references psurvival.pns_owners(owner_id) on delete cascade,
  token_hash text not null unique
    check (token_hash ~ '^[0-9a-f]{64}$'),
  label text not null default 'PnS Android Worker'
    check (length(label) between 1 and 120),
  enabled boolean not null default true,
  revoked_at timestamptz,
  capabilities jsonb not null default '{}'::jsonb
    check (jsonb_typeof(capabilities) = 'object'),
  last_seen_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (owner_id, worker_id)
);

create table psurvival.pns_pairing_codes (
  code_hash text primary key
    check (code_hash ~ '^[0-9a-f]{64}$'),
  owner_id uuid not null references psurvival.pns_owners(owner_id) on delete cascade,
  label text not null default 'PnS Android Worker'
    check (length(label) between 1 and 120),
  expires_at timestamptz not null,
  consumed_at timestamptz,
  created_at timestamptz not null default now(),
  check (expires_at > created_at)
);

create table psurvival.pns_tasks (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references psurvival.pns_owners(owner_id) on delete cascade,
  assigned_worker_id text,
  task_type text not null
    check (task_type ~ '^[a-z][a-z0-9_]{0,63}$'),
  payload jsonb not null
    check (jsonb_typeof(payload) = 'object'),
  status text not null default 'queued'
    check (status in ('queued', 'running', 'succeeded', 'failed', 'cancelled')),
  priority integer not null default 0
    check (priority between -100 and 100),
  scheduled_at timestamptz not null default now(),
  idempotency_key text not null
    check (idempotency_key ~ '^[A-Za-z0-9._:-]{8,128}$'),
  attempts integer not null default 0
    check (attempts between 0 and 10),
  max_attempts integer not null default 3
    check (max_attempts between 1 and 10),
  lease_expires_at timestamptz,
  started_at timestamptz,
  finished_at timestamptz,
  result jsonb
    check (result is null or jsonb_typeof(result) = 'object'),
  last_error text
    check (last_error is null or length(last_error) <= 500),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (owner_id, idempotency_key),
  unique (id, owner_id),
  foreign key (owner_id, assigned_worker_id)
    references psurvival.pns_workers(owner_id, worker_id),
  check (attempts <= max_attempts),
  check (
    (status = 'running' and assigned_worker_id is not null and lease_expires_at is not null)
    or
    (status <> 'running' and lease_expires_at is null)
  )
);

create table psurvival.pns_task_events (
  id uuid primary key default gen_random_uuid(),
  task_id uuid not null,
  owner_id uuid not null references psurvival.pns_owners(owner_id) on delete cascade,
  foreign key (task_id, owner_id) references psurvival.pns_tasks(id, owner_id) on delete cascade,
  worker_id text,
  foreign key (owner_id, worker_id) references psurvival.pns_workers(owner_id, worker_id),
  event_type text not null
    check (event_type in (
      'queued', 'claimed', 'heartbeat', 'progress', 'succeeded',
      'failed', 'cancelled', 'lease_expired', 'retry_scheduled',
      'verified', 'verification_inconclusive'
    )),
  details jsonb not null default '{}'::jsonb
    check (jsonb_typeof(details) = 'object'),
  created_at timestamptz not null default now()
);

create table psurvival.pns_task_evidence (
  id uuid primary key default gen_random_uuid(),
  task_id uuid not null,
  owner_id uuid not null references psurvival.pns_owners(owner_id) on delete cascade,
  foreign key (task_id, owner_id) references psurvival.pns_tasks(id, owner_id) on delete cascade,
  worker_id text,
  foreign key (owner_id, worker_id) references psurvival.pns_workers(owner_id, worker_id),
  attempt integer not null check (attempt between 0 and 10),
  evidence_type text not null
    check (evidence_type in ('ui_snapshot', 'ocr', 'screen_classification', 'worker_diagnostic')),
  payload jsonb not null
    check (jsonb_typeof(payload) = 'object'),
  payload_bytes integer not null
    check (payload_bytes between 1 and 131072),
  sha256 text not null
    check (sha256 ~ '^[0-9a-f]{64}$'),
  created_at timestamptz not null default now(),
  check (payload_bytes = octet_length(payload::text))
);

create table psurvival.pns_schedules (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references psurvival.pns_owners(owner_id) on delete cascade,
  schedule_key text not null
    check (schedule_key ~ '^[a-z][a-z0-9_]{0,63}$'),
  schedule_type text not null
    check (schedule_type ~ '^[a-z][a-z0-9_]{0,63}$'),
  timezone text not null default 'Europe/Moscow'
    check (length(timezone) between 1 and 80),
  config jsonb not null default '{}'::jsonb
    check (jsonb_typeof(config) = 'object'),
  enabled boolean not null default false,
  next_run_at timestamptz,
  last_run_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  unique (owner_id, schedule_key)
);

create index pns_tasks_queue_idx
  on psurvival.pns_tasks (owner_id, status, priority desc, scheduled_at, created_at);

create index pns_tasks_worker_idx
  on psurvival.pns_tasks (assigned_worker_id, status, lease_expires_at)
  where assigned_worker_id is not null;

create index pns_task_events_task_idx
  on psurvival.pns_task_events (task_id, created_at);

create index pns_task_evidence_task_idx
  on psurvival.pns_task_evidence (task_id, attempt, created_at);

create index pns_schedules_due_idx
  on psurvival.pns_schedules (enabled, next_run_at)
  where enabled = true;

alter table psurvival.pns_owners enable row level security;
alter table psurvival.pns_workers enable row level security;
alter table psurvival.pns_pairing_codes enable row level security;
alter table psurvival.pns_tasks enable row level security;
alter table psurvival.pns_task_events enable row level security;
alter table psurvival.pns_task_evidence enable row level security;
alter table psurvival.pns_schedules enable row level security;

revoke all on schema psurvival from public, anon, authenticated;
grant usage on schema psurvival to service_role;

alter default privileges for role postgres in schema psurvival
  revoke execute on functions from public;
alter default privileges for role postgres in schema psurvival
  grant select, insert, update, delete on tables to service_role;
alter default privileges for role postgres in schema psurvival
  grant execute on functions to service_role;
alter default privileges for role postgres in schema psurvival
  grant usage, select on sequences to service_role;

revoke all on table
  psurvival.pns_owners,
  psurvival.pns_workers,
  psurvival.pns_pairing_codes,
  psurvival.pns_tasks,
  psurvival.pns_task_events,
  psurvival.pns_task_evidence,
  psurvival.pns_schedules
from public, anon, authenticated;

grant select, insert, update, delete on table
  psurvival.pns_owners,
  psurvival.pns_workers,
  psurvival.pns_pairing_codes,
  psurvival.pns_tasks,
  psurvival.pns_task_events,
  psurvival.pns_task_evidence,
  psurvival.pns_schedules
to service_role;

alter role authenticator set pgrst.db_schemas = 'public, psurvival';
notify pgrst, 'reload config';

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

  with expired as (
    update psurvival.pns_tasks t
    set status = case when t.attempts >= t.max_attempts then 'failed' else 'queued' end,
        assigned_worker_id = null,
        lease_expires_at = null,
        finished_at = case when t.attempts >= t.max_attempts then now() else null end,
        last_error = 'Worker lease expired before completion',
        updated_at = now()
    where t.owner_id = v_owner_id
      and t.status = 'running'
      and t.lease_expires_at is not null
      and t.lease_expires_at <= now()
    returning t.id, t.owner_id, t.assigned_worker_id, t.status, t.attempts
  )
  insert into psurvival.pns_task_events(task_id, owner_id, worker_id, event_type, details)
  select e.id, e.owner_id, e.assigned_worker_id,
         case when e.status = 'failed' then 'failed' else 'lease_expired' end,
         jsonb_build_object('attempts', e.attempts, 'reason', 'lease_expired')
  from expired e;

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


-- Operator task creation is owner-scoped and idempotent. The Edge Function
-- derives p_owner_id from a verified Supabase Auth JWT; clients never choose it.
create or replace function psurvival.pns_create_task(
  p_owner_id uuid,
  p_task_type text,
  p_payload jsonb,
  p_idempotency_key text,
  p_priority integer default 0,
  p_scheduled_at timestamptz default now(),
  p_max_attempts integer default 3
)
returns jsonb
language plpgsql
security definer
set search_path = pg_catalog
as $$
declare
  v_task psurvival.pns_tasks%rowtype;
begin
  if not exists (
    select 1 from psurvival.pns_owners o
    where o.owner_id = p_owner_id and o.status = 'active'
  ) then
    raise exception 'PnS owner is not active' using errcode = '42501';
  end if;

  insert into psurvival.pns_tasks(
    owner_id, task_type, payload, idempotency_key, priority, scheduled_at, max_attempts
  )
  values (
    p_owner_id, p_task_type, p_payload, p_idempotency_key,
    p_priority, coalesce(p_scheduled_at, now()), p_max_attempts
  )
  on conflict (owner_id, idempotency_key) do nothing
  returning * into v_task;

  if not found then
    select t.* into v_task
    from psurvival.pns_tasks t
    where t.owner_id = p_owner_id and t.idempotency_key = p_idempotency_key;

    if v_task.task_type <> p_task_type or v_task.payload <> p_payload then
      raise exception 'idempotency key already used with a different task payload'
        using errcode = '23505';
    end if;

    return jsonb_build_object('task', to_jsonb(v_task), 'created', false);
  end if;

  insert into psurvival.pns_task_events(task_id, owner_id, event_type, details)
  values (
    v_task.id, p_owner_id, 'queued',
    jsonb_build_object('task_type', p_task_type, 'idempotency_key', p_idempotency_key)
  );

  return jsonb_build_object('task', to_jsonb(v_task), 'created', true);
end;
$$;

create or replace function psurvival.pns_create_pairing_code(
  p_owner_id uuid,
  p_code_hash text,
  p_label text default 'PnS Android Worker',
  p_ttl_seconds integer default 300
)
returns timestamptz
language plpgsql
security definer
set search_path = pg_catalog
as $$
declare
  v_expires_at timestamptz;
begin
  if p_ttl_seconds is null or p_ttl_seconds < 60 or p_ttl_seconds > 900 then
    raise exception 'pairing TTL must be between 60 and 900 seconds' using errcode = '22023';
  end if;
  if p_code_hash is null or p_code_hash !~ '^[0-9a-f]{64}$' then
    raise exception 'invalid pairing code hash' using errcode = '22023';
  end if;
  if not exists (
    select 1 from psurvival.pns_owners o
    where o.owner_id = p_owner_id and o.status = 'active'
  ) then
    raise exception 'PnS owner is not active' using errcode = '42501';
  end if;

  v_expires_at := now() + make_interval(secs => p_ttl_seconds);
  insert into psurvival.pns_pairing_codes(code_hash, owner_id, label, expires_at)
  values (p_code_hash, p_owner_id, coalesce(nullif(trim(p_label), ''), 'PnS Android Worker'), v_expires_at);
  return v_expires_at;
end;
$$;

create or replace function psurvival.pns_enroll_worker(
  p_code_hash text,
  p_worker_id text,
  p_token_hash text,
  p_capabilities jsonb default '{}'::jsonb
)
returns jsonb
language plpgsql
security definer
set search_path = pg_catalog
as $$
declare
  v_owner_id uuid;
  v_label text;
begin
  select c.owner_id, c.label into v_owner_id, v_label
  from psurvival.pns_pairing_codes c
  join psurvival.pns_owners o on o.owner_id = c.owner_id
  where c.code_hash = p_code_hash
    and c.consumed_at is null
    and c.expires_at > now()
    and o.status = 'active'
  for update of c;

  if v_owner_id is null then
    raise exception 'pairing code is invalid, expired or already used' using errcode = '42501';
  end if;
  if p_worker_id is null or length(p_worker_id) < 1 or length(p_worker_id) > 128 then
    raise exception 'invalid worker id' using errcode = '22023';
  end if;
  if p_token_hash is null or p_token_hash !~ '^[0-9a-f]{64}$' then
    raise exception 'invalid worker token hash' using errcode = '22023';
  end if;
  if p_capabilities is null or jsonb_typeof(p_capabilities) <> 'object'
    or octet_length(p_capabilities::text) > 4096 then
    raise exception 'invalid Worker capabilities' using errcode = '22023';
  end if;

  update psurvival.pns_pairing_codes
  set consumed_at = now()
  where code_hash = p_code_hash and consumed_at is null;

  insert into psurvival.pns_workers(worker_id, owner_id, token_hash, label, capabilities)
  values (p_worker_id, v_owner_id, p_token_hash, v_label, p_capabilities);

  return jsonb_build_object('owner_id', v_owner_id, 'worker_id', p_worker_id);
end;
$$;

create or replace function psurvival.pns_heartbeat_worker(p_worker_id text)
returns boolean
language plpgsql
security definer
set search_path = pg_catalog
as $$
begin
  update psurvival.pns_workers w
  set last_seen_at = now(), updated_at = now()
  from psurvival.pns_owners o
  where w.worker_id = p_worker_id
    and w.owner_id = o.owner_id
    and w.enabled = true
    and w.revoked_at is null
    and o.status = 'active';
  return found;
end;
$$;

create or replace function psurvival.pns_heartbeat_task(
  p_worker_id text,
  p_task_id uuid,
  p_lease_seconds integer default 90
)
returns timestamptz
language plpgsql
security definer
set search_path = pg_catalog
as $$
declare
  v_owner_id uuid;
  v_lease_expires_at timestamptz;
begin
  if p_lease_seconds is null or p_lease_seconds < 15 or p_lease_seconds > 600 then
    raise exception 'lease must be between 15 and 600 seconds' using errcode = '22023';
  end if;

  select w.owner_id into v_owner_id
  from psurvival.pns_workers w
  join psurvival.pns_owners o on o.owner_id = w.owner_id
  where w.worker_id = p_worker_id
    and w.enabled = true and w.revoked_at is null and o.status = 'active';

  if v_owner_id is null then
    raise exception 'Worker is not enabled or owner is inactive' using errcode = '42501';
  end if;

  update psurvival.pns_tasks t
  set lease_expires_at = now() + make_interval(secs => p_lease_seconds),
      updated_at = now()
  where t.id = p_task_id
    and t.owner_id = v_owner_id
    and t.assigned_worker_id = p_worker_id
    and t.status = 'running'
    and t.lease_expires_at > now()
  returning t.lease_expires_at into v_lease_expires_at;

  if v_lease_expires_at is null then
    raise exception 'task is not leased to this Worker or lease has expired'
      using errcode = '40001';
  end if;

  insert into psurvival.pns_task_events(task_id, owner_id, worker_id, event_type, details)
  values (p_task_id, v_owner_id, p_worker_id, 'heartbeat',
    jsonb_build_object('lease_expires_at', v_lease_expires_at));

  update psurvival.pns_workers
  set last_seen_at = now(), updated_at = now()
  where worker_id = p_worker_id;

  return v_lease_expires_at;
end;
$$;

create or replace function psurvival.pns_report_task(
  p_worker_id text,
  p_task_id uuid,
  p_report_status text,
  p_result jsonb default null,
  p_error_code text default null,
  p_error text default null,
  p_retryable boolean default false,
  p_evidence jsonb default '[]'::jsonb
)
returns jsonb
language plpgsql
security definer
set search_path = pg_catalog
as $$
declare
  v_owner_id uuid;
  v_task psurvival.pns_tasks%rowtype;
  v_item jsonb;
  v_evidence_type text;
  v_payload jsonb;
  v_sha256 text;
  v_final_status text;
  v_event_type text;
begin
  if p_report_status not in ('succeeded', 'failed') then
    raise exception 'report status must be succeeded or failed' using errcode = '22023';
  end if;
  if p_report_status = 'succeeded' and
    (p_result is null or jsonb_typeof(p_result) <> 'object') then
    raise exception 'successful report requires an object result' using errcode = '22023';
  end if;
  if p_report_status = 'failed' and
    (p_error is null or length(p_error) < 1 or length(p_error) > 500) then
    raise exception 'failed report requires an error of at most 500 characters' using errcode = '22023';
  end if;
  if p_evidence is null or jsonb_typeof(p_evidence) <> 'array'
    or jsonb_array_length(p_evidence) > 5
    or octet_length(p_evidence::text) > 131072 then
    raise exception 'evidence must be an array of at most five items and 128 KiB total'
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

  for v_item in select value from jsonb_array_elements(p_evidence)
  loop
    v_evidence_type := v_item ->> 'evidence_type';
    v_payload := v_item -> 'payload';
    v_sha256 := v_item ->> 'sha256';

    if v_evidence_type not in ('ui_snapshot', 'ocr', 'screen_classification', 'worker_diagnostic')
      or v_payload is null or jsonb_typeof(v_payload) <> 'object'
      or octet_length(v_payload::text) < 1 or octet_length(v_payload::text) > 131072
      or v_sha256 is null or v_sha256 !~ '^[0-9a-f]{64}$' then
      raise exception 'invalid evidence item' using errcode = '22023';
    end if;

    insert into psurvival.pns_task_evidence(
      task_id, owner_id, worker_id, attempt, evidence_type, payload, payload_bytes, sha256
    )
    values (
      p_task_id, v_owner_id, p_worker_id, v_task.attempts,
      v_evidence_type, v_payload, octet_length(v_payload::text), v_sha256
    );
  end loop;

  if p_report_status = 'succeeded' then
    v_final_status := 'succeeded';
    v_event_type := 'succeeded';
    update psurvival.pns_tasks
    set status = 'succeeded',
        assigned_worker_id = null,
        lease_expires_at = null,
        finished_at = now(),
        result = p_result,
        last_error = null,
        updated_at = now()
    where id = p_task_id;
  elsif p_retryable and v_task.attempts < v_task.max_attempts then
    v_final_status := 'queued';
    v_event_type := 'retry_scheduled';
    update psurvival.pns_tasks
    set status = 'queued',
        assigned_worker_id = null,
        lease_expires_at = null,
        finished_at = null,
        result = null,
        last_error = p_error,
        updated_at = now()
    where id = p_task_id;
  else
    v_final_status := 'failed';
    v_event_type := 'failed';
    update psurvival.pns_tasks
    set status = 'failed',
        assigned_worker_id = null,
        lease_expires_at = null,
        finished_at = now(),
        result = null,
        last_error = p_error,
        updated_at = now()
    where id = p_task_id;
  end if;

  insert into psurvival.pns_task_events(task_id, owner_id, worker_id, event_type, details)
  values (
    p_task_id, v_owner_id, p_worker_id, v_event_type,
    jsonb_build_object(
      'attempt', v_task.attempts,
      'error_code', p_error_code,
      'error', p_error,
      'retryable', p_retryable
    )
  );

  update psurvival.pns_workers
  set last_seen_at = now(), updated_at = now()
  where worker_id = p_worker_id;

  return jsonb_build_object(
    'task_id', p_task_id,
    'status', v_final_status,
    'attempt', v_task.attempts,
    'objective_verification', 'pending'
  );
end;
$$;

revoke all on function psurvival.pns_create_task(uuid, text, jsonb, text, integer, timestamptz, integer) from public, anon, authenticated;
revoke all on function psurvival.pns_create_pairing_code(uuid, text, text, integer) from public, anon, authenticated;
revoke all on function psurvival.pns_enroll_worker(text, text, text, jsonb) from public, anon, authenticated;
revoke all on function psurvival.pns_heartbeat_worker(text) from public, anon, authenticated;
revoke all on function psurvival.pns_heartbeat_task(text, uuid, integer) from public, anon, authenticated;
revoke all on function psurvival.pns_report_task(text, uuid, text, jsonb, text, text, boolean, jsonb) from public, anon, authenticated;

grant execute on function psurvival.pns_create_task(uuid, text, jsonb, text, integer, timestamptz, integer) to service_role;
grant execute on function psurvival.pns_create_pairing_code(uuid, text, text, integer) to service_role;
grant execute on function psurvival.pns_enroll_worker(text, text, text, jsonb) to service_role;
grant execute on function psurvival.pns_heartbeat_worker(text) to service_role;
grant execute on function psurvival.pns_heartbeat_task(text, uuid, integer) to service_role;
grant execute on function psurvival.pns_report_task(text, uuid, text, jsonb, text, text, boolean, jsonb) to service_role;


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
  select t.* into v_task
  from psurvival.pns_tasks t
  where t.id = p_task_id and t.owner_id = p_owner_id
  for update;

  if not found then
    raise exception 'task not found' using errcode = 'P0002';
  end if;
  if v_task.status <> 'queued' then
    raise exception 'only queued tasks can be cancelled'
      using errcode = '40001';
  end if;

  update psurvival.pns_tasks
  set status = 'cancelled',
      finished_at = now(),
      updated_at = now()
  where id = p_task_id
  returning * into v_task;

  insert into psurvival.pns_task_events(task_id, owner_id, event_type, details)
  values (
    p_task_id, p_owner_id, 'cancelled',
    jsonb_build_object('cancelled_before_claim', true)
  );

  return jsonb_build_object('task_id', p_task_id, 'status', v_task.status);
end;
$$;

revoke all on function psurvival.pns_cancel_task(uuid, uuid) from public, anon, authenticated;
grant execute on function psurvival.pns_cancel_task(uuid, uuid) to service_role;
