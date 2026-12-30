-- one reaction push per message per ten minutes, a tap-happy user cannot keep buzzing the dev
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
      (user_id, actor_id, actor_avatar, kind, title, body, media_kind, tmdb_id, root_id)
    values (msg.sender_id, new.user_id, avatar, 'dev_reaction',
            actor, emoji || ' reacted to your message', 'dev', 0, msg.id);
  end if;
  return new;
end $$;
