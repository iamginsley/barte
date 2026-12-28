-- Who can read what. Members read everything in their groups; nobody writes tables directly.

-- Security definer, so the policies on members don't recurse into themselves.
create function private.my_group_ids()
returns setof uuid
language sql
stable
security definer
set search_path = ''
as $$
  select group_id from public.members where user_id = (select auth.uid());
$$;

-- Everyone I share a group with, and me.
create function private.my_contact_ids()
returns setof uuid
language sql
stable
security definer
set search_path = ''
as $$
  select (select auth.uid())
  union
  select user_id from public.members
  where user_id is not null and group_id in (select private.my_group_ids());
$$;

alter table public.profiles enable row level security;
alter table public.groups enable row level security;
alter table public.members enable row level security;
alter table public.expenses enable row level security;
alter table public.group_events enable row level security;
alter table public.chat_messages enable row level security;
alter table public.chat_states enable row level security;
alter table public.reminders enable row level security;
alter table public.payment_details enable row level security;
alter table public.device_tokens enable row level security;

-- `in (select …)` runs the function once per query instead of once per row.
create policy "members read their groups" on public.groups
  for select to authenticated using (id in (select private.my_group_ids()));
create policy "members see each other" on public.members
  for select to authenticated using (group_id in (select private.my_group_ids()));
create policy "members read expenses" on public.expenses
  for select to authenticated using (group_id in (select private.my_group_ids()));
create policy "members read the history" on public.group_events
  for select to authenticated using (group_id in (select private.my_group_ids()));
create policy "members read the chat" on public.chat_messages
  for select to authenticated using (group_id in (select private.my_group_ids()));
create policy "own read state" on public.chat_states
  for select to authenticated using (user_id = (select auth.uid()));
create policy "payment details of people in shared groups" on public.payment_details
  for select to authenticated using (user_id in (select private.my_contact_ids()));
-- profiles, reminders and device_tokens have no policy: only functions and the server read them.

-- Reading ---------------------------------------------------------------------

-- All my groups with everything the app shows, newest first. One JSON document rather than a
-- nested table query, because the API cuts tables off at 1000 rows and a balance over only some
-- of the expenses would be wrong without anyone noticing. Runs with the caller's rights (RLS).
create function public.my_groups()
returns jsonb
language sql
stable
security invoker
set search_path = ''
as $$
  select coalesce(jsonb_agg(jsonb_build_object(
    'id', g.id,
    'name', g.name,
    'currency', g.currency,
    'color', g.color,
    'invite_code', g.invite_code,
    'created_by', g.created_by,
    'created_at', g.created_at,
    'closed_at', g.closed_at,
    'members', (
      select coalesce(jsonb_agg(jsonb_build_object(
        'id', m.id, 'name', m.name, 'user_id', m.user_id, 'created_at', m.created_at
      ) order by m.created_at, m.id), '[]'::jsonb)
      from public.members m where m.group_id = g.id
    ),
    'expenses', (
      select coalesce(jsonb_agg(jsonb_build_object(
        'id', e.id, 'title', e.title, 'amount_cents', e.amount_cents, 'spent_on', e.spent_on,
        'payer_id', e.payer_id, 'participant_ids', e.participant_ids, 'is_settlement', e.is_settlement,
        'split_kind', e.split_kind, 'split_values', e.split_values, 'created_at', e.created_at
      )), '[]'::jsonb)
      from public.expenses e where e.group_id = g.id
    ),
    -- The app marks these as edited.
    'edited_expense_ids', (
      select coalesce(jsonb_agg(distinct v.subject_id), '[]'::jsonb)
      from public.group_events v where v.group_id = g.id and v.kind = 'expense_changed'
    ),
    -- Messages from others I haven't seen yet.
    'unread_messages', (
      select count(*) from public.chat_messages c
      where c.group_id = g.id and c.deleted_at is null and c.author_id <> (select auth.uid())
        and c.created_at > coalesce((
          select s.read_at from public.chat_states s where s.group_id = g.id and s.user_id = (select auth.uid())
        ), '-infinity')
    ),
    'chat_muted', coalesce((
      select s.muted from public.chat_states s where s.group_id = g.id and s.user_id = (select auth.uid())
    ), false)
  ) order by g.created_at desc), '[]'::jsonb)
  from public.groups g
  where g.id in (select private.my_group_ids());
$$;

-- Grants ----------------------------------------------------------------------

-- Supabase grants access to everything in `public` by default. Take that back and allow exactly
-- what the app needs. A new table or function needs its own grant (supabase/tests checks this).
revoke all on all tables in schema public from public, anon, authenticated;
grant select on
  public.groups, public.members, public.expenses, public.group_events,
  public.chat_messages, public.chat_states, public.payment_details
to authenticated;

revoke execute on all functions in schema public from public, anon;
grant execute on all functions in schema public to authenticated;

revoke all on schema private from public;
revoke execute on all functions in schema private from public;
grant usage on schema private to authenticated;
grant execute on function private.my_group_ids(), private.my_contact_ids() to authenticated;

-- The notify function reads with the service role and forgets devices that are gone.
grant select on public.groups, public.members, public.expenses, public.chat_states, public.device_tokens to service_role;
grant delete on public.device_tokens to service_role;

-- Live updates ------------------------------------------------------------------

-- Every change to an expense or member also adds a history row, so members and expenses themselves
-- don't need to be published. Realtime applies the policies above to each subscriber.
alter publication supabase_realtime add table
  public.groups, public.group_events, public.chat_messages, public.chat_states, public.payment_details;
