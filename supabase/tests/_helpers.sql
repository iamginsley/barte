-- Shared by every test file (psql runs it in the same session first).

-- Everything after this is called by that person, like the API does it with their token; null signs out.
-- The role stays the owner so tests can look at any row; 12_access_test.sql switches roles for real.
create or replace function pg_temp.be(p_user uuid) returns void language sql as $$
  select set_config('request.jwt.claims', case when p_user is null then '' else json_build_object('sub', p_user, 'role', 'authenticated')::text end, false);
$$;
select pg_temp.be(null);

-- One of my groups as the app receives it.
create or replace function pg_temp.my_group(p_id uuid) returns jsonb language sql as $$
  select g from jsonb_array_elements(public.my_groups()) as g where g ->> 'id' = p_id::text;
$$;

create or replace function pg_temp.check(ok boolean, label text) returns void language plpgsql as $$
begin
  if not coalesce(ok, false) then raise exception 'FAILED: %', label; end if;
end $$;

-- Runs a statement and expects it to fail with the given hint (or any error when null).
-- The app picks its text by the hint.
create or replace function pg_temp.fails(statement text, expected text, label text) returns void language plpgsql as $$
declare
  v_hint text;
begin
  begin
    execute statement;
  exception when others then
    get stacked diagnostics v_hint = pg_exception_hint;
    if expected is not null and v_hint is distinct from expected then
      raise exception 'FAILED: % (got "%" / "%", expected "%")', label, sqlerrm, v_hint, expected;
    end if;
    return;
  end;
  raise exception 'FAILED: % (no error)', label;
end $$;
