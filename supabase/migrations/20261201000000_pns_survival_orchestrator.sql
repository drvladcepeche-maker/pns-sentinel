-- PnS Survival Orchestrator v1 foundation.
-- This migration is a draft in the feature branch only; do not apply to production
-- until the operator identity/enrollment and isolated test gates are accepted.

create table public.pns_owners (
  owner_id uuid primary key references auth.users(id) on delete cascade,
  status text not null default 'active'
    check (status in ('active', 'suspended')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table public.pns_workers (
  worker_id text primary key
    check (length(worker_id) between 1 and 128),
  owner_id uuid not null references public.pns_owners(owner_id) on delete cascade,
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

create table public.pns_pairing_codes (
  code_hash text primary key
    check (code_hash ~ '^[0-9a-f]{64}$'),
  owner_id uuid not null references public.pns_owners(owner_id) on delete cascade,
  label text not null default 'PnS Android Worker'
    check (length(label) between 1 and 120),
  expires_at timestamptz not null,
  consumed_at timestamptz,
  created_at timestamptz not null default now(),
  check (expires_at > created_at)
);

create table public.pns_tasks (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references public.pns_owners(owner_id) on delete cascade,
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
    references public.pns_workers(owner_id, worker_id),
  check (attempts <= max_attempts),
  check (
    (status = 'running' and assigned_worker_id is not null and lease_expires_at is not null)
    or
    (status <> 'running' and lease_expires_at is null)
  )
);

create table public.pns_task_events (
  id uuid primary key default gen_random_uuid(),
  task_id uuid not null,
  owner_id uuid not null references public.pns_owners(owner_id) on delete cascade,
  foreign key (task_id, owner_id) references public.pns_tasks(id, owner_id) on delete cascade,
  worker_id text,
  foreign key (owner_id, worker_id) references public.pns_workers(owner_id, worker_id),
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

create table public.pns_task_evidence (
  id uuid primary key default gen_random_uuid(),
  task_id uuid not null,
  owner_id uuid not null references public.pns_owners(owner_id) on delete cascade,
  foreign key (task_id, owner_id) references public.pns_tasks(id, owner_id) on delete cascade,
  worker_id text,
  foreign key (owner_id, worker_id) references public.pns_workers(owner_id, worker_id),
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

create table public.pns_schedules (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references public.pns_owners(owner_id) on delete cascade,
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
  on public.pns_tasks (owner_id, status, priority desc, scheduled_at, created_at);

create index pns_tasks_worker_idx
  on public.pns_tasks (assigned_worker_id, status, lease_expires_at)
  where assigned_worker_id is not null;

create index pns_task_events_task_idx
  on public.pns_task_events (task_id, created_at);

create index pns_task_evidence_task_idx
  on public.pns_task_evidence (task_id, attempt, created_at);

create index pns_schedules_due_idx
  on public.pns_schedules (enabled, next_run_at)
  where enabled = true;

alter table public.pns_owners enable row level security;
alter table public.pns_workers enable row level security;
alter table public.pns_pairing_codes enable row level security;
alter table public.pns_tasks enable row level security;
alter table public.pns_task_events enable row level security;
alter table public.pns_task_evidence enable row level security;
alter table public.pns_schedules enable row level security;

revoke all on table
  public.pns_owners,
  public.pns_workers,
  public.pns_pairing_codes,
  public.pns_tasks,
  public.pns_task_events,
  public.pns_task_evidence,
  public.pns_schedules
from public, anon, authenticated;

grant select, insert, update, delete on table
  public.pns_owners,
  public.pns_workers,
  public.pns_pairing_codes,
  public.pns_tasks,
  public.pns_task_events,
  public.pns_task_evidence,
  public.pns_schedules
to service_role;

create or replace function public.pns_claim_next_task(
  p_worker_id text,
  p_lease_seconds integer default 90
)
returns setof public.pns_tasks
language plpgsql
security definer
set search_path = pg_catalog
as $$
declare
  v_owner_id uuid;
  v_task public.pns_tasks%rowtype;
begin
  if p_worker_id is null or length(p_worker_id) < 1 or length(p_worker_id) > 128 then
    raise exception 'invalid worker id' using errcode = '22023';
  end if;
  if p_lease_seconds is null or p_lease_seconds < 15 or p_lease_seconds > 600 then
    raise exception 'lease must be between 15 and 600 seconds' using errcode = '22023';
  end if;

  select w.owner_id into v_owner_id
  from public.pns_workers w
  join public.pns_owners o on o.owner_id = w.owner_id
  where w.worker_id = p_worker_id
    and w.enabled = true
    and w.revoked_at is null
    and o.status = 'active';

  if v_owner_id is null then
    raise exception 'worker is not enabled or owner is inactive' using errcode = '42501';
  end if;

  with expired as (
    update public.pns_tasks t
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
  insert into public.pns_task_events(task_id, owner_id, worker_id, event_type, details)
  select e.id, e.owner_id, e.assigned_worker_id,
         case when e.status = 'failed' then 'failed' else 'lease_expired' end,
         jsonb_build_object('attempts', e.attempts, 'reason', 'lease_expired')
  from expired e;

  select t.* into v_task
  from public.pns_tasks t
  where t.owner_id = v_owner_id
    and t.status = 'queued'
    and t.scheduled_at <= now()
    and t.attempts < t.max_attempts
    and (t.assigned_worker_id is null or t.assigned_worker_id = p_worker_id)
  order by t.priority desc, t.scheduled_at asc, t.created_at asc
  for update skip locked
  limit 1;

  if not found then
    update public.pns_workers
    set last_seen_at = now(), updated_at = now()
    where worker_id = p_worker_id;
    return;
  end if;

  update public.pns_tasks
  set status = 'running',
      assigned_worker_id = p_worker_id,
      started_at = coalesce(started_at, now()),
      lease_expires_at = now() + make_interval(secs => p_lease_seconds),
      attempts = attempts + 1,
      updated_at = now()
  where id = v_task.id
  returning * into v_task;

  insert into public.pns_task_events(task_id, owner_id, worker_id, event_type, details)
  values (
    v_task.id, v_owner_id, p_worker_id, 'claimed',
    jsonb_build_object('attempt', v_task.attempts, 'lease_expires_at', v_task.lease_expires_at)
  );

  update public.pns_workers
  set last_seen_at = now(), updated_at = now()
  where worker_id = p_worker_id;

  return next v_task;
end;
$$;

revoke all on function public.pns_claim_next_task(text, integer) from public, anon, authenticated;
grant execute on function public.pns_claim_next_task(text, integer) to service_role;
