-- New history rows, messages and reminders are handed to the notify function, once it is set up.
\set a '''aaaaaaaa-0000-0000-0000-000000000131'''
\set b '''bbbbbbbb-0000-0000-0000-000000000132'''

insert into auth.users (id) values (:a), (:b);
select pg_temp.check((select count(*) = 0 from net.sent), 'nothing is sent before the vault has the address and secret');
insert into vault.decrypted_secrets values ('barte_notify_url', 'https://example.test/notify'), ('barte_webhook_secret', 's3cret');

select pg_temp.be(:a);
select public.create_group('WG', 'EUR', 0::smallint, 'Anna', array['Ben']) as gid \gset
select id as anna from public.members where group_id = :'gid' and name = 'Anna' \gset
select id as ben from public.members where group_id = :'gid' and name = 'Ben' \gset
select invite_code as code from public.groups where id = :'gid' \gset
select pg_temp.be(:b);
select public.join_group(:'code', :'ben');
select pg_temp.be(:a);
select public.save_expense(gen_random_uuid(), :'gid', 'Pizza', 3000, '2026-11-08', :'anna', array[:'anna', :'ben']::uuid[]);
select public.send_message(gen_random_uuid(), :'gid', 'Hallo');
select public.remind(:'gid', :'ben', 1500);

select pg_temp.check((select array_agg(body ->> 'table' order by id) = array['group_events', 'group_events', 'chat_messages', 'reminders'] from net.sent),
  'one request per event, in order');
select pg_temp.check((select bool_and(url = 'https://example.test/notify' and headers ->> 'x-webhook-secret' = 's3cret') from net.sent), 'address and secret from the vault');
select pg_temp.check((select body #>> '{record,kind}' = 'expense_added' and (body #>> '{record,new,amount_cents}')::int = 3000
  from net.sent order by id offset 1 limit 1), 'the row comes along');

-- Deleting a message is an update, not a new one
select id as mid from public.chat_messages where group_id = :'gid' \gset
select public.delete_message(:'mid');
select pg_temp.check((select count(*) = 4 from net.sent), 'deleting a message sends nothing');

-- A broken sender never blocks the change itself
alter function net.http_post rename to http_post_gone;
select public.save_expense(gen_random_uuid(), :'gid', 'Taxi', 1000, '2026-11-08', :'anna', array[:'ben']::uuid[]);
select pg_temp.check((select count(*) = 1 from public.expenses where group_id = :'gid' and title = 'Taxi'), 'saved although the push failed');
alter function net.http_post_gone rename to http_post;
delete from vault.decrypted_secrets;
