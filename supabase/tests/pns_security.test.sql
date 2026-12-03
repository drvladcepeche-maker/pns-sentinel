begin;
create extension if not exists pgtap with schema extensions;
select plan(7);

select ok(
  not exists (
    select expected.table_name
    from unnest(array[
      'pns_owners', 'pns_workers', 'pns_pairing_codes', 'pns_tasks',
      'pns_task_events', 'pns_task_evidence', 'pns_schedules',
      'pns_pairing_rate_limits'
    ]) as expected(table_name)
    except
    select c.relname
    from pg_class c
    join pg_namespace n on n.oid = c.relnamespace
    where n.nspname = 'psurvival' and c.relkind = 'r' and c.relname like 'pns_%'
  ),
  'all eight expected PnS tables exist'
);

select ok(
  not exists (
    select 1 from pg_class c
    join pg_namespace n on n.oid = c.relnamespace
    where n.nspname = 'psurvival'
      and c.relname like 'pns_%'
      and c.relkind = 'r'
      and not c.relrowsecurity
  ),
  'RLS is enabled on every PnS table'
);

select ok(
  not exists (
    select 1 from information_schema.role_table_grants
    where table_schema = 'psurvival'
      and table_name like 'pns_%'
      and grantee in ('anon', 'authenticated')
  ),
  'anon and authenticated have no direct PnS table grants'
);

select ok(
  not has_function_privilege(
    'anon',
    'psurvival.pns_create_task(uuid,text,jsonb,text,integer,timestamptz,integer)',
    'EXECUTE'
  ),
  'anon cannot execute the task-creation RPC'
);

select ok(
  not has_function_privilege(
    'authenticated',
    'psurvival.pns_create_task(uuid,text,jsonb,text,integer,timestamptz,integer)',
    'EXECUTE'
  ),
  'authenticated cannot execute the task-creation RPC'
);

select ok(
  has_function_privilege(
    'service_role',
    'psurvival.pns_create_task(uuid,text,jsonb,text,integer,timestamptz,integer)',
    'EXECUTE'
  ),
  'service_role can execute the task-creation RPC'
);

select ok(
  coalesce((
    select not p.prosecdef
    from pg_proc p
    join pg_namespace n on n.oid = p.pronamespace
    where n.nspname = 'psurvival' and p.proname = 'pns_check_pairing_rate_limit'
  ), false),
  'pairing rate-limit RPC remains SECURITY INVOKER'
);

select * from finish();
rollback;
