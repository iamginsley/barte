-- Android phones get their pushes through Firebase Cloud Messaging. FCM tokens are longer than
-- APNs tokens and case-sensitive, so Android registers with functions of its own. register_device
-- and unregister_device stay exactly as they are for the iPhone app.

alter table public.device_tokens
  add column platform text not null default 'ios' check (platform in ('ios', 'android'));

-- The check from the first migration only knows APNs tokens.
alter table public.device_tokens drop constraint device_tokens_token_check;
alter table public.device_tokens add constraint device_tokens_token_check check (
  case platform
    when 'ios' then token ~ '^[0-9a-f]{64,200}$'
    else token ~ '^[A-Za-z0-9_:.-]+$' and char_length(token) between 32 and 4096
  end
);

-- Registering moves the token to the caller, because a phone can change hands. FCM knows no sandbox,
-- so the environment is always 'production'. A malformed language falls back to German rather than
-- losing the token.
create function public.register_android_device(hasura_session json, p_token text, p_language text default null)
returns setof public.api_results
language plpgsql
volatile
set search_path = ''
as $$
declare
  v_language text := coalesce(p_language, '');
begin
  if v_language !~ '^[a-z]{2,3}(-[A-Za-z0-9]{1,8})*$' or char_length(v_language) > 35 then
    v_language := 'de';
  end if;
  insert into public.device_tokens (token, user_id, environment, language, platform)
  values (p_token, public.session_user_id(hasura_session), 'production', v_language, 'android')
  on conflict (token) do update
    set user_id = excluded.user_id, language = excluded.language, platform = excluded.platform, updated_at = now();
end;
$$;

-- Before signing out, so the next person on this phone doesn't get the previous one's notifications.
create function public.unregister_android_device(hasura_session json, p_token text)
returns setof public.api_results
language plpgsql
volatile
set search_path = ''
as $$
begin
  delete from public.device_tokens
  where token = p_token and platform = 'android' and user_id = public.session_user_id(hasura_session);
end;
$$;
