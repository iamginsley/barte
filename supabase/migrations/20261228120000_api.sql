-- Everything the app can change, called as RPCs. The functions run with the owner's rights, so each
-- one starts by checking who is calling and whether they belong to the group.

-- Creates a group with me as the first member (linked) and the others as plain names.
create function public.create_group(
  p_name text,
  p_currency text,
  p_color smallint,
  p_my_name text,
  p_other_names text[] default '{}'
)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
  v_group uuid;
  v_name text;
  -- The account name wins; the typed name only counts for an account without one yet.
  v_my_name text := coalesce(private.account_name(v_user), private.clean_name(p_my_name));
begin
  insert into public.groups (name, currency, color, created_by)
  values (btrim(p_name), upper(btrim(p_currency)), p_color, v_user)
  returning id into v_group;

  insert into public.members (group_id, name, user_id) values (v_group, v_my_name, v_user);
  perform private.apply_account_name(v_user, v_my_name);

  foreach v_name in array coalesce(p_other_names, '{}') loop
    if char_length(btrim(v_name)) > 0 then
      insert into public.members (group_id, name) values (v_group, private.clean_name(v_name));
    end if;
  end loop;

  return v_group;
end;
$$;

-- Amounts are stored as cents without a currency of their own, so changing a group's currency
-- would only relabel them (€100 becomes £100 for everyone). Once a group has any expense or
-- settlement its currency is fixed, for every member including the creator. Name and color stay
-- editable for everyone.
create function public.update_group(p_group_id uuid, p_name text, p_currency text, p_color smallint)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_currency text := upper(btrim(p_currency));
begin
  perform private.require_group_member(p_group_id, private.user_id());
  if exists (select 1 from public.groups g where g.id = p_group_id and g.currency is distinct from v_currency)
     and exists (select 1 from public.expenses e where e.group_id = p_group_id) then
    perform private.fail('currency_locked');
  end if;
  update public.groups
  set name = btrim(p_name), currency = v_currency, color = p_color
  where id = p_group_id;
end;
$$;

-- Unlinks me from my member; the name and its expenses stay for the others.
-- The last person with the app takes the group with them.
create function public.leave_group(p_group_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
  v_member uuid;
begin
  perform private.require_group_member(p_group_id, v_user);
  select id into v_member from public.members where group_id = p_group_id and user_id = v_user;
  -- Nobody walks away from a debt (or a claim) while others with Barte are still in the group.
  if exists (select 1 from public.members where group_id = p_group_id and user_id is not null and user_id <> v_user)
     and not private.is_settled(p_group_id, v_member) then
    perform private.fail('open_balance');
  end if;
  update public.members set user_id = null where id = v_member;
  if not exists (select 1 from public.members where group_id = p_group_id and user_id is not null) then
    delete from public.groups where id = p_group_id;
  end if;
end;
$$;

-- Closes (p_closed) or reopens a group for everyone in it.
create function public.set_group_closed(p_group_id uuid, p_closed boolean)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
  perform private.require_group_member(p_group_id, private.user_id());
  if p_closed
     and exists (select 1 from public.groups where id = p_group_id and closed_at is null)
     and not private.is_settled(p_group_id) then
    perform private.fail('open_balances');
  end if;
  update public.groups
  set closed_at = case when p_closed then coalesce(closed_at, now()) end
  where id = p_group_id;
end;
$$;

create function public.regenerate_invite_code(p_group_id uuid)
returns text
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_code text;
begin
  perform private.require_group_member(p_group_id, private.user_id());
  update public.groups set invite_code = private.generate_invite_code()
  where id = p_group_id
  returning invite_code into v_code;
  return v_code;
end;
$$;

-- What someone with an invite code sees before joining: the group and who is still unclaimed.
create function public.preview_invite(p_code text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
  v_group public.groups;
begin
  select * into v_group from public.groups where invite_code = upper(btrim(p_code));
  if not found then
    perform private.fail('invalid_code');
  end if;
  return jsonb_build_object(
    'group_id', v_group.id,
    'name', v_group.name,
    'currency', v_group.currency,
    'color', v_group.color,
    'is_member', private.is_group_member(v_group.id, v_user),
    'members', coalesce((
      select jsonb_agg(jsonb_build_object('id', m.id, 'name', m.name, 'is_claimed', m.user_id is not null)
                       order by m.created_at, m.id)
      from public.members m where m.group_id = v_group.id
    ), '[]'::jsonb)
  );
end;
$$;

-- Joins with an invite code, either as an existing unclaimed name (p_member_id) or as a new person
-- (p_name). Joining a group I'm already in just returns it.
-- Taking over a name sets the account and its name in one step, so the history shows one entry:
-- who joined, and which name (with its expenses) they took over.
create function public.join_group(p_code text, p_member_id uuid default null, p_name text default null)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
  v_group uuid;
  v_name text;
begin
  select id into v_group from public.groups where invite_code = upper(btrim(p_code)) for update;
  if not found then
    perform private.fail('invalid_code');
  end if;
  if not private.is_group_member(v_group, v_user) then
    if p_member_id is not null then
      -- Taking over a name someone typed in: its expenses become mine, the name becomes my account name.
      select coalesce(private.account_name(v_user), nullif(btrim(coalesce(p_name, '')), ''), m.name) into v_name
      from public.members m
      where m.id = p_member_id and m.group_id = v_group and m.user_id is null
      for update;
      if v_name is null then
        perform private.fail('member_taken');
      end if;
      v_name := private.clean_name(v_name);
      update public.members set user_id = v_user, name = v_name where id = p_member_id;
      perform private.apply_account_name(v_user, v_name);
    else
      v_name := coalesce(private.account_name(v_user), private.clean_name(p_name));
      insert into public.members (group_id, name, user_id) values (v_group, v_name, v_user);
      perform private.apply_account_name(v_user, v_name);
    end if;
  end if;
  return v_group;
end;
$$;

create function public.add_member(p_group_id uuid, p_name text)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_id uuid;
begin
  perform private.require_group_member(p_group_id, private.user_id());
  insert into public.members (group_id, name) values (p_group_id, private.clean_name(p_name))
  returning id into v_id;
  return v_id;
end;
$$;

-- Only names of people without the app can be changed in a group.
create function public.rename_member(p_member_id uuid, p_name text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_group uuid;
  v_linked boolean;
begin
  select group_id, user_id is not null into v_group, v_linked from public.members where id = p_member_id;
  if v_group is null then
    perform private.fail('member_not_found');
  end if;
  perform private.require_group_member(v_group, private.user_id());
  if v_linked then
    perform private.fail('member_linked');
  end if;
  update public.members set name = private.clean_name(p_name) where id = p_member_id;
end;
$$;

-- Only names that appear in no expense and aren't someone with the app can be removed.
create function public.remove_member(p_member_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
  v_member public.members;
begin
  select * into v_member from public.members where id = p_member_id;
  if not found then
    return;
  end if;
  perform private.require_group_member(v_member.group_id, v_user);
  if v_member.user_id is not null then
    perform private.fail('member_linked');
  end if;
  if exists (
    select 1 from public.expenses e
    where e.group_id = v_member.group_id and (e.payer_id = p_member_id or p_member_id = any (e.participant_ids))
  ) then
    perform private.fail('member_involved');
  end if;
  delete from public.members where id = p_member_id;
end;
$$;

-- Inserts or updates an expense. The id comes from the app so a retry never creates a duplicate.
create function public.save_expense(
  p_id uuid,
  p_group_id uuid,
  p_title text,
  p_amount_cents bigint,
  p_spent_on date,
  p_payer_id uuid,
  p_participant_ids uuid[],
  p_is_settlement boolean default false,
  p_split_kind text default 'equal',
  p_split_values bigint[] default null
)
returns uuid
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
  v_participants uuid[];
  v_kind text := coalesce(p_split_kind, 'equal');
  v_values bigint[];
begin
  perform private.require_group_member(p_group_id, v_user);

  if v_kind = 'equal' then
    select coalesce(array_agg(distinct p), '{}') into v_participants from unnest(p_participant_ids) as p;
    v_values := null;
  elsif v_kind in ('shares', 'exact') then
    -- Values line up with participants, so the order has to stay as sent.
    v_participants := coalesce(p_participant_ids, '{}');
    v_values := p_split_values;
    if v_values is null
       or cardinality(v_values) <> cardinality(v_participants)
       or (select count(distinct p) from unnest(v_participants) as p) <> cardinality(v_participants)
       or exists (select 1 from unnest(v_values) as v where v is null or v <= 0)
       or (v_kind = 'shares' and exists (select 1 from unnest(v_values) as v where v > 100))
       or (v_kind = 'exact' and (select sum(v) from unnest(v_values) as v) <> p_amount_cents) then
      perform private.fail('invalid_split');
    end if;
  else
    perform private.fail('invalid_split');
  end if;

  if cardinality(v_participants) = 0 then
    perform private.fail('no_participants');
  end if;
  if not exists (select 1 from public.members where id = p_payer_id and group_id = p_group_id)
     or exists (
       select 1 from unnest(v_participants) as p
       where not exists (select 1 from public.members m where m.id = p and m.group_id = p_group_id)
     ) then
    perform private.fail('unknown_member');
  end if;
  if p_is_settlement and (v_kind <> 'equal' or cardinality(v_participants) <> 1 or v_participants[1] = p_payer_id) then
    perform private.fail('invalid_settlement');
  end if;
  if exists (select 1 from public.expenses where id = p_id and group_id <> p_group_id) then
    perform private.fail('not_member');
  end if;

  insert into public.expenses (id, group_id, title, amount_cents, spent_on, payer_id, participant_ids, is_settlement, split_kind, split_values, created_by)
  values (p_id, p_group_id, btrim(p_title), p_amount_cents, p_spent_on, p_payer_id, v_participants, p_is_settlement, v_kind, v_values, v_user)
  on conflict (id) do update set
    title = excluded.title,
    amount_cents = excluded.amount_cents,
    spent_on = excluded.spent_on,
    payer_id = excluded.payer_id,
    participant_ids = excluded.participant_ids,
    is_settlement = excluded.is_settlement,
    split_kind = excluded.split_kind,
    split_values = excluded.split_values,
    updated_at = now();
  return p_id;
end;
$$;

create function public.delete_expense(p_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_group uuid;
begin
  select group_id into v_group from public.expenses where id = p_id;
  if v_group is null then
    return;
  end if;
  perform private.require_group_member(v_group, private.user_id());
  delete from public.expenses where id = p_id;
end;
$$;

-- The amount is checked against the balances, so a reminder can't ask for more than is open.
create function public.remind(p_group_id uuid, p_member_id uuid, p_amount_cents integer)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
  v_from uuid;
  v_target public.members;
  v_owed numeric;
  v_owes numeric;
  v_margin integer;
begin
  perform private.require_group_member(p_group_id, v_user);
  select id into v_from from public.members where group_id = p_group_id and user_id = v_user;
  select * into v_target from public.members where id = p_member_id and group_id = p_group_id;
  if v_target.id is null or v_target.id = v_from then
    perform private.fail('not_member');
  end if;
  -- Typed-in names have no phone to remind; the app offers a message to share instead.
  if v_target.user_id is null then
    perform private.fail('no_app');
  end if;

  select balance into v_owed from private.member_balances(p_group_id) where member_id = v_from;
  select -balance, greatest(rounded_shares, 1) into v_owes, v_margin
  from private.member_balances(p_group_id) where member_id = p_member_id;
  if v_owed < 1 or v_owes < v_margin then
    perform private.fail('nothing_owed');
  end if;
  -- The app suggests the transfer from the settle-up plan; it can't exceed what either side has open.
  if p_amount_cents is null or p_amount_cents < 1 or p_amount_cents > least(v_owed, v_owes) + v_margin then
    perform private.fail('invalid_amount');
  end if;

  if exists (
    select 1 from public.reminders
    where from_member = v_from and to_member = p_member_id and created_at > now() - interval '20 hours'
  ) then
    perform private.fail('reminded_recently');
  end if;

  -- Old reminders only served the daily limit.
  delete from public.reminders where created_at < now() - interval '7 days';
  insert into public.reminders (group_id, from_member, to_member, amount_cents)
  values (p_group_id, v_from, p_member_id, p_amount_cents);
end;
$$;

-- Normalizes and validates (IBAN checksum included). Empty details remove the row.
create function public.set_payment_details(p_paypal text, p_iban text, p_account_holder text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
  v_paypal text := nullif(btrim(coalesce(p_paypal, '')), '');
  v_iban text := nullif(upper(regexp_replace(coalesce(p_iban, ''), '[\s-]', '', 'g')), '');
  v_holder text := nullif(btrim(regexp_replace(coalesce(p_account_holder, ''), '\s+', ' ', 'g')), '');
begin
  if v_paypal is not null then
    v_paypal := regexp_replace(v_paypal, '^(https?://)?(www\.)?paypal\.me/', '', 'i');
    v_paypal := split_part(ltrim(v_paypal, '@'), '/', 1);
    if v_paypal !~ '^[A-Za-z0-9]{1,20}$' then
      perform private.fail('invalid_paypal');
    end if;
  end if;
  if v_iban is not null and not private.iban_is_valid(v_iban) then
    perform private.fail('invalid_iban');
  end if;
  if v_iban is null then
    v_holder := null;
  end if;

  if v_paypal is null and v_iban is null then
    delete from public.payment_details where user_id = v_user;
    return;
  end if;

  insert into public.payment_details (user_id, paypal, iban, account_holder)
  values (v_user, v_paypal, v_iban, left(v_holder, 70))
  on conflict (user_id) do update set
    paypal = excluded.paypal,
    iban = excluded.iban,
    account_holder = excluded.account_holder,
    updated_at = now();
end;
$$;

-- A phone can change hands (sign out, other person signs in), so registering moves the token
-- to the caller instead of failing on someone else's row. A malformed language falls back to German
-- rather than losing the token.
create function public.register_device(p_token text, p_environment text, p_language text default null)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  -- "en_GB" and "EN-GB" both become "en-GB": lower-case language, the rest as sent.
  v_language text := replace(btrim(coalesce(p_language, '')), '_', '-');
begin
  if char_length(v_language) > 35 or v_language !~ '^[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8})*$' then
    v_language := 'de';
  else
    v_language := lower(split_part(v_language, '-', 1)) || substr(v_language, char_length(split_part(v_language, '-', 1)) + 1);
  end if;
  insert into public.device_tokens (token, user_id, environment, language)
  values (lower(p_token), private.user_id(), p_environment, v_language)
  on conflict (token) do update
    set user_id = excluded.user_id, environment = excluded.environment, language = excluded.language, updated_at = now();
end;
$$;

-- Before signing out, so the next person on this phone doesn't get the previous one's notifications.
create function public.unregister_device(p_token text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
  delete from public.device_tokens
  where token = lower(p_token) and user_id = private.user_id();
end;
$$;

create function public.send_message(p_id uuid, p_group_id uuid, p_body text, p_expense_id uuid default null)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
  -- Leading and trailing blank lines and spaces go, line breaks inside stay.
  v_body text := regexp_replace(coalesce(p_body, ''), '^[[:space:]]+|[[:space:]]+$', '', 'g');
begin
  perform private.require_group_member(p_group_id, v_user);
  if v_body = '' then
    perform private.fail('empty_message');
  end if;
  if char_length(v_body) > 2000 then
    perform private.fail('message_too_long');
  end if;
  if p_expense_id is not null
     and not exists (select 1 from public.expenses where id = p_expense_id and group_id = p_group_id) then
    perform private.fail('unknown_expense');
  end if;
  insert into public.chat_messages (id, group_id, member_id, author_id, body, expense_id)
  values (
    p_id, p_group_id,
    (select id from public.members where group_id = p_group_id and user_id = v_user),
    v_user, v_body, p_expense_id
  )
  on conflict (id) do nothing;
  -- Writing means having read everything before.
  perform private.touch_chat_read(p_group_id, v_user);
end;
$$;

create function public.delete_message(p_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
begin
  update public.chat_messages
  set body = null, expense_id = null, deleted_at = clock_timestamp()
  where id = p_id and author_id = v_user and deleted_at is null;
  if not found then
    perform private.fail('message_not_found');
  end if;
end;
$$;

create function public.mark_chat_read(p_group_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
begin
  perform private.require_group_member(p_group_id, v_user);
  perform private.touch_chat_read(p_group_id, v_user);
end;
$$;

create function public.set_chat_muted(p_group_id uuid, p_muted boolean)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
begin
  perform private.require_group_member(p_group_id, v_user);
  insert into public.chat_states (group_id, user_id, muted) values (p_group_id, v_user, p_muted)
  on conflict (group_id, user_id) do update set muted = excluded.muted;
end;
$$;

-- Changing the name in "Über Barte": everywhere at once.
create function public.set_my_name(p_name text)
returns text
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
begin
  if nullif(btrim(coalesce(p_name, '')), '') is null then
    perform private.fail('empty_name');
  end if;
  return private.apply_account_name(v_user, p_name);
end;
$$;

-- On every sign-in: returns the account name. Accounts from before names were stored get one from
-- the phone's name (`p_fallback`) or, without that, from their newest group.
create function public.sync_my_name(p_fallback text default null)
returns text
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
  v_name text := private.account_name(v_user);
begin
  if v_name is null then
    v_name := coalesce(
      nullif(btrim(coalesce(p_fallback, '')), ''),
      (select name from public.members where user_id = v_user order by created_at desc limit 1)
    );
  end if;
  return private.apply_account_name(v_user, v_name);
end;
$$;

-- In-app account deletion (App Store Review Guideline 5.1.1(v)). The app revokes the Sign in with
-- Apple link first (apple-revoke function), then calls this.
--
-- Deleting the auth user unlinks the person from every group (members.user_id is set null),
-- so friends keep the shared history with the name. Groups in which nobody else uses the app
-- are deleted first, because nobody could open them afterwards. Sessions, payment details and
-- devices go with the user.
create function public.delete_my_account()
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_user uuid := private.user_id();
begin
  delete from public.groups g
  where exists (select 1 from public.members m where m.group_id = g.id and m.user_id = v_user)
    and not exists (
      select 1 from public.members m where m.group_id = g.id and m.user_id is not null and m.user_id <> v_user
    );

  delete from auth.users where id = v_user;
end;
$$;
