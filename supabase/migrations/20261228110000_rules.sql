-- Helpers shared by the API functions, the balances, and the triggers that write the history.

-- The app shows its own text for each hint (BarteError in Backend.swift).
create function private.fail(p_hint text)
returns void
language plpgsql
set search_path = ''
as $$
begin
  raise exception '%', p_hint using errcode = 'P0001', hint = p_hint;
end;
$$;

-- The signed-in person; fails without one.
create function private.user_id()
returns uuid
language plpgsql
stable
set search_path = ''
as $$
begin
  if auth.uid() is null then
    perform private.fail('not_signed_in');
  end if;
  return auth.uid();
end;
$$;


create function private.is_group_member(p_group_id uuid, p_user uuid)
returns boolean
language sql
stable
set search_path = ''
as $$
  select exists (
    select 1 from public.members m
    where m.group_id = p_group_id and m.user_id = p_user
  );
$$;

create function private.require_group_member(p_group_id uuid, p_user uuid)
returns void
language plpgsql
stable
set search_path = ''
as $$
begin
  if not private.is_group_member(p_group_id, p_user) then
    perform private.fail('not_member');
  end if;
end;
$$;

create function private.clean_name(p_name text)
returns text
language plpgsql
immutable
set search_path = ''
as $$
declare
  v text := btrim(coalesce(p_name, ''));
begin
  if char_length(v) = 0 then
    perform private.fail('empty_name');
  end if;
  return left(v, 40);
end;
$$;

create function private.iban_is_valid(p_iban text)
returns boolean
language plpgsql
immutable
set search_path = ''
as $$
declare
  v_rearranged text;
  v_char text;
  v_remainder int := 0;
begin
  if p_iban is null or p_iban !~ '^[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}$' then
    return false;
  end if;
  v_rearranged := substr(p_iban, 5) || substr(p_iban, 1, 4);
  for i in 1..char_length(v_rearranged) loop
    v_char := substr(v_rearranged, i, 1);
    if v_char ~ '[0-9]' then
      v_remainder := (v_remainder * 10 + v_char::int) % 97;
    else
      v_remainder := (v_remainder * 100 + ascii(v_char) - 55) % 97;
    end if;
  end loop;
  return v_remainder = 1;
end;
$$;

-- The account name, or null before the person ever gave one.
create function private.account_name(p_user uuid)
returns text
language sql
stable
set search_path = ''
as $$
  select name from public.profiles where user_id = p_user;
$$;

-- Sets the account name (when given) and puts it on every member row of this person.
create function private.apply_account_name(p_user uuid, p_name text)
returns text
language plpgsql
volatile
set search_path = ''
as $$
declare
  v_name text := private.account_name(p_user);
begin
  if nullif(btrim(coalesce(p_name, '')), '') is not null then
    v_name := private.clean_name(p_name);
    insert into public.profiles (user_id, name) values (p_user, v_name)
    on conflict (user_id) do update set name = excluded.name, updated_at = now()
    where public.profiles.name is distinct from excluded.name;
  end if;
  if v_name is not null then
    update public.members set name = v_name where user_id = p_user and name is distinct from v_name;
  end if;
  return v_name;
end;
$$;

create function private.touch_chat_read(p_group_id uuid, p_user uuid)
returns void
language sql
volatile
set search_path = ''
as $$
  insert into public.chat_states (group_id, user_id, read_at) values (p_group_id, p_user, clock_timestamp())
  on conflict (group_id, user_id) do update set read_at = greatest(public.chat_states.read_at, excluded.read_at);
$$;

-- Each member's balance in exact cents (paid minus their share, without rounding) and how many of
-- their shares the app rounds to whole cents. The app's balance (Ledger.swift) differs from the
-- exact one by less than one cent per rounded share, so a member counts as settled when the exact
-- balance is within that margin. Fixed amounts ('exact') are never rounded.
create function private.member_balances(p_group_id uuid)
returns table (member_id uuid, balance numeric, rounded_shares integer)
language sql
stable
set search_path = ''
as $$
  with e as (
    select * from public.expenses where group_id = p_group_id
  ), shares as (
    select p.member_id,
      case e.split_kind
        when 'exact' then e.split_values[p.ord]::numeric
        when 'shares' then e.amount_cents::numeric * e.split_values[p.ord]
          / (select sum(v) from unnest(e.split_values) as v)
        else e.amount_cents::numeric / cardinality(e.participant_ids)
      end as share,
      e.split_kind <> 'exact' as rounded
    from e, unnest(e.participant_ids) with ordinality as p(member_id, ord)
  )
  select m.id,
    coalesce((select sum(e.amount_cents) from e where e.payer_id = m.id), 0)
      - coalesce((select sum(s.share) from shares s where s.member_id = m.id), 0),
    (select count(*) from shares s where s.member_id = m.id and s.rounded)::integer
  from public.members m
  where m.group_id = p_group_id;
$$;

-- Whether one member, or without p_member_id everyone in the group, has nothing open.
create function private.is_settled(p_group_id uuid, p_member_id uuid default null)
returns boolean
language sql
stable
set search_path = ''
as $$
  select not exists (
    select 1 from private.member_balances(p_group_id) b
    where (p_member_id is null or b.member_id = p_member_id)
      and abs(b.balance) >= greatest(b.rounded_shares, 1)
  );
$$;

-- History -------------------------------------------------------------------

create function private.log_group_event(p_group_id uuid, p_kind text, p_subject uuid, p_old jsonb, p_new jsonb)
returns void
language plpgsql
volatile
set search_path = ''
as $$
declare
  v_actor uuid := auth.uid();
begin
  -- The group is being deleted (cascade): its history goes with it.
  if not exists (select 1 from public.groups where id = p_group_id) then
    return;
  end if;
  insert into public.group_events (group_id, kind, actor_id, actor_name, subject_id, old, new)
  values (
    p_group_id, p_kind, v_actor,
    (select name from public.members where group_id = p_group_id and user_id = v_actor),
    p_subject, p_old, p_new
  );
end;
$$;

-- The parts of an expense that the history shows and compares.
create function private.expense_snapshot(e public.expenses)
returns jsonb
language sql
immutable
set search_path = ''
as $$
  select jsonb_build_object(
    'title', e.title,
    'amount_cents', e.amount_cents,
    'spent_on', e.spent_on,
    'payer_id', e.payer_id,
    'participant_ids', to_jsonb(e.participant_ids),
    'is_settlement', e.is_settlement,
    'split_kind', e.split_kind,
    'split_values', to_jsonb(e.split_values)
  );
$$;

create function private.audit_expense()
returns trigger
language plpgsql
set search_path = ''
as $$
declare
  v_prefix text := case when coalesce(new.is_settlement, old.is_settlement) then 'settlement' else 'expense' end;
begin
  if tg_op = 'INSERT' then
    perform private.log_group_event(new.group_id, v_prefix || '_added', new.id, null, private.expense_snapshot(new));
  elsif tg_op = 'DELETE' then
    perform private.log_group_event(old.group_id, v_prefix || '_deleted', old.id, private.expense_snapshot(old), null);
  elsif private.expense_snapshot(old) is distinct from private.expense_snapshot(new) then
    -- Unchanged saves and bookkeeping (created_by after an account deletion) leave no trace.
    perform private.log_group_event(new.group_id, 'expense_changed', new.id, private.expense_snapshot(old), private.expense_snapshot(new));
  end if;
  return null;
end;
$$;

create function private.audit_group()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if (old.name, old.currency) is distinct from (new.name, new.currency) then
    perform private.log_group_event(new.id, 'group_updated', new.id,
      jsonb_build_object('name', old.name, 'currency', old.currency),
      jsonb_build_object('name', new.name, 'currency', new.currency));
  end if;
  if old.closed_at is null and new.closed_at is not null then
    perform private.log_group_event(new.id, 'group_closed', new.id, null, null);
  elsif old.closed_at is not null and new.closed_at is null then
    perform private.log_group_event(new.id, 'group_reopened', new.id, null, null);
  end if;
  return null;
end;
$$;

create function private.audit_member()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if tg_op = 'INSERT' then
    -- The names a group starts with belong to its creation, not to its history.
    if exists (select 1 from public.groups where id = new.group_id and created_at < now()) then
      perform private.log_group_event(new.group_id,
        case when new.user_id is null then 'member_added' else 'member_joined' end,
        new.id, null, jsonb_build_object('name', new.name));
    end if;
  elsif tg_op = 'DELETE' then
    perform private.log_group_event(old.group_id, 'member_removed', old.id, jsonb_build_object('name', old.name), null);
  elsif old.user_id is null and new.user_id is not null then
    -- Took over a typed-in name: old has the name as it was, new the account name.
    perform private.log_group_event(new.group_id, 'member_joined', new.id,
      jsonb_build_object('name', old.name), jsonb_build_object('name', new.name));
  elsif old.user_id is not null and new.user_id is null then
    perform private.log_group_event(new.group_id, 'member_left', new.id, jsonb_build_object('name', old.name), null);
  elsif old.name is distinct from new.name then
    perform private.log_group_event(new.group_id, 'member_renamed', new.id,
      jsonb_build_object('name', old.name), jsonb_build_object('name', new.name));
  end if;
  return null;
end;
$$;

create function private.protect_group_events()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  if tg_op = 'DELETE' and not exists (select 1 from public.groups where id = old.group_id) then
    return old;
  end if;
  raise exception 'group_events are append-only' using errcode = '42501';
end;
$$;

-- An expense added, edited or deleted in a closed group (e.g. from a phone that hadn't caught up yet)
-- means the group isn't done after all.
create function private.reopen_group_on_expense()
returns trigger
language plpgsql
set search_path = ''
as $$
begin
  update public.groups
  set closed_at = null
  where id = coalesce(new.group_id, old.group_id) and closed_at is not null;
  return null;
end;
$$;

create trigger expenses_audit
after insert or update or delete on public.expenses
for each row execute function private.audit_expense();

create trigger groups_audit
after update on public.groups
for each row execute function private.audit_group();

create trigger members_audit
after insert or update or delete on public.members
for each row execute function private.audit_member();

create trigger group_events_append_only
before update or delete on public.group_events
for each row execute function private.protect_group_events();

create trigger expenses_reopen_group
after insert or update or delete on public.expenses
for each row execute function private.reopen_group_on_expense();
