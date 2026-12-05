-- Clear legacy Worker-self-reported capability flags. They were never owner-authorized.
update psurvival.pns_workers
set capabilities = '{}'::jsonb
where capabilities is not null;

-- There is no Worker-controlled path for authorization grants. Heartbeats may
-- refresh descriptive metadata only; the validated object replaces stored data.
create or replace function psurvival.pns_heartbeat_worker(
  p_worker_id text,
  p_capabilities jsonb default null
)
returns boolean
language plpgsql
security definer
set search_path = pg_catalog
as $$
begin
  if p_capabilities is not null and (
    jsonb_typeof(p_capabilities) is distinct from 'object'
    or (p_capabilities - 'protocol' - 'app_version' - 'game_package') <> '{}'::jsonb
    or not (p_capabilities ?& array['protocol', 'app_version', 'game_package'])
    or jsonb_typeof(p_capabilities -> 'protocol') is distinct from 'string'
    or p_capabilities ->> 'protocol' <> 'pns-worker/0.1'
    or jsonb_typeof(p_capabilities -> 'app_version') is distinct from 'string'
    or p_capabilities ->> 'app_version' !~ '^[0-9]+\.[0-9]+\.[0-9]+-pns-sentinel$'
    or jsonb_typeof(p_capabilities -> 'game_package') is distinct from 'string'
    or p_capabilities ->> 'game_package' <> 'com.global.ztmslg'
  ) then
    raise exception 'invalid Worker metadata' using errcode = '22023';
  end if;

  update psurvival.pns_workers w
  set last_seen_at = now(),
      updated_at = now(),
      capabilities = case
        when p_capabilities is null then coalesce(w.capabilities, '{}'::jsonb)
        else p_capabilities
      end
  from psurvival.pns_owners o
  where w.worker_id = p_worker_id
    and w.owner_id = o.owner_id
    and w.enabled = true
    and w.revoked_at is null
    and o.status = 'active';
  return found;
end;
$$;

revoke all on function psurvival.pns_heartbeat_worker(text, jsonb) from public, anon, authenticated;
grant execute on function psurvival.pns_heartbeat_worker(text, jsonb) to service_role;
