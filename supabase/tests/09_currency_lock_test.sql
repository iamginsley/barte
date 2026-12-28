-- The currency of a group is fixed once it has an expense or settlement; name and color are not.
\set a '''aaaaaaaa-0000-0000-0000-000000000091'''
\set b '''bbbbbbbb-0000-0000-0000-000000000092'''

insert into auth.users (id) values (:a), (:b);

select pg_temp.be(:a);
select id as gid from public.create_group('Urlaub', 'EUR', 0::smallint, 'Anna', array['Ben']) as id \gset
select invite_code as code from public.groups where id = :'gid' \gset
select id as anna from public.members where group_id = :'gid' and name = 'Anna' \gset
select id as ben from public.members where group_id = :'gid' and name = 'Ben' \gset
select pg_temp.be(:b);
select public.join_group(:'code', :'ben');

-- Without expenses anyone can change the currency
select public.update_group(:'gid', 'Urlaub', 'gbp', 0::smallint);
select pg_temp.check((select currency = 'GBP' from public.groups where id = :'gid'), 'currency changes without expenses');
select pg_temp.be(:a);
select public.update_group(:'gid', 'Urlaub', 'EUR', 0::smallint);

-- With an expense nobody can, not even the creator
select id as eid from public.save_expense(gen_random_uuid(), :'gid', 'Fähre', 4000, '2026-11-08', :'anna', array[:'anna', :'ben']::uuid[]) as id \gset
select pg_temp.fails(format('select public.update_group(%L, %L, %L, 0::smallint)', :'gid', 'Urlaub', 'GBP'), 'currency_locked', 'creator cannot change the currency');
select pg_temp.be(:b);
select pg_temp.fails(format('select public.update_group(%L, %L, %L, 0::smallint)', :'gid', 'Urlaub', 'USD'), 'currency_locked', 'member cannot change the currency');
select pg_temp.check((select currency = 'EUR' from public.groups where id = :'gid'), 'currency unchanged');

-- Name and color stay editable for everyone; the same currency in other spelling is no change
select public.update_group(:'gid', ' Sommer ', ' eur ', 3::smallint);
select pg_temp.check((select name = 'Sommer' and color = 3 and currency = 'EUR' from public.groups where id = :'gid'), 'non-creator renames and recolors');

-- Settlements count as well
select pg_temp.be(:a);
select public.delete_expense(:'eid');
select pg_temp.be(:b);
select public.save_expense(gen_random_uuid(), :'gid', 'Ausgleich', 2000, '2026-11-08', :'ben', array[:'anna']::uuid[], true);
select pg_temp.be(:a);
select pg_temp.fails(format('select public.update_group(%L, %L, %L, 0::smallint)', :'gid', 'Sommer', 'GBP'), 'currency_locked', 'a settlement locks the currency');

-- Outsiders still get not_member first
select pg_temp.be(gen_random_uuid());
select pg_temp.fails(format('select public.update_group(%L, %L, %L, 0::smallint)', :'gid', 'X', 'GBP'), 'not_member', 'outsider');
