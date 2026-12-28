-- What the API lets people see and do, with the real database roles: Row Level Security and grants.
\set a '''aaaaaaaa-0000-0000-0000-000000000121'''
\set b '''bbbbbbbb-0000-0000-0000-000000000122'''
\set x '''dddddddd-0000-0000-0000-000000000123'''

-- Runs a query as an API role and returns its single number or text.
create or replace function pg_temp.ask(p_role text, p_query text) returns text language plpgsql as $$
declare
  v text;
begin
  execute format('set local role %I', p_role);
  execute p_query into v;
  reset role;
  return v;
end $$;

-- Runs a statement as an API role and expects the database to refuse it.
create or replace function pg_temp.denied(p_role text, p_statement text, label text) returns void language plpgsql as $$
begin
  begin
    execute format('set local role %I', p_role);
    execute p_statement;
  exception when insufficient_privilege then
    return;
  end;
  raise exception 'FAILED: % (allowed)', label;
end $$;

insert into auth.users (id) values (:a), (:b), (:x);

select pg_temp.be(:a);
select public.create_group('Ski', 'EUR', 0::smallint, 'Anna', array['Ben']) as gid \gset
select id as anna from public.members where group_id = :'gid' and name = 'Anna' \gset
select id as ben from public.members where group_id = :'gid' and name = 'Ben' \gset
select invite_code as code from public.groups where id = :'gid' \gset
select public.save_expense(gen_random_uuid(), :'gid', 'Pizza', 3000, '2026-11-08', :'anna', array[:'ben', :'anna']::uuid[], false, 'shares', array[2, 1]::bigint[]) as eid \gset
select public.save_expense(:'eid', :'gid', 'Pizza', 3600, '2026-11-08', :'anna', array[:'ben', :'anna']::uuid[], false, 'shares', array[2, 1]::bigint[]);
select public.set_payment_details('annah', null, null);
select public.send_message(gen_random_uuid(), :'gid', 'Hallo');
select public.set_chat_muted(:'gid', true);
select public.register_device(repeat('12', 32), 'sandbox');

-- Members see everything in their group ---------------------------------------
select pg_temp.check(pg_temp.ask('authenticated', 'select count(*) from public.groups') = '1', 'A sees the group');
select pg_temp.check(pg_temp.ask('authenticated', 'select count(*) from public.members') = '2', 'and its members');
select pg_temp.check(pg_temp.ask('authenticated', 'select count(*) from public.expenses') = '1', 'and expenses');
select pg_temp.check(pg_temp.ask('authenticated', 'select count(*) from public.group_events') = '2', 'and the history');
select pg_temp.check(pg_temp.ask('authenticated', 'select count(*) from public.chat_messages') = '1', 'and the chat');

-- Outsiders see nothing, not even through a direct query for a known id ----------------
select pg_temp.be(:x);
select pg_temp.check(pg_temp.ask('authenticated', format('select count(*) from public.%I', t)) = '0', 'outsider sees no ' || t)
from unnest(array['groups', 'members', 'expenses', 'group_events', 'chat_messages', 'chat_states', 'payment_details']) as t;
select pg_temp.check(pg_temp.ask('authenticated', 'select public.my_groups()') = '[]', 'my_groups is empty for an outsider');
select pg_temp.check(pg_temp.ask('authenticated', format('select count(*) from public.groups where id = %L', :'gid')) = '0', 'also not by id');

-- Joining opens the group, payment details and chat, but not A's own chat settings --------
select pg_temp.be(:b);
select public.join_group(:'code', :'ben');
select pg_temp.check(pg_temp.ask('authenticated', 'select count(*) from public.expenses') = '1', 'B sees the expense after joining');
select pg_temp.check(pg_temp.ask('authenticated', 'select paypal from public.payment_details') = 'annah', 'and how Anna wants to be paid');
select pg_temp.check(pg_temp.ask('authenticated', 'select count(*) from public.chat_states') = '0', 'muting stays private');

-- The document the app decodes (GroupRepository.swift), read with B's rights ---------------
select pg_temp.ask('authenticated', 'select public.my_groups() -> 0') as doc \gset
select pg_temp.check((:'doc'::jsonb ->> 'name') = 'Ski' and (:'doc'::jsonb ->> 'id') = :'gid', 'name and id');
select pg_temp.check(jsonb_array_length(:'doc'::jsonb -> 'members') = 2 and (:'doc'::jsonb #>> '{members,0,name}') = 'Anna', 'members in order');
select pg_temp.check((:'doc'::jsonb #> '{expenses,0,participant_ids}') = jsonb_build_array(:'ben', :'anna')
  and (:'doc'::jsonb #> '{expenses,0,split_values}') = '[2, 1]' and (:'doc'::jsonb #> '{expenses,0,amount_cents}') = '3600'
  and (:'doc'::jsonb #>> '{expenses,0,spent_on}') = '2026-11-08', 'expense with arrays and numbers');
select pg_temp.check((:'doc'::jsonb -> 'edited_expense_ids') = jsonb_build_array(:'eid'), 'edited expenses are marked');
select pg_temp.check((:'doc'::jsonb -> 'unread_messages') = '1' and (:'doc'::jsonb -> 'chat_muted') = 'false', 'unread and muted are B''s own');
select pg_temp.be(:a);
select pg_temp.check((pg_temp.ask('authenticated', 'select public.my_groups() -> 0')::jsonb -> 'chat_muted') = 'true'
  and (pg_temp.ask('authenticated', 'select public.my_groups() -> 0')::jsonb -> 'unread_messages') = '0', 'and A''s are A''s');

-- More than 1000 expenses arrive complete: a balance over some of them would be wrong ------
select count(public.save_expense(gen_random_uuid(), :'gid', 'Kaffee', 100, '2026-11-09', :'anna', array[:'ben']::uuid[])) from generate_series(1, 1100) \gset n_
select pg_temp.check(jsonb_array_length(pg_temp.ask('authenticated', 'select public.my_groups() -> 0')::jsonb -> 'expenses') = 1101, 'all expenses arrive');

-- Nobody writes tables directly, not even in their own group -------------------------------
select pg_temp.denied(r, format('insert into public.%I default values', t), r || ' cannot insert into ' || t),
       pg_temp.denied(r, format('delete from public.%I', t), r || ' cannot delete from ' || t)
from unnest(array['anon', 'authenticated']) as r, (select tablename as t from pg_tables where schemaname = 'public') as tables;
select pg_temp.denied('authenticated', 'update public.expenses set amount_cents = 1', 'no direct edits');
select pg_temp.denied('authenticated', 'update public.members set user_id = null', 'no unlinking others');
select pg_temp.denied('authenticated', 'select * from public.device_tokens', 'device tokens are not readable');
select pg_temp.denied('authenticated', 'select * from public.reminders', 'reminders are not readable');
select pg_temp.denied('authenticated', 'select * from public.profiles', 'profiles are not readable');

-- Helpers can't be called, or anyone could rename people or read balances --------------------
select pg_temp.denied('authenticated', format('select private.apply_account_name(%L, %L)', :b, 'Hack'), 'no renaming through helpers');
select pg_temp.denied('authenticated', format('select * from private.member_balances(%L)', :'gid'), 'no balances through helpers');
select pg_temp.denied('anon', 'select private.my_group_ids()', 'nothing in private for anon');

-- Signed out: nothing at all ----------------------------------------------------------------
select pg_temp.be(null);
select pg_temp.denied('anon', 'select * from public.groups', 'anon reads no groups');
select pg_temp.denied('anon', 'select public.my_groups()', 'anon calls nothing');
select pg_temp.denied('anon', format('select public.preview_invite(%L)', :'code'), 'anon cannot preview invites');

-- Guards for later migrations ---------------------------------------------------------------
select pg_temp.check((select count(*) = 0 from pg_class where relnamespace = 'public'::regnamespace and relkind = 'r' and not relrowsecurity),
  'every table in public has Row Level Security');
select pg_temp.check((select count(*) = 0 from pg_proc where pronamespace = 'public'::regnamespace and has_function_privilege('anon', oid, 'execute')),
  'no function in public is open to anon');
select pg_temp.check((select array_agg(p.proname::text order by p.proname) = array['my_contact_ids', 'my_group_ids'] from pg_proc p
  where pronamespace = 'private'::regnamespace and has_function_privilege('authenticated', p.oid, 'execute')),
  'only what the policies need is callable in private');
select pg_temp.check((select count(*) = 0 from pg_proc p where pronamespace in ('public'::regnamespace, 'private'::regnamespace)
  and not coalesce(p.proconfig, '{}') @> array['search_path=""']), 'every function pins its search_path');
