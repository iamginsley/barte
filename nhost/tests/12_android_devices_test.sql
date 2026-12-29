-- Android phones register their FCM token; iPhones keep working exactly as before.
\set a '''aaaaaaaa-0000-0000-0000-000000000121'''
\set b '''bbbbbbbb-0000-0000-0000-000000000122'''
\set fcm '''dQw4w9WgXcQ:APA91bH-Ab_cD.eF0123456789abcdefghijklmnopqrstuvwxyz'''

insert into auth.users (id) values (:a), (:b);

-- Case matters in FCM tokens, so they are stored as sent
select public.register_android_device(pg_temp.s(:a), :fcm, 'en-GB');
select pg_temp.check((select platform = 'android' and language = 'en-GB' and user_id = :a from public.device_tokens where token = :fcm), 'stored as sent');

-- The phone changes hands
select public.register_android_device(pg_temp.s(:b), :fcm, 'nonsense language');
select pg_temp.check((select count(*) = 1 from public.device_tokens where token = :fcm), 'one row per phone');
select pg_temp.check((select user_id = :b and language = 'de' from public.device_tokens where token = :fcm), 'moved to B, unknown language is German');

-- Only the owner removes it, and the iPhone function doesn't touch it
select public.unregister_android_device(pg_temp.s(:a), :fcm);
select public.unregister_device(pg_temp.s(:b), :fcm);
select pg_temp.check((select count(*) = 1 from public.device_tokens where token = :fcm), 'still there');
select public.unregister_android_device(pg_temp.s(:b), :fcm);
select pg_temp.check((select count(*) = 0 from public.device_tokens where token = :fcm), 'gone after signing out');

-- iPhones: the same calls as before, with and without a language, and the same strict check
select public.register_device(pg_temp.s(:a), repeat('AB', 32), 'sandbox');
select public.register_device(pg_temp.s(:a), repeat('cd', 32), 'production', 'de-AT');
select pg_temp.check((select count(*) = 2 from public.device_tokens where user_id = :a and platform = 'ios'), 'iPhones are ios');
select pg_temp.fails(format('select public.register_device(pg_temp.s(%L), %L, ''sandbox'')', :a, :fcm), null, 'an FCM token is no APNs token');
select pg_temp.fails(format('select public.register_android_device(pg_temp.s(%L), ''short'')', :a), null, 'too short');
select pg_temp.fails(format('select public.register_android_device(''{}'', %L)', :fcm), 'not_signed_in', 'needs a user');

-- Devices go with the account
select public.register_android_device(pg_temp.s(:a), :fcm, 'de');
select public.delete_my_account(pg_temp.s(:a));
select pg_temp.check((select count(*) = 0 from public.device_tokens where user_id = :a), 'devices deleted with the account');
