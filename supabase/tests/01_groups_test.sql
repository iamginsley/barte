-- Groups, joining, members and expenses, as seen by three people:
-- A creates "Ski" with the names Ben and Clara. B joins as Ben. C is an outsider until joining.
-- Who may read what is checked in 12_access_test.sql.
\set a '''aaaaaaaa-0000-0000-0000-000000000001'''
\set b '''bbbbbbbb-0000-0000-0000-000000000002'''
\set c '''cccccccc-0000-0000-0000-000000000003'''

insert into auth.users (id) values (:a), (:b), (:c);

-- A creates a group --------------------------------------------------------
select pg_temp.be(:a);
select id as gid from public.create_group('Ski', 'eur', 1::smallint, ' Anna ', array['Ben', 'Clara', '  ']) as id \gset

select pg_temp.check((select count(*) = 3 from public.members where group_id = :'gid'), 'three members, blank names skipped');
select pg_temp.check((select user_id = :a and name = 'Anna' from public.members where group_id = :'gid' order by created_at limit 1), 'A is the first, linked member');
select pg_temp.check((select currency = 'EUR' and created_by = :a from public.groups where id = :'gid'), 'currency upper-cased, creator set');
select pg_temp.check((select char_length(invite_code) = 8 from public.groups where id = :'gid'), 'invite code generated');

select id as anna from public.members where group_id = :'gid' and name = 'Anna' \gset
select id as ben from public.members where group_id = :'gid' and name = 'Ben' \gset
select id as clara from public.members where group_id = :'gid' and name = 'Clara' \gset
select invite_code as code from public.groups where id = :'gid' \gset

-- No session, no access ------------------------------------------------------
select pg_temp.be(null);
select pg_temp.fails($$select public.create_group('X', 'EUR', 0::smallint, 'X')$$, 'not_signed_in', 'needs a user');
select pg_temp.fails(format('select public.preview_invite(%L)', :'code'), 'not_signed_in', 'codes need a user too');

-- Outsiders cannot write -----------------------------------------------------
select pg_temp.be(:b);
select pg_temp.fails(format('select public.add_member(%L, %L)', :'gid', 'Eve'), 'not_member', 'outsider cannot add members');
select pg_temp.fails(
  format('select public.save_expense(gen_random_uuid(), %L, %L, 100, current_date, %L, array[%L]::uuid[])', :'gid', 'Hack', :'ben', :'ben'),
  'not_member', 'outsider cannot add expenses');
select pg_temp.fails(format('select public.update_group(%L, %L, %L, 0::smallint)', :'gid', 'X', 'EUR'), 'not_member', 'outsider cannot rename');
select pg_temp.fails(format('select public.rename_member(%L, %L)', :'ben', 'X'), 'not_member', 'outsider cannot rename members');
select pg_temp.fails(format('select public.regenerate_invite_code(%L)', :'gid'), 'not_member', 'outsider cannot reset the code');

-- Joining --------------------------------------------------------------------
select pg_temp.fails(format('select public.preview_invite(%L)', 'NOPE1234'), 'invalid_code', 'unknown code');
select pg_temp.check((select (preview ->> 'name') = 'Ski' and not (preview ->> 'is_member')::boolean
  from public.preview_invite(lower(:'code')) as preview), 'preview by code, case-insensitive');
select pg_temp.check((select jsonb_array_length(preview -> 'members') = 3 from public.preview_invite(:'code') as preview), 'preview lists members');
select pg_temp.check((select (preview -> 'members' -> 0 ->> 'is_claimed')::boolean from public.preview_invite(:'code') as preview), 'Anna shows as claimed');
select pg_temp.fails(format('select public.join_group(%L, %L)', :'code', :'anna'), 'member_taken', 'cannot take a claimed name');

select pg_temp.check((select id = :'gid' from public.join_group(:'code', :'ben') as id), 'B joins as Ben');
select pg_temp.check((select (preview ->> 'is_member')::boolean from public.preview_invite(:'code') as preview), 'preview knows B is in');
select pg_temp.check((select id = :'gid' from public.join_group(:'code', :'clara') as id), 'joining again is a no-op');
select pg_temp.check((select user_id is null from public.members where id = :'clara'), 'second join did not claim Clara');

-- Expenses -------------------------------------------------------------------
\set e1 '''eeeeeeee-0000-0000-0000-000000000001'''
select public.save_expense(:e1, :'gid', 'Chalet', 90000, '2026-11-01', :'anna', array[:'anna', :'ben', :'clara', :'ben']::uuid[]);
select pg_temp.check((select cardinality(participant_ids) = 3 and created_by = :b from public.expenses where id = :e1), 'duplicate participants removed, author kept');
select public.save_expense(:e1, :'gid', 'Chalet', 120000, '2026-11-01', :'anna', array[:'anna', :'ben', :'clara']::uuid[]);
select pg_temp.check((select count(*) = 1 and max(amount_cents) = 120000 from public.expenses), 'save again updates');
select pg_temp.fails(
  format('select public.save_expense(gen_random_uuid(), %L, %L, 100, current_date, %L, %L::uuid[])', :'gid', 'Nobody', :'anna', '{}'),
  'no_participants', 'needs participants');
select pg_temp.fails(
  format('select public.save_expense(gen_random_uuid(), %L, %L, 0, current_date, %L, array[%L]::uuid[])', :'gid', 'Zero', :'anna', :'anna'),
  null, 'amount must be positive');
select pg_temp.fails(
  format('select public.save_expense(gen_random_uuid(), %L, %L, 100, current_date, %L, array[%L]::uuid[])', :'gid', 'Stranger', :'anna', gen_random_uuid()),
  'unknown_member', 'participants must be in the group');
select pg_temp.fails(
  format('select public.save_expense(gen_random_uuid(), %L, %L, 100, current_date, %L, array[%L, %L]::uuid[], true)', :'gid', 'Ausgleich', :'ben', :'anna', :'clara'),
  'invalid_settlement', 'settlement has one receiver');
select public.save_expense(gen_random_uuid(), :'gid', 'Ausgleich', 40000, '2026-11-02', :'ben', array[:'anna']::uuid[], true);

-- An expense id from another group cannot be overwritten.
select pg_temp.be(:c);
select id as other from public.create_group('Andere', 'EUR', 0::smallint, 'Chris') as id \gset
select id as chris from public.members where group_id = :'other' \gset
select pg_temp.fails(
  format('select public.save_expense(%L, %L, %L, 100, current_date, %L, array[%L]::uuid[])', :e1, :'other', 'Klau', :'chris', :'chris'),
  'not_member', 'cannot move an expense into another group');
select pg_temp.fails(format('select public.delete_expense(%L)', :e1), 'not_member', 'outsider cannot delete expenses');

-- Members --------------------------------------------------------------------
select pg_temp.be(:b);
select public.rename_member(:'clara', 'Clara S.');
select pg_temp.check((select name = 'Clara S.' from public.members where id = :'clara'), 'rename');
select pg_temp.fails(format('select public.remove_member(%L)', :'clara'), 'member_involved', 'cannot remove someone in expenses');
select pg_temp.fails(format('select public.remove_member(%L)', :'anna'), 'member_linked', 'cannot remove someone with the app');
select id as david from public.add_member(:'gid', 'David') as id \gset
select public.remove_member(:'david');
select pg_temp.check((select count(*) = 3 from public.members where group_id = :'gid'), 'unused name removed');
select pg_temp.fails(format('select public.add_member(%L, %L)', :'gid', '   '), 'empty_name', 'names cannot be blank');
select pg_temp.fails(format('select public.rename_member(gen_random_uuid(), %L)', 'X'), 'member_not_found', 'unknown member');

-- Deleting and leaving -------------------------------------------------------
select pg_temp.check((select count(*) = 0 from pg_proc where proname = 'delete_group'), 'nobody can delete a group');
select public.leave_group(:'gid');
select pg_temp.check((select not private.is_group_member(:'gid', :b)), 'B left');
select pg_temp.check((select user_id is null and name = 'Ben' from public.members where id = :'ben'), 'Ben stays as a name');
select pg_temp.check((select count(*) = 2 from public.expenses where group_id = :'gid'), 'expenses stay');

-- C joins as a new person
select pg_temp.be(:c);
select public.join_group(:'code', null, 'Chris');
select pg_temp.check((select count(*) = 4 from public.members where group_id = :'gid'), 'Chris added');

-- A regenerates the code: the old one stops working
select pg_temp.be(:a);
select code as newcode from public.regenerate_invite_code(:'gid') as code \gset
select pg_temp.check(:'newcode' <> :'code', 'new code');
select pg_temp.be(:b);
select pg_temp.fails(format('select public.join_group(%L, %L)', :'code', :'ben'), 'invalid_code', 'old code no longer works');

-- The last person with Barte to leave takes the group with them
select pg_temp.be(:c);
select public.leave_group(:'gid');
select pg_temp.check((select count(*) = 1 from public.groups where id = :'gid'), 'kept while A is still in');
select pg_temp.be(:a);
select public.leave_group(:'gid');
select pg_temp.check((select count(*) = 0 from public.groups where id = :'gid'), 'group deleted');
select pg_temp.check((select count(*) = 0 from public.expenses where group_id = :'gid'), 'expenses deleted');
select pg_temp.check((select count(*) = 0 from public.members where group_id = :'gid'), 'members deleted');

-- The last person with the app leaving deletes the group
select pg_temp.be(:b);
select id as solo from public.create_group('Solo', 'EUR', 0::smallint, 'Ben') as id \gset
select public.leave_group(:'solo');
select pg_temp.check((select count(*) = 0 from public.groups where id = :'solo'), 'empty group removed on leave');
