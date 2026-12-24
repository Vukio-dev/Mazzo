# Server

The tables, functions and access rules live in `supabase/migrations`. `supabase/config.jsonc` is only for the local Supabase, which needs Docker.

- **Test**: `npx supabase@3.8.0 start`, then `python3 supabase/test_server.py`. After changing a migration that was never published, `npx supabase@3.8.0 db reset` applies it again.
- **Publish**: `npx supabase@3.8.0 db push --db-url "$SUPABASE_DB_URL"` applies to the hosted project the migrations it lacks. Do it before releasing an app that needs them. Never edit a published migration: add another one.
- **Back up and restore**: see `backup.md`.
