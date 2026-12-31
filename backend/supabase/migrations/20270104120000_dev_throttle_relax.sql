-- 5/minute and 10/hour locked out a normal back and forth, photos count the same
create or replace function public.dev_messages_throttle() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if (select count(*) from public.dev_messages
      where sender_id = new.sender_id and created_at > now() - interval '1 minute') >= 20
     or (select count(*) from public.dev_messages
      where sender_id = new.sender_id and created_at > now() - interval '1 hour') >= 120 then
    raise exception 'slow down';
  end if;
  return new;
end $$;
