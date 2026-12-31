-- a dev_reaction notification only knows the actor, routing needs the thread owner
alter table public.notifications add column if not exists thread_user_id uuid;

create or replace function public.dev_messages_notify() returns trigger
language plpgsql security definer set search_path = public as $$
declare
  actor text;
  avatar text;
  recip uuid;
  preview text;
begin
  select coalesce(nullif(p.display_name, ''), nullif(p.handle, ''), 'Someone'), p.avatar_key
    into actor, avatar from public.profiles p where p.user_id = new.sender_id;
  actor := coalesce(actor, 'Someone');
  preview := coalesce(nullif(btrim(new.body), ''), '📷 Photo');

  if public.is_developer() then
    if exists (select 1 from public.profiles p
               where p.user_id = new.thread_user_id and coalesce(p.notify_enabled, true)) then
      insert into public.notifications
        (user_id, actor_id, actor_avatar, kind, title, body, media_kind, tmdb_id, root_id, thread_user_id)
      values (new.thread_user_id, new.sender_id, avatar, 'dev_message',
              actor, left(preview, 100), 'dev', 0, new.id, new.thread_user_id);
    end if;
  else
    for recip in select p.user_id from public.profiles p
                 where p.role = 'developer' and coalesce(p.notify_enabled, true)
    loop
      insert into public.notifications
        (user_id, actor_id, actor_avatar, kind, title, body, media_kind, tmdb_id, root_id, thread_user_id)
      values (recip, new.sender_id, avatar, 'dev_message',
              actor, left(preview, 100), 'dev', 0, new.id, new.thread_user_id);
    end loop;
  end if;
  return new;
end $$;

create or replace function public.dev_reaction_notify() returns trigger
language plpgsql security definer set search_path = public as $$
declare
  msg public.dev_messages;
  actor text;
  avatar text;
  emoji text;
begin
  select * into msg from public.dev_messages where id = new.message_id;
  if msg.id is null or msg.sender_id = new.user_id then
    return new;
  end if;

  emoji := case new.reaction
    when 0 then '👍'
    when 1 then '❤️'
    when 2 then '🙏'
    when 3 then '😂'
    when 4 then '😮'
    when 5 then '😢'
    when 6 then '😡'
    else '👍'
  end;

  select coalesce(nullif(p.display_name, ''), nullif(p.handle, ''), 'Someone'), p.avatar_key
    into actor, avatar from public.profiles p where p.user_id = new.user_id;
  actor := coalesce(actor, 'Someone');

  if exists (select 1 from public.notifications n
             where n.user_id = msg.sender_id and n.kind = 'dev_reaction'
               and n.root_id = msg.id and n.created_at > now() - interval '10 minutes') then
    return new;
  end if;

  if exists (select 1 from public.profiles p
             where p.user_id = msg.sender_id and coalesce(p.notify_enabled, true)) then
    insert into public.notifications
      (user_id, actor_id, actor_avatar, kind, title, body, media_kind, tmdb_id, root_id, thread_user_id)
    values (msg.sender_id, new.user_id, avatar, 'dev_reaction',
            actor, emoji || ' reacted to your message', 'dev', 0, msg.id, msg.thread_user_id);
  end if;
  return new;
end $$;

update public.notifications n
  set thread_user_id = m.thread_user_id
from public.dev_messages m
where n.thread_user_id is null and n.kind in ('dev_message', 'dev_reaction') and n.root_id = m.id;
