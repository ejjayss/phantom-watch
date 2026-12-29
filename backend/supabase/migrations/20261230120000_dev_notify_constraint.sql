alter table public.notifications alter column comment_id drop not null;
alter table public.notifications drop constraint if exists notifications_kind_check;
alter table public.notifications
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
