-- own-message edits and deletes in the developer thread
alter table public.dev_messages
  add column if not exists edited_at timestamptz;

drop policy if exists dev_messages_update_own on public.dev_messages;
create policy dev_messages_update_own on public.dev_messages for update to authenticated
  using (sender_id = auth.uid())
  with check (sender_id = auth.uid());

drop policy if exists dev_messages_delete_own on public.dev_messages;
create policy dev_messages_delete_own on public.dev_messages for delete to authenticated
  using (sender_id = auth.uid() or public.is_developer());

create or replace function public.enforce_dev_message_edit() returns trigger
language plpgsql security definer set search_path = public, auth as $$
begin
  if auth.uid() is distinct from old.sender_id then
    return new;
  end if;
  if new.sender_id is distinct from old.sender_id
     or new.thread_user_id is distinct from old.thread_user_id
     or new.created_at is distinct from old.created_at
     or new.read_at is distinct from old.read_at
     or new.logs is distinct from old.logs
     or new.image_path is distinct from old.image_path
     or new.reply_to_id is distinct from old.reply_to_id
     or new.reply_quote is distinct from old.reply_quote then
    raise exception 'only body may be edited';
  end if;
  if char_length(btrim(new.body)) > 1000
     or (new.image_path is null and char_length(btrim(new.body)) < 1) then
    raise exception 'message must be 1 to 1000 characters';
  end if;
  new.edited_at := now();
  return new;
end $$;
revoke all on function public.enforce_dev_message_edit() from public, anon, authenticated;
drop trigger if exists dev_messages_enforce_edit on public.dev_messages;
create trigger dev_messages_enforce_edit before update on public.dev_messages
  for each row execute function public.enforce_dev_message_edit();
