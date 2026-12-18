# Supabase backend

Migrations in `migrations/` define the database. Apply them with the Supabase CLI (`supabase db push`) or the Supabase MCP tools.

## Data model

| Table | What it holds | Who can read |
|---|---|---|
| `profiles` | One row per user (display name), created on sign-up | The user and accepted connections |
| `connections` | Requests between two users, `pending` or `accepted` | Both parties |
| `shares` | What an owner shares with one connection: `events` (all calendars or one `calendar_key`) or `birthdays`, with `full` or `busy` detail | Owner and viewer |
| `events` | Copies of the owner's phone calendar events, uploaded only for shared calendars | Owner only |
| `birthdays` | Owner's birthdays (name, month, day, optional year) | Owner only |

Other users never query `events` or `birthdays` directly. The app calls these functions:

- `request_connection(target_email)` sends a request; it returns nothing either way, so it can't reveal who has an account.
- `accept_connection(connection_id)` accepts a request addressed to you.
- `get_shared_events(from_ts, to_ts)` returns connections' shared events; busy/free shares come back as "Busy" with no location.
- `get_shared_birthdays()` returns connections' shared birthdays.
- `delete_my_account()` deletes the account and every row it owns.

Removing a connection (delete the row) removes its shares at once.
