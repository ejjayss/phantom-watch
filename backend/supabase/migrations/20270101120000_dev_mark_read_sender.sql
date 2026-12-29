-- a reader only marks the other side's rows, else the sender's own message reads
-- back as seen the moment they open the thread
create or replace function public.dev_messages_mark_read(p_thread uuid) returns void
language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then raise exception 'auth required'; end if;
  if auth.uid() <> p_thread and not public.is_developer() then raise exception 'forbidden'; end if;
  update public.dev_messages set read_at = now()
    where thread_user_id = p_thread and read_at is null and sender_id <> auth.uid();
end $$;
