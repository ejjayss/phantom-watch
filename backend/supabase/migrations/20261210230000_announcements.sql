-- developer announcements: audit log for admin broadcasts. the broadcast
-- edge function checks profiles.role server-side before sending anything;
-- rls stays locked (no policies) so only service_role can read or write.

create table if not exists public.announcements (
  id bigint generated always as identity primary key,
  actor_id uuid not null references auth.users (id) on delete cascade,
  title text not null check (char_length(btrim(title)) between 1 and 80),
  body text not null check (char_length(btrim(body)) between 1 and 500),
  image_url text,
  topic text not null default 'announcements',
  created_at timestamptz not null default now()
);

alter table public.announcements enable row level security;
revoke all on public.announcements from public, anon, authenticated;
