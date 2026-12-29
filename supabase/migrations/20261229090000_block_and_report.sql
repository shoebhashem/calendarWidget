-- Blocking and reporting people, which the app stores require where users
-- can share content with each other.
-- Blocking removes the connection and every share in both directions, and
-- stops later connection requests either way. The other person isn't told.

create table calendar.blocks (
  blocker_id uuid not null references calendar.profiles (id) on delete cascade,
  blocked_id uuid not null references calendar.profiles (id) on delete cascade,
  created_at timestamptz not null default now(),
  primary key (blocker_id, blocked_id),
  check (blocker_id <> blocked_id)
);
create index blocks_blocked_idx on calendar.blocks (blocked_id);

-- Read and handled by the developer in the dashboard, never by the app.
create table calendar.reports (
  id uuid primary key default gen_random_uuid(),
  reporter_id uuid not null references calendar.profiles (id) on delete cascade,
  reported_id uuid not null references calendar.profiles (id) on delete cascade,
  reason text not null check (reason in ('offensive', 'harassment', 'spam', 'other')),
  note text check (char_length(note) <= 1000),
  created_at timestamptz not null default now(),
  handled_at timestamptz
);
create index reports_reporter_idx on calendar.reports (reporter_id);
create index reports_reported_idx on calendar.reports (reported_id);

alter table calendar.blocks  enable row level security;
alter table calendar.reports enable row level security;

-- The app only reaches these through the functions below.
revoke all on calendar.blocks, calendar.reports from anon, authenticated;

-- Block someone the caller is connected with or has a request from, and
-- report them too when a reason is given. Does nothing for anyone else, so
-- it can't be used against strangers or to find out who has an account.
create or replace function calendar.block_user(
  target uuid, report_reason text default null, report_note text default null
)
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
  delete from calendar.connections c
  where (c.requester_id = target and c.addressee_id = me)
     or (c.requester_id = me and c.addressee_id = target and c.status = 'accepted');
  if not found then
    return;
  end if;
  insert into calendar.blocks (blocker_id, blocked_id)
  values (me, target)
  on conflict do nothing;
  if report_reason is not null then
    insert into calendar.reports (reporter_id, reported_id, reason, note)
    values (me, target, report_reason, nullif(left(trim(report_note), 1000), ''));
  end if;
end;
$$;

-- People the caller has blocked, so that they can be unblocked.
create or replace function calendar.get_blocked()
returns table (user_id uuid, display_name text, email text)
language sql
stable
security definer
set search_path = ''
as $$
  select p.id, p.display_name, u.email::text
  from calendar.blocks b
  join calendar.profiles p on p.id = b.blocked_id
  join auth.users u on u.id = p.id
  where b.blocker_id = (select auth.uid())
  order by b.created_at;
$$;

create or replace function calendar.unblock_user(target uuid)
returns void
language sql
security definer
set search_path = ''
as $$
  delete from calendar.blocks
  where blocker_id = (select auth.uid()) and blocked_id = target;
$$;

-- As before, but a block in either direction stops the request. The caller
-- gets the same silent answer as for an unknown address.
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
  if exists (
    select 1 from calendar.blocks b
    where (b.blocker_id = me and b.blocked_id = target)
       or (b.blocker_id = target and b.blocked_id = me)
  ) then
    return;
  end if;
  insert into calendar.connections (requester_id, addressee_id)
  values (me, target)
  on conflict do nothing;
end;
$$;

revoke execute on function calendar.block_user(uuid, text, text) from public, anon;
revoke execute on function calendar.get_blocked() from public, anon;
revoke execute on function calendar.unblock_user(uuid) from public, anon;
grant execute on function calendar.block_user(uuid, text, text) to authenticated, service_role;
grant execute on function calendar.get_blocked() to authenticated, service_role;
grant execute on function calendar.unblock_user(uuid) to authenticated, service_role;
