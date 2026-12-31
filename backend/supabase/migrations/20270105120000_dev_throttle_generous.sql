-- per-minute stops a flood that would spam the other phone, the hour cap only
-- has to catch a script; a real conversation should never hit either
create or replace function public.dev_messages_throttle() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if (select count(*) from public.dev_messages
      where sender_id = new.sender_id and created_at > now() - interval '1 minute') >= 30
     or (select count(*) from public.dev_messages
      where sender_id = new.sender_id and created_at > now() - interval '1 hour') >= 600 then
    raise exception 'slow down';
  end if;
  return new;
end $$;
