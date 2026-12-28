-- Push notifications start here, not in the app, so a change can't avoid telling the others: each new
-- history row, chat message and reminder is handed to the notify Edge Function.
--
-- Where that function is and the secret it expects are read from the Vault. They are set once per
-- project (see README) and never in the repo. Until then nothing is sent and everything else works.

create extension if not exists pg_net;

create function private.notify_push()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_url text;
  v_secret text;
begin
  select decrypted_secret into v_url from vault.decrypted_secrets where name = 'barte_notify_url';
  select decrypted_secret into v_secret from vault.decrypted_secrets where name = 'barte_webhook_secret';
  if v_url is null or v_secret is null then
    return null;
  end if;
  -- pg_net sends after the transaction commits, so an undone change sends nothing.
  perform net.http_post(
    url := v_url,
    headers := jsonb_build_object('Content-Type', 'application/json', 'x-webhook-secret', v_secret),
    body := jsonb_build_object('table', tg_table_name, 'record', to_jsonb(new)),
    timeout_milliseconds := 30000
  );
  return null;
exception when others then
  -- A missing push never undoes a change.
  raise warning 'notify_push: %', sqlerrm;
  return null;
end;
$$;

revoke execute on function private.notify_push() from public;

create trigger group_events_notify after insert on public.group_events
for each row execute function private.notify_push();
create trigger chat_messages_notify after insert on public.chat_messages
for each row execute function private.notify_push();
create trigger reminders_notify after insert on public.reminders
for each row execute function private.notify_push();
