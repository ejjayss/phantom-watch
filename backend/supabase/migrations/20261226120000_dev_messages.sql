-- developer inbox: every signed-in user can message the developer without a
-- GitHub account, with a capped log snapshot only the developer can read.

create table if not exists public.dev_messages (
  id bigint generated always as identity primary key,
  thread_user_id uuid not null references auth.users (id) on delete cascade,
  sender_id uuid not null references auth.users (id) on delete cascade,
  body text not null check (char_length(btrim(body)) between 1 and 1000),
  logs text check (logs is null or char_length(logs) <= 40000),
  read_at timestamptz,
  created_at timestamptz not null default now()
);

create index if not exists dev_messages_thread_idx
  on public.dev_messages (thread_user_id, created_at);
create index if not exists dev_messages_inbox_idx
  on public.dev_messages (created_at desc);

create or replace function public.is_developer() returns boolean
language sql stable security definer set search_path = public as $$
  select exists (
    select 1 from public.profiles
    where user_id = auth.uid() and role = 'developer'
  );
$$;
revoke all on function public.is_developer() from public, anon;
grant execute on function public.is_developer() to authenticated;

create or replace function public.dev_messages_normalize() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if public.is_developer() then
    if new.thread_user_id is null or new.thread_user_id = new.sender_id then
      raise exception 'bad thread';
    end if;
    if exists (select 1 from public.profiles where user_id = new.thread_user_id and role = 'developer') then
      raise exception 'bad thread';
    end if;
  else
    new.thread_user_id := new.sender_id;
  end if;
  return new;
end $$;

drop trigger if exists dev_messages_normalize on public.dev_messages;
create trigger dev_messages_normalize before insert on public.dev_messages
  for each row execute function public.dev_messages_normalize();

create or replace function public.dev_messages_throttle() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if (select count(*) from public.dev_messages
      where sender_id = new.sender_id and created_at > now() - interval '1 minute') >= 5
     or (select count(*) from public.dev_messages
      where sender_id = new.sender_id and created_at > now() - interval '1 hour') >= 10 then
    raise exception 'slow down';
  end if;
  return new;
end $$;

drop trigger if exists dev_messages_throttle on public.dev_messages;
create trigger dev_messages_throttle before insert on public.dev_messages
  for each row execute function public.dev_messages_throttle();

alter table public.dev_messages enable row level security;

drop policy if exists dev_messages_read on public.dev_messages;
create policy dev_messages_read on public.dev_messages for select to authenticated
  using (thread_user_id = auth.uid() or public.is_developer());

drop policy if exists dev_messages_insert on public.dev_messages;
create policy dev_messages_insert on public.dev_messages for insert to authenticated
  with check (sender_id = auth.uid()
    and (thread_user_id = auth.uid() or public.is_developer()));

create or replace function public.dev_messages_mark_read(p_thread uuid) returns void
language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then raise exception 'auth required'; end if;
  if auth.uid() <> p_thread and not public.is_developer() then raise exception 'forbidden'; end if;
  update public.dev_messages set read_at = now()
    where thread_user_id = p_thread and read_at is null;
end $$;
revoke all on function public.dev_messages_mark_read(uuid) from public, anon, authenticated;
grant execute on function public.dev_messages_mark_read(uuid) to authenticated;

alter table public.notifications alter column comment_id drop not null;
alter table public.notifications
  drop constraint if exists notifications_kind_check,
  add constraint notifications_kind_check check (kind in ('reply', 'mention', 'dev_message'));

create or replace function public.dev_messages_notify() returns trigger
language plpgsql security definer set search_path = public as $$
declare
  actor text;
  avatar text;
  recip uuid;
begin
  select coalesce(nullif(p.display_name, ''), nullif(p.handle, ''), 'Someone'), p.avatar_key
    into actor, avatar from public.profiles p where p.user_id = new.sender_id;
  actor := coalesce(actor, 'Someone');

  if public.is_developer() then
    if exists (select 1 from public.profiles p
               where p.user_id = new.thread_user_id and coalesce(p.notify_enabled, true)) then
      insert into public.notifications
        (user_id, actor_id, actor_avatar, kind, title, body, media_kind, tmdb_id, root_id)
      values (new.thread_user_id, new.sender_id, avatar, 'dev_message',
              actor, left(new.body, 100), 'dev', 0, new.id);
    end if;
  else
    for recip in select p.user_id from public.profiles p
                 where p.role = 'developer' and coalesce(p.notify_enabled, true)
    loop
      insert into public.notifications
        (user_id, actor_id, actor_avatar, kind, title, body, media_kind, tmdb_id, root_id)
      values (recip, new.sender_id, avatar, 'dev_message',
              actor, left(new.body, 100), 'dev', 0, new.id);
    end loop;
  end if;
  return new;
end $$;

drop trigger if exists dev_messages_notify on public.dev_messages;
create trigger dev_messages_notify after insert on public.dev_messages
  for each row execute function public.dev_messages_notify();

do $$
begin
  if not exists (select 1 from pg_publication_tables
                 where pubname = 'supabase_realtime' and schemaname = 'public'
                   and tablename = 'dev_messages') then
    alter publication supabase_realtime add table public.dev_messages;
  end if;
end $$;
