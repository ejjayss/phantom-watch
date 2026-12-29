-- a photo-only message has an empty body and pushed a blank notification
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
        (user_id, actor_id, actor_avatar, kind, title, body, media_kind, tmdb_id, root_id)
      values (new.thread_user_id, new.sender_id, avatar, 'dev_message',
              actor, left(preview, 100), 'dev', 0, new.id);
    end if;
  else
    for recip in select p.user_id from public.profiles p
                 where p.role = 'developer' and coalesce(p.notify_enabled, true)
    loop
      insert into public.notifications
        (user_id, actor_id, actor_avatar, kind, title, body, media_kind, tmdb_id, root_id)
      values (recip, new.sender_id, avatar, 'dev_message',
              actor, left(preview, 100), 'dev', 0, new.id);
    end loop;
  end if;
  return new;
end $$;
