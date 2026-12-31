-- the dev answers many threads from one sender_id, the throttle is for abuse
create or replace function public.dev_messages_throttle() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if public.is_developer() then return new; end if;
  if (select count(*) from public.dev_messages
      where sender_id = new.sender_id and created_at > now() - interval '1 minute') >= 30
     or (select count(*) from public.dev_messages
      where sender_id = new.sender_id and created_at > now() - interval '1 hour') >= 600 then
    raise exception 'slow down';
  end if;
  return new;
end $$;
