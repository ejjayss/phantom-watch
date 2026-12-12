-- backend hardening: trusted comment writers bypass the edit guard, handles
-- are the unique mention address, clients may only stamp read_at, the sweep
-- is scheduler only, and photo storage plus its rules come from migrations.

create extension if not exists pg_cron;
create extension if not exists pg_net;

create or replace function public.enforce_comment_edit()
returns trigger
language plpgsql security definer set search_path = public, auth as $$
begin
  if auth.uid() is distinct from old.user_id then
    return new;
  end if;
  if new.user_id is distinct from old.user_id
     or new.kind is distinct from old.kind
     or new.tmdb_id is distinct from old.tmdb_id
     or new.parent_id is distinct from old.parent_id
     or new.created_at is distinct from old.created_at
     or new.hidden is distinct from old.hidden
     or new.report_count is distinct from old.report_count
     or new.moderation_status is distinct from old.moderation_status then
    raise exception 'only body may be edited';
  end if;
  if char_length(btrim(new.body)) > 500 or (new.image_path is null and char_length(btrim(new.body)) < 1) then
    raise exception 'comment must be 1 to 500 characters';
  end if;
  new.edited_at := now();
  return new;
end $$;

update public.profiles set handle = null
 where handle is not null and handle !~ '^[A-Za-z0-9_]{3,30}$';

update public.profiles p set handle = null
 where p.handle is not null and exists (
   select 1 from public.profiles q where q.handle = p.handle and q.ctid < p.ctid);

alter table public.profiles drop constraint if exists profiles_handle_check;
alter table public.profiles add constraint profiles_handle_check
  check (handle is null or handle ~ '^[A-Za-z0-9_]{3,30}$');

drop index if exists public.profiles_handle_idx;
create unique index if not exists profiles_handle_unique_idx
  on public.profiles (handle) where handle is not null;

create or replace function public.comment_notify() returns trigger
language plpgsql security definer set search_path = public as $$
declare
  actor_handle text;
  actor_avatar text;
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

  select coalesce(nullif(p.display_name, ''), nullif(p.handle, ''), 'Someone'),
         p.avatar_key
    into actor_handle, actor_avatar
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
       and coalesce((select p.notify_enabled from public.profiles p where p.user_id = parent_uid), true)
       and coalesce((select p.notify_replies from public.profiles p where p.user_id = parent_uid), true) then
      insert into public.notifications (user_id, actor_id, actor_avatar, comment_id, kind, title, body, media_kind, tmdb_id, root_id)
      values (parent_uid, new.user_id, actor_avatar, new.id, 'reply', actor_handle,
              preview, new.kind, new.tmdb_id, root_id);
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
    if not coalesce((select p.notify_enabled and p.notify_mentions from public.profiles p where p.user_id = recip), true) then
      continue;
    end if;
    insert into public.notifications (user_id, actor_id, actor_avatar, comment_id, kind, title, body, media_kind, tmdb_id, root_id)
    values (recip, new.user_id, actor_avatar, new.id, 'mention', actor_handle,
            preview, new.kind, new.tmdb_id, root_id);
    notified := array_append(notified, recip);
  end loop;

  return new;
end $$;

alter table public.notifications
  add column if not exists delivered_tokens text[] not null default '{}';

revoke update on public.notifications from public, anon, authenticated;
grant update (read_at) on public.notifications to authenticated;

revoke all on function public.notify_sweep() from public, anon, authenticated;
revoke all on function public.notify_dispatch() from public, anon, authenticated;

insert into storage.buckets (id, name, public)
values ('comment-images', 'comment-images', true)
on conflict (id) do nothing;

drop policy if exists comment_images_read on storage.objects;
create policy comment_images_read on storage.objects for select to public
  using (bucket_id = 'comment-images');

drop policy if exists comment_images_insert on storage.objects;
create policy comment_images_insert on storage.objects for insert to authenticated
  with check (bucket_id = 'comment-images' and (storage.foldername(name))[1] = auth.uid()::text);

drop policy if exists comment_images_delete on storage.objects;
create policy comment_images_delete on storage.objects for delete to authenticated
  using (bucket_id = 'comment-images' and (storage.foldername(name))[1] = auth.uid()::text);

do $$
begin
  perform cron.unschedule('push-notifications-sweep');
exception when others then
  null;
end $$;

select cron.schedule('push-notifications-sweep', '*/5 * * * *', $$select public.notify_sweep()$$);
