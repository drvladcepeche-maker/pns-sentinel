-- Allow authenticated Workers to refresh enrollment-time capabilities on heartbeat.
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
    jsonb_typeof(p_capabilities) <> 'object'
    or octet_length(p_capabilities::text) > 4096
  ) then
    raise exception 'invalid Worker capabilities' using errcode = '22023';
  end if;

  update psurvival.pns_workers w
  set last_seen_at = now(),
      updated_at = now(),
      capabilities = coalesce(p_capabilities, w.capabilities)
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
