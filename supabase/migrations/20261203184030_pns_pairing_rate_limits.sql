-- Pairing abuse controls. Only keyed hashes and aggregate counters are retained.
create table psurvival.pns_pairing_rate_limits (
  bucket_type text not null check (bucket_type in ('client', 'code')),
  bucket_hash text not null check (bucket_hash ~ '^[0-9a-f]{64}$'),
  window_started_at timestamptz not null default now(),
  attempt_count integer not null default 0 check (attempt_count >= 0),
  blocked_until timestamptz,
  total_attempts bigint not null default 0 check (total_attempts >= 0),
  blocked_attempts bigint not null default 0 check (blocked_attempts >= 0),
  last_attempt_at timestamptz not null default now(),
  last_outcome text not null default 'allowed'
    check (last_outcome in ('allowed', 'rate_limited')),
  primary key (bucket_type, bucket_hash)
);

alter table psurvival.pns_pairing_rate_limits enable row level security;
revoke all on table psurvival.pns_pairing_rate_limits from public, anon, authenticated;
grant select, insert, update, delete on table psurvival.pns_pairing_rate_limits to service_role;

create or replace function psurvival.pns_check_pairing_rate_limit(
  p_client_hash text,
  p_code_hash text
)
returns jsonb
language plpgsql
security invoker
set search_path = pg_catalog
as $$
declare
  v_bucket record;
  v_window_start timestamptz;
  v_attempt_count integer;
  v_blocked_until timestamptz;
  v_allowed boolean := true;
  v_retry_after integer := 0;
  v_window interval := interval '5 minutes';
  v_max_attempts integer := 8;
begin
  if p_client_hash is null or p_client_hash !~ '^[0-9a-f]{64}$'
    or p_code_hash is null or p_code_hash !~ '^[0-9a-f]{64}$' then
    raise exception 'invalid pairing rate-limit key' using errcode = '22023';
  end if;

  -- A code bucket is created only for a code issued by this service. Arbitrary
  -- invalid codes therefore cannot create unbounded rows in the telemetry table.
  for v_bucket in
    select 'client'::text as bucket_type, p_client_hash as bucket_hash
    union all
    select 'code', p_code_hash
    where exists (
      select 1 from psurvival.pns_pairing_codes c where c.code_hash = p_code_hash
    )
    order by 1
  loop
    insert into psurvival.pns_pairing_rate_limits as current_bucket (
      bucket_type, bucket_hash, window_started_at, attempt_count,
      blocked_until, total_attempts, blocked_attempts, last_attempt_at,
      last_outcome
    ) values (
      v_bucket.bucket_type, v_bucket.bucket_hash, now(), 1,
      null, 1, 0, now(), 'allowed'
    )
    on conflict (bucket_type, bucket_hash) do update set
      window_started_at = case
        when current_bucket.window_started_at <= now() - v_window then now()
        else current_bucket.window_started_at
      end,
      attempt_count = case
        when current_bucket.window_started_at <= now() - v_window then 1
        else current_bucket.attempt_count + 1
      end,
      blocked_until = case
        when current_bucket.window_started_at <= now() - v_window then null
        when current_bucket.blocked_until > now() then current_bucket.blocked_until
        when current_bucket.attempt_count + 1 > v_max_attempts
          then current_bucket.window_started_at + v_window
        else current_bucket.blocked_until
      end,
      total_attempts = current_bucket.total_attempts + 1,
      blocked_attempts = current_bucket.blocked_attempts + case
        when current_bucket.window_started_at > now() - v_window
          and (current_bucket.blocked_until > now()
            or current_bucket.attempt_count + 1 > v_max_attempts)
          then 1 else 0
      end,
      last_attempt_at = now(),
      last_outcome = case
        when current_bucket.window_started_at > now() - v_window
          and (current_bucket.blocked_until > now()
            or current_bucket.attempt_count + 1 > v_max_attempts)
          then 'rate_limited' else 'allowed'
      end
    returning window_started_at, attempt_count, blocked_until
      into v_window_start, v_attempt_count, v_blocked_until;

    if v_blocked_until is not null and v_blocked_until > now() then
      v_allowed := false;
      v_retry_after := greatest(
        v_retry_after,
        ceil(extract(epoch from (v_blocked_until - now())))::integer
      );
    end if;
  end loop;

  return jsonb_build_object(
    'allowed', v_allowed,
    'retry_after_seconds', v_retry_after
  );
end;
$$;

revoke all on function psurvival.pns_check_pairing_rate_limit(text, text)
  from public, anon, authenticated;
grant execute on function psurvival.pns_check_pairing_rate_limit(text, text)
  to service_role;
