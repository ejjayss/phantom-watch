-- comment push: device tokens, notification outbox, insert trigger + pg_net dispatch.
-- the trigger writes rows in the same transaction as the comment; the edge
-- function (notify-push) claims and sends them; pg_cron re-posts anything
-- left unsent so a dropped webhook never loses a notification.

create extension if not exists pg_cron;
create extension if not exists pg_net;

alter table public.profiles
  add column if not exists handle text,
  add column if not exists notify_replies boolean not null default true,
  add column if not exists notify_mentions boolean not null default true;

create index if not exists profiles_handle_idx on public.profiles (handle);

create table if not exists public.device_tokens (
  token text primary key,
  user_id uuid not null references auth.users (id) on delete cascade,
  platform text not null default 'android',
  updated_at timestamptz not null default now()
);

create index if not exists device_tokens_user_idx on public.device_tokens (user_id);

alter table public.device_tokens enable row level security;

drop policy if exists device_tokens_select on public.device_tokens;
create policy device_tokens_select on public.device_tokens for select to authenticated
  using (auth.uid() = user_id);

drop policy if exists device_tokens_insert on public.device_tokens;
create policy device_tokens_insert on public.device_tokens for insert to authenticated
  with check (auth.uid() = user_id);

drop policy if exists device_tokens_update on public.device_tokens;
create policy device_tokens_update on public.device_tokens for update to authenticated
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

drop policy if exists device_tokens_delete on public.device_tokens;
create policy device_tokens_delete on public.device_tokens for delete to authenticated
  using (auth.uid() = user_id);

create table if not exists public.notifications (
  id bigint generated always as identity primary key,
  user_id uuid not null references auth.users (id) on delete cascade,
  actor_id uuid not null references auth.users (id) on delete cascade,
  comment_id bigint not null references public.comments (id) on delete cascade,
  kind text not null check (kind in ('reply', 'mention')),
  title text not null,
  body text not null,
  media_kind text not null,
  tmdb_id integer not null,
  root_id bigint not null,
  sent_at timestamptz,
  attempts integer not null default 0,
  last_error text,
  created_at timestamptz not null default now()
);

create index if not exists notifications_pending_idx
  on public.notifications (created_at) where sent_at is null;

alter table public.notifications enable row level security;

drop policy if exists notifications_select on public.notifications;
create policy notifications_select on public.notifications for select to authenticated
  using (auth.uid() = user_id);

-- webhook secret lives only here; no rls policy means only postgres and
-- service_role can read it, and it never enters the repo
create table if not exists public.push_config (
  id integer primary key check (id = 1),
  secret text not null
);

alter table public.push_config enable row level security;
revoke all on public.push_config from public, anon, authenticated;

create or replace function public.comment_notify() returns trigger
language plpgsql security definer set search_path = public as $$
declare
  actor_handle text;
  parent_uid uuid;
  root_id bigint;
  cur bigint;
  preview text;
  notified uuid[] := '{}';
  h text;
  recip uuid;
  guard integer := 0;
begin
  if new.hidden then
    return new;
  end if;

  preview := left(regexp_replace(new.body, '\s+', ' ', 'g'), 100);

  select coalesce(nullif(p.display_name, ''), nullif(p.handle, ''), 'Someone')
    into actor_handle
    from public.profiles p
   where p.user_id = new.user_id;
  actor_handle := coalesce(actor_handle, 'Someone');

  root_id := new.id;
  cur := new.parent_id;
  while cur is not null and guard < 100 loop
    root_id := cur;
    select parent_id into cur from public.comments where id = cur;
    guard := guard + 1;
  end loop;

  if new.parent_id is not null then
    select user_id into parent_uid from public.comments where id = new.parent_id;
    if parent_uid is not null
       and parent_uid <> new.user_id
       and coalesce((select p.notify_replies from public.profiles p where p.user_id = parent_uid), true) then
      insert into public.notifications (user_id, actor_id, comment_id, kind, title, body, media_kind, tmdb_id, root_id)
      values (parent_uid, new.user_id, new.id, 'reply', 'New reply',
              actor_handle || ' replied: ' || preview, new.kind, new.tmdb_id, root_id);
      notified := array_append(notified, parent_uid);
    end if;
  end if;

  for h in select distinct m[1] from regexp_matches(new.body, '@([A-Za-z0-9_]+)', 'g') as m loop
    select user_id into recip from public.profiles where handle = h limit 1;
    if recip is null then
      select user_id into recip from public.profiles where display_name = h limit 1;
      if recip is not null and exists (
        select 1 from public.profiles where display_name = h and user_id <> recip
      ) then
        recip := null;
      end if;
    end if;
    if recip is null or recip = new.user_id or recip = any (notified) then
      continue;
    end if;
    if not coalesce((select p.notify_mentions from public.profiles p where p.user_id = recip), true) then
      continue;
    end if;
    insert into public.notifications (user_id, actor_id, comment_id, kind, title, body, media_kind, tmdb_id, root_id)
    values (recip, new.user_id, new.id, 'mention', 'New mention',
            actor_handle || ' mentioned you: ' || preview, new.kind, new.tmdb_id, root_id);
    notified := array_append(notified, recip);
  end loop;

  return new;
end $$;

drop trigger if exists comments_notify on public.comments;
create trigger comments_notify after insert on public.comments
  for each row execute function public.comment_notify();

create or replace function public.notify_dispatch() returns trigger
language plpgsql security definer set search_path = public as $$
declare
  v_secret text;
begin
  select c.secret into v_secret from public.push_config c where c.id = 1;
  if v_secret is null then
    return new;
  end if;
  perform net.http_post(
    url := 'https://lalqipavkhrfyqhwkoal.functions.supabase.co/notify-push',
    headers := jsonb_build_object('Content-Type', 'application/json', 'x-push-secret', v_secret),
    body := jsonb_build_object('notification_id', new.id),
    timeout_milliseconds := 10000
  );
  return new;
end $$;

drop trigger if exists notifications_dispatch on public.notifications;
create trigger notifications_dispatch after insert on public.notifications
  for each row execute function public.notify_dispatch();

create or replace function public.notify_sweep() returns void
language plpgsql security definer set search_path = public as $$
declare
  v_secret text;
  r record;
begin
  select c.secret into v_secret from public.push_config c where c.id = 1;
  if v_secret is null then
    return;
  end if;
  for r in
    select id from public.notifications
     where sent_at is null and attempts < 5
       and created_at < now() - interval '1 minute'
     order by created_at
     limit 50
  loop
    perform net.http_post(
      url := 'https://lalqipavkhrfyqhwkoal.functions.supabase.co/notify-push',
      headers := jsonb_build_object('Content-Type', 'application/json', 'x-push-secret', v_secret),
      body := jsonb_build_object('notification_id', r.id),
      timeout_milliseconds := 10000
    );
  end loop;
end $$;

revoke all on function public.notify_sweep() from public, anon, authenticated;
revoke all on function public.notify_dispatch() from public, anon, authenticated;

do $$
begin
  perform cron.unschedule('push-notifications-sweep');
exception when others then
  null;
end $$;

select cron.schedule('push-notifications-sweep', '*/5 * * * *', $$select public.notify_sweep()$$);
