-- Calendar Widget: initial schema, in its own `calendar` schema.
-- It shares a Supabase project (and auth.users) with other apps, so it
-- never touches the public schema and adds no trigger on auth.users.
-- Tables: profiles, connections, shares, events, birthdays.
-- Owners write their own rows. Other users never read events/birthdays
-- directly; they go through get_shared_events / get_shared_birthdays,
-- which check an accepted connection plus a matching share and mask
-- details for busy/free shares.

create schema if not exists calendar;

-- ---------- profiles ----------
create table calendar.profiles (
  id uuid primary key references auth.users (id) on delete cascade,
  display_name text not null default '' check (char_length(display_name) <= 80),
  created_at timestamptz not null default now()
);

-- The app calls calendar.ensure_profile() after every sign-in.
-- A profile row is what makes a user a calendar user.

-- ---------- connections ----------
create type calendar.connection_status as enum ('pending', 'accepted');

create table calendar.connections (
  id uuid primary key default gen_random_uuid(),
  requester_id uuid not null references calendar.profiles (id) on delete cascade,
  addressee_id uuid not null references calendar.profiles (id) on delete cascade,
  status calendar.connection_status not null default 'pending',
  created_at timestamptz not null default now(),
  accepted_at timestamptz,
  check (requester_id <> addressee_id)
);

-- one connection per pair, whichever direction
create unique index connections_pair_idx on calendar.connections
  (least(requester_id, addressee_id), greatest(requester_id, addressee_id));
create index connections_addressee_idx on calendar.connections (addressee_id);

create or replace function calendar.is_connected(a uuid, b uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1 from calendar.connections c
    where c.status = 'accepted'
      and ((c.requester_id = a and c.addressee_id = b)
        or (c.requester_id = b and c.addressee_id = a))
  );
$$;

-- ---------- shares ----------
create type calendar.share_kind as enum ('events', 'birthdays');
create type calendar.share_detail as enum ('full', 'busy');

create table calendar.shares (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references calendar.profiles (id) on delete cascade,
  viewer_id uuid not null references calendar.profiles (id) on delete cascade,
  kind calendar.share_kind not null,
  -- null = all calendars; otherwise the app's id for one source calendar
  calendar_key text,
  detail calendar.share_detail not null default 'full',
  created_at timestamptz not null default now(),
  check (owner_id <> viewer_id)
);

create unique index shares_unique_idx on calendar.shares
  (owner_id, viewer_id, kind, coalesce(calendar_key, ''));
create index shares_viewer_idx on calendar.shares (viewer_id);

-- ---------- events (copies of the owner's shared calendar events) ----------
create table calendar.events (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references calendar.profiles (id) on delete cascade,
  calendar_key text not null,
  calendar_name text not null default '',
  external_id text not null,  -- id on the phone calendar, for upserts
  title text not null default '',
  location text,
  starts_at timestamptz not null,
  ends_at timestamptz not null,
  all_day boolean not null default false,
  updated_at timestamptz not null default now(),
  check (ends_at >= starts_at),
  unique (owner_id, calendar_key, external_id)
);

create index events_owner_start_idx on calendar.events (owner_id, starts_at);

-- ---------- birthdays ----------
create table calendar.birthdays (
  id uuid primary key default gen_random_uuid(),
  owner_id uuid not null references calendar.profiles (id) on delete cascade,
  name text not null check (char_length(name) between 1 and 120),
  month smallint not null check (month between 1 and 12),
  day smallint not null check (day between 1 and 31),
  birth_year smallint check (birth_year between 1900 and 2100),
  updated_at timestamptz not null default now()
);

create index birthdays_owner_idx on calendar.birthdays (owner_id);

-- ---------- row level security ----------
alter table calendar.profiles    enable row level security;
alter table calendar.connections enable row level security;
alter table calendar.shares      enable row level security;
alter table calendar.events      enable row level security;
alter table calendar.birthdays   enable row level security;

-- profiles: yourself and accepted connections
create policy "profiles: read self or connected" on calendar.profiles
  for select to authenticated
  using (id = (select auth.uid()) or calendar.is_connected(id, (select auth.uid())));
create policy "profiles: update self" on calendar.profiles
  for update to authenticated
  using (id = (select auth.uid())) with check (id = (select auth.uid()));

-- connections: both parties read and remove. Requests and accepts go
-- through request_connection() and accept_connection() below.
create policy "connections: read own" on calendar.connections
  for select to authenticated
  using ((select auth.uid()) in (requester_id, addressee_id));
create policy "connections: either removes" on calendar.connections
  for delete to authenticated
  using ((select auth.uid()) in (requester_id, addressee_id));

-- shares: owner manages; viewer can see what is shared with them
create policy "shares: read" on calendar.shares
  for select to authenticated
  using ((select auth.uid()) in (owner_id, viewer_id));
create policy "shares: owner inserts" on calendar.shares
  for insert to authenticated
  with check (owner_id = (select auth.uid()) and calendar.is_connected(owner_id, viewer_id));
create policy "shares: owner updates" on calendar.shares
  for update to authenticated
  using (owner_id = (select auth.uid()))
  with check (owner_id = (select auth.uid()) and calendar.is_connected(owner_id, viewer_id));
create policy "shares: owner deletes" on calendar.shares
  for delete to authenticated
  using (owner_id = (select auth.uid()));

-- events & birthdays: owner only (others use the functions below)
create policy "events: owner all" on calendar.events
  for all to authenticated
  using (owner_id = (select auth.uid())) with check (owner_id = (select auth.uid()));
create policy "birthdays: owner all" on calendar.birthdays
  for all to authenticated
  using (owner_id = (select auth.uid())) with check (owner_id = (select auth.uid()));

-- removing a connection removes its shares at once
create or replace function calendar.drop_shares_on_disconnect()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  delete from calendar.shares s
  where (s.owner_id = old.requester_id and s.viewer_id = old.addressee_id)
     or (s.owner_id = old.addressee_id and s.viewer_id = old.requester_id);
  return old;
end;
$$;

create trigger on_connection_deleted
  after delete on calendar.connections
  for each row execute function calendar.drop_shares_on_disconnect();

-- ---------- functions the app calls ----------

-- Create the caller's calendar profile if it is missing. Safe to call
-- on every sign-in.
create or replace function calendar.ensure_profile()
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  me uuid := auth.uid();
begin
  if me is null then
    raise exception 'not signed in';
  end if;
  insert into calendar.profiles (id, display_name)
  select u.id, left(coalesce(u.raw_user_meta_data ->> 'full_name',
                             u.raw_user_meta_data ->> 'name', ''), 80)
  from auth.users u
  where u.id = me
  on conflict (id) do nothing;
end;
$$;

-- Send a connection request by email. Only matches people who use the
-- calendar app. Returns nothing either way, so it cannot be used to find
-- out who has an account.
create or replace function calendar.request_connection(target_email text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  me uuid := auth.uid();
  target uuid;
begin
  if me is null then
    raise exception 'not signed in';
  end if;
  select u.id into target
  from auth.users u
  join calendar.profiles p on p.id = u.id
  where lower(u.email) = lower(trim(target_email));
  if target is null or target = me then
    return;
  end if;
  insert into calendar.connections (requester_id, addressee_id)
  values (me, target)
  on conflict do nothing;
end;
$$;

-- Accept a pending request addressed to the caller.
create or replace function calendar.accept_connection(connection_id uuid)
returns void
language sql
security definer
set search_path = ''
as $$
  update calendar.connections
  set status = 'accepted', accepted_at = now()
  where id = connection_id
    and addressee_id = (select auth.uid())
    and status = 'pending';
$$;

-- Events the caller may see from connections, masked for busy/free shares.
create or replace function calendar.get_shared_events(from_ts timestamptz, to_ts timestamptz)
returns table (
  id uuid, owner_id uuid, calendar_name text, title text, location text,
  starts_at timestamptz, ends_at timestamptz, all_day boolean, busy_only boolean
)
language sql
stable
security definer
set search_path = ''
as $$
  select distinct on (e.id)
    e.id, e.owner_id,
    case when s.detail = 'busy' then '' else e.calendar_name end,
    case when s.detail = 'busy' then 'Busy' else e.title end,
    case when s.detail = 'busy' then null else e.location end,
    e.starts_at, e.ends_at, e.all_day, s.detail = 'busy'
  from calendar.events e
  join calendar.shares s
    on s.owner_id = e.owner_id
   and s.viewer_id = (select auth.uid())
   and s.kind = 'events'
   and (s.calendar_key is null or s.calendar_key = e.calendar_key)
  where calendar.is_connected(e.owner_id, (select auth.uid()))
    and e.starts_at < to_ts
    and e.ends_at >= from_ts
  order by e.id, (s.detail = 'full') desc;
$$;

-- Birthdays the caller may see from connections.
create or replace function calendar.get_shared_birthdays()
returns table (id uuid, owner_id uuid, name text, month smallint, day smallint, birth_year smallint)
language sql
stable
security definer
set search_path = ''
as $$
  select distinct b.id, b.owner_id, b.name, b.month, b.day, b.birth_year
  from calendar.birthdays b
  join calendar.shares s
    on s.owner_id = b.owner_id
   and s.viewer_id = (select auth.uid())
   and s.kind = 'birthdays'
  where calendar.is_connected(b.owner_id, (select auth.uid()));
$$;

-- In-app account deletion (store requirement). Always removes every
-- calendar row of the caller. The sign-in account itself is shared with
-- the other apps in this project, so it is deleted only when the caller
-- has no data there; otherwise the delete would cascade into it.
create or replace function calendar.delete_my_account()
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  me uuid := auth.uid();
begin
  if me is null then
    raise exception 'not signed in';
  end if;

  -- cascades to connections, shares, events and birthdays
  delete from calendar.profiles where id = me;

  if not exists (select 1 from public.circle_members where user_id = me)
     and not exists (select 1 from public.ratings where user_id = me)
     and not exists (select 1 from public.circle_books where added_by = me)
     and not exists (select 1 from public.circles where created_by = me)
     and not exists (select 1 from public.invite_links where created_by = me)
  then
    delete from auth.users where id = me;
  end if;
end;
$$;

-- Only signed-in users may call the app functions.
revoke execute on function calendar.ensure_profile() from public, anon;
revoke execute on function calendar.request_connection(text) from public, anon;
revoke execute on function calendar.accept_connection(uuid) from public, anon;
revoke execute on function calendar.get_shared_events(timestamptz, timestamptz) from public, anon;
revoke execute on function calendar.get_shared_birthdays() from public, anon;
revoke execute on function calendar.delete_my_account() from public, anon;
revoke execute on function calendar.is_connected(uuid, uuid) from public, anon;
revoke execute on function calendar.drop_shares_on_disconnect() from public, anon, authenticated;
grant execute on function calendar.ensure_profile() to authenticated;
grant execute on function calendar.request_connection(text) to authenticated;
grant execute on function calendar.accept_connection(uuid) to authenticated;
grant execute on function calendar.get_shared_events(timestamptz, timestamptz) to authenticated;
grant execute on function calendar.get_shared_birthdays() to authenticated;
grant execute on function calendar.delete_my_account() to authenticated;
grant execute on function calendar.is_connected(uuid, uuid) to authenticated;

-- ---------- schema grants ----------
-- A new schema gets no grants. RLS and the revokes above still decide
-- what each role can actually see and call.
grant usage on schema calendar to anon, authenticated, service_role;
grant select, insert, update, delete on all tables in schema calendar to authenticated;
grant all on all tables in schema calendar to service_role;
grant usage on all sequences in schema calendar to authenticated, service_role;
grant execute on all functions in schema calendar to service_role;
alter default privileges in schema calendar
  grant select, insert, update, delete on tables to authenticated;
alter default privileges in schema calendar
  grant all on tables to service_role;
