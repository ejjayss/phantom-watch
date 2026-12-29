alter table public.notifications drop constraint if exists notifications_kind_check;
alter table public.notifications
  add constraint notifications_kind_check check (kind in ('reply', 'mention', 'dev_message', 'dev_reaction'));

create or replace function public.dev_reaction_notify() returns trigger
language plpgsql security definer set search_path = public as $$
declare
  msg public.dev_messages;
  actor text;
  avatar text;
begin
  select * into msg from public.dev_messages where id = new.message_id;
  if msg.id is null or msg.sender_id = new.user_id then
    return new;
  end if;

  select coalesce(nullif(p.display_name, ''), nullif(p.handle, ''), 'Someone'), p.avatar_key
    into actor, avatar from public.profiles p where p.user_id = new.user_id;
  actor := coalesce(actor, 'Someone');

  if exists (select 1 from public.profiles p
             where p.user_id = msg.sender_id and coalesce(p.notify_enabled, true)) then
    insert into public.notifications
      (user_id, actor_id, actor_avatar, kind, title, body, media_kind, tmdb_id, root_id)
    values (msg.sender_id, new.user_id, avatar, 'dev_reaction',
            actor, 'Reacted to your message', 'dev', 0, msg.id);
  end if;
  return new;
end $$;

drop trigger if exists dev_reaction_notify on public.dev_message_reactions;
create trigger dev_reaction_notify after insert on public.dev_message_reactions
  for each row execute function public.dev_reaction_notify();
