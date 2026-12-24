-- People screen: the caller's connections, plus requests waiting for the
-- caller's answer. A pending requester is not readable through
-- calendar.profiles, so without this nobody could see who a request is from.
-- Requests the caller sent are left out while pending: showing them would
-- reveal that the email belongs to an account.
create or replace function calendar.get_connections()
returns table (
  id uuid, user_id uuid, display_name text, email text, status calendar.connection_status
)
language sql
stable
security definer
set search_path = ''
as $$
  select c.id, p.id, p.display_name, u.email::text, c.status
  from calendar.connections c
  join calendar.profiles p
    on p.id = case when c.requester_id = (select auth.uid()) then c.addressee_id else c.requester_id end
  join auth.users u on u.id = p.id
  where (c.status = 'accepted' and (select auth.uid()) in (c.requester_id, c.addressee_id))
     or (c.status = 'pending' and c.addressee_id = (select auth.uid()));
$$;

revoke execute on function calendar.get_connections() from public, anon;
grant execute on function calendar.get_connections() to authenticated, service_role;
