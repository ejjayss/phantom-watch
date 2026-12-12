-- own-comment edits: body only, immutable fields frozen, edited_at stamped
alter table public.comments
  add column if not exists edited_at timestamptz;

drop policy if exists comments_update_own on public.comments;
create policy comments_update_own on public.comments for update to authenticated
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

create or replace function public.enforce_comment_edit()
returns trigger
language plpgsql security definer set search_path = public, auth as $$
begin
  if auth.uid() is distinct from old.user_id then
    return new;
  end if;
  if new.user_id is distinct from old.user_id
     or new.kind is distinct from old.kind
     or new.tmdb_id is distinct from old.tmdb_id
     or new.parent_id is distinct from old.parent_id
     or new.created_at is distinct from old.created_at
     or new.hidden is distinct from old.hidden
     or new.report_count is distinct from old.report_count
     or new.moderation_status is distinct from old.moderation_status then
    raise exception 'only body may be edited';
  end if;
  if char_length(btrim(new.body)) > 500 or (new.image_path is null and char_length(btrim(new.body)) < 1) then
    raise exception 'comment must be 1 to 500 characters';
  end if;
  new.edited_at := now();
  return new;
end $$;
revoke all on function public.enforce_comment_edit() from public, anon, authenticated;
drop trigger if exists comments_enforce_edit on public.comments;
create trigger comments_enforce_edit before update on public.comments
  for each row execute function public.enforce_comment_edit();
