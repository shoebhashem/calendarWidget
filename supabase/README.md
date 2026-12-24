# Supabase backend

The calendar backend lives in the **`calendar` schema** of the shared Supabase project `udqkjkwwwfcfofnvuibc` (Bokklubben), next to Sofiacirkel (`public`) and Filmklubben (`film`). Migrations in `migrations/` define it. Apply them with the Supabase CLI (`supabase db push`) or the Supabase MCP tools.

`calendar` must be listed under Settings > Data API > Exposed schemas in the Supabase dashboard. The app's client (`shared/.../backend/Backend.kt`) sets `calendar` as the default schema, so tables and `rpc()` calls never reach `public`.

## Sharing a project with other apps

- Sign-in accounts (`auth.users`) are shared by every app in the project. This migration adds no trigger on `auth.users` and never writes to `public`.
- A user becomes a calendar user when the app calls `calendar.ensure_profile()` after sign-in.
- Sofiacirkel's own trigger still gives every new account a `public.profiles` row.

## Data model

| Table | What it holds | Who can read |
|---|---|---|
| `profiles` | One row per calendar user (display name) | The user and accepted connections |
| `connections` | Requests between two users, `pending` or `accepted` | Both parties |
| `shares` | What an owner shares with one connection: `events` (all calendars or one `calendar_key`) or `birthdays`, with `full` or `busy` detail | Owner and viewer |
| `events` | Copies of the owner's phone calendar events, uploaded only for shared calendars | Owner only |
| `birthdays` | Owner's birthdays (name, month, day, optional year) | Owner only |

Other users never query `events` or `birthdays` directly. The app calls these functions:

- `ensure_profile()` creates the caller's calendar profile; call it after every sign-in.
- `request_connection(target_email)` sends a request to a calendar user; it returns nothing either way, so it can't reveal who has an account.
- `accept_connection(connection_id)` accepts a request addressed to you.
- `get_connections()` returns accepted connections and requests waiting for the caller's answer, with name and email. Requests the caller sent are not listed until accepted.
- `get_shared_events(from_ts, to_ts)` returns connections' shared events; busy/free shares come back as "Busy" with no location.
- `get_shared_birthdays()` returns connections' shared birthdays.
- `delete_my_account()` deletes all of the caller's calendar data. It deletes the sign-in account too, unless the caller still has Sofiacirkel data (circle memberships, ratings, added books, circles or invite links), in which case the account stays for that app.

Removing a connection (delete the row) removes its shares at once.
