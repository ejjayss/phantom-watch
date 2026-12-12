-- master switch: profiles.notify_enabled gates every notification kind for
-- that recipient inside the trigger, so off means no rows are even written.

alter table public.profiles
  add column if not exists notify_enabled boolean not null default true;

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
