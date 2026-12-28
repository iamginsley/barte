-- Barte: groups, their members and expenses, history, chat, payment details and push devices.
--
-- Members are names. A member can be linked to a signed-in person (user_id), which is how that
-- person sees the group and which member is "me" for them. Friends without the app stay plain names.
--
-- The app reads through Row Level Security (see the access migration) and writes only through the
-- functions in the api migration, which check membership themselves. Nobody writes tables directly.
--
-- Supabase serves everything in `public` over HTTP, so helpers live in `private`, which it doesn't.

create schema private;

-- Eight characters without look-alikes (0/O, 1/I/L), so codes can also be typed in by hand.
create function private.generate_invite_code()
returns text
language sql
volatile
set search_path = ''
as $$
  select string_agg(substr('ABCDEFGHJKMNPQRSTUVWXYZ23456789', (floor(random() * 31) + 1)::int, 1), '')
  from generate_series(1, 8);
$$;

-- One name per person, the same in every group.
create table public.profiles (
  user_id uuid primary key references auth.users (id) on delete cascade,
  name text not null check (char_length(btrim(name)) between 1 and 40),
  updated_at timestamptz not null default now()
);

create table public.groups (
  id uuid primary key default gen_random_uuid(),
  name text not null check (char_length(btrim(name)) between 1 and 60),
  currency text not null default 'EUR' check (currency ~ '^[A-Z]{3}$'),
  -- Index into the app's card colors; the app keeps the order stable.
  color smallint not null default 0 check (color between 0 and 31),
  invite_code text not null unique default private.generate_invite_code(),
  created_by uuid references auth.users (id) on delete set null,
  created_at timestamptz not null default now(),
  -- Put away once everyone is square; it stays readable, and any new or changed expense reopens it.
  closed_at timestamptz
);

create table public.members (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.groups (id) on delete cascade,
  name text not null check (char_length(btrim(name)) between 1 and 40),
  -- Deleting an account turns the person back into a plain name; their history stays.
  user_id uuid references auth.users (id) on delete set null,
  created_at timestamptz not null default clock_timestamp(),
  unique (group_id, user_id)
);

create index members_group_idx on public.members (group_id);
create index members_user_idx on public.members (user_id) where user_id is not null;

create table public.expenses (
  id uuid primary key,
  group_id uuid not null references public.groups (id) on delete cascade,
  title text not null check (char_length(btrim(title)) between 1 and 80),
  amount_cents bigint not null check (amount_cents > 0 and amount_cents < 100000000000),
  -- Wall-clock day on the phone that entered it; "today" comes from the device.
  spent_on date not null,
  payer_id uuid not null references public.members (id),
  participant_ids uuid[] not null check (cardinality(participant_ids) between 1 and 100),
  is_settlement boolean not null default false,
  -- Unequal splits: by shares (a couple counts twice) or with a fixed amount per person.
  -- split_values lines up with participant_ids: weights for 'shares', cents for 'exact'.
  -- The app computes the actual shares (Ledger.swift), so every device agrees.
  split_kind text not null default 'equal' check (split_kind in ('equal', 'shares', 'exact')),
  split_values bigint[],
  created_by uuid references auth.users (id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint expenses_split_values_match check (
    case split_kind
      when 'equal' then split_values is null
      else split_values is not null and cardinality(split_values) = cardinality(participant_ids)
    end
  )
);

create index expenses_group_idx on public.expenses (group_id, spent_on desc);

-- History of everything that changes money or names in a group, so nobody can quietly edit or
-- delete an expense. Rows are written by triggers inside the same transaction as the change, so
-- no client can skip them, and they can never be edited or deleted, except together with their group.
create table public.group_events (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.groups (id) on delete cascade,
  -- expense_added, expense_changed, expense_deleted, settlement_added, settlement_deleted,
  -- group_updated, group_closed, group_reopened,
  -- member_added, member_joined, member_left, member_renamed, member_removed
  kind text not null,
  -- Who did it, and their name in the group at that moment (it survives renames and leaving).
  actor_id uuid,
  actor_name text,
  -- The expense or member the event is about. No foreign key: the history outlives deletions.
  subject_id uuid,
  -- The row before and after, as JSON. Null for additions (old) and deletions (new).
  old jsonb,
  new jsonb,
  created_at timestamptz not null default clock_timestamp()
);

create index group_events_group_idx on public.group_events (group_id, created_at desc);
create index group_events_subject_idx on public.group_events (subject_id, created_at desc);

-- A chat per group. Messages can't be edited; their author can delete them, which keeps a
-- placeholder. Deleting an account deletes that person's messages.
create table public.chat_messages (
  -- Chosen by the app, so a retry after a lost connection doesn't send the message twice.
  id uuid primary key,
  group_id uuid not null references public.groups (id) on delete cascade,
  -- The author's member row, for the name; stays when they leave the group.
  member_id uuid references public.members (id) on delete set null,
  author_id uuid not null references auth.users (id) on delete cascade,
  -- Null once deleted.
  body text,
  -- The expense the message is about, if any.
  expense_id uuid references public.expenses (id) on delete set null,
  created_at timestamptz not null default clock_timestamp(),
  deleted_at timestamptz,
  constraint chat_messages_body check (
    case when deleted_at is null then char_length(body) between 1 and 2000 else body is null end
  )
);

create index chat_messages_group_idx on public.chat_messages (group_id, created_at desc);

-- How far each person has read a group's chat, and whether they muted it.
create table public.chat_states (
  group_id uuid not null references public.groups (id) on delete cascade,
  user_id uuid not null references auth.users (id) on delete cascade,
  read_at timestamptz not null default '-infinity',
  muted boolean not null default false,
  primary key (group_id, user_id)
);

-- Whoever is owed money can nudge someone who owes them, at most once a day per person. The push
-- goes only to that person and stays out of the history and chat, so nobody is shown up.
create table public.reminders (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.groups (id) on delete cascade,
  from_member uuid not null references public.members (id) on delete cascade,
  to_member uuid not null references public.members (id) on delete cascade,
  amount_cents integer not null check (amount_cents > 0),
  created_at timestamptz not null default now()
);

create index reminders_recent on public.reminders (from_member, to_member, created_at desc);

-- How someone wants to be paid back (PayPal.me name, IBAN and account holder). One row per person,
-- visible to the people they share a group with.
create table public.payment_details (
  user_id uuid primary key references auth.users (id) on delete cascade,
  paypal text check (paypal ~ '^[A-Za-z0-9]{1,20}$'),
  iban text check (iban ~ '^[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}$'),
  account_holder text check (char_length(account_holder) between 1 and 70),
  updated_at timestamptz not null default now()
);

-- Push notifications: one row per device. Only the notify function reads these.
create table public.device_tokens (
  token text primary key check (token ~ '^[0-9a-f]{64,200}$'),
  user_id uuid not null references auth.users (id) on delete cascade,
  environment text not null check (environment in ('sandbox', 'production')),
  -- The language the app shows plus the phone's region as a BCP 47 tag, e.g. "en-GB". Pushes are
  -- written on the server, and the region picks the money format.
  language text not null default 'de'
    check (char_length(language) <= 35 and language ~ '^[a-z]{2,3}(-[A-Za-z0-9]{1,8})*$'),
  updated_at timestamptz not null default now()
);

create index device_tokens_user_id_idx on public.device_tokens (user_id);
