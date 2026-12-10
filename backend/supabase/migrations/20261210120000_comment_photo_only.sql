-- photo-only comments: body may be empty when an image is attached
alter table public.comments
  add column if not exists image_path text;
alter table public.comments
  drop constraint if exists comments_body_check,
  add constraint comments_body_check check (
    char_length(btrim(body)) between 0 and 500
    and (image_path is not null or char_length(btrim(body)) >= 1)
  );
drop policy if exists comments_insert on public.comments;
create policy comments_insert on public.comments for insert to authenticated
  with check (
    auth.uid() = user_id and
    kind in ('movie', 'tv') and tmdb_id > 0 and
    char_length(btrim(body)) between 0 and 500 and
    (image_path is not null or char_length(btrim(body)) >= 1)
  );
create or replace function public.enforce_comment_write()
returns trigger
language plpgsql security definer set search_path = public, auth as $$
declare
  uid uuid := auth.uid();
  recent_count integer;
  last_post timestamptz;
begin
  if uid is null or new.user_id is distinct from uid then
    raise exception 'auth required';
  end if;
  if new.kind not in ('movie', 'tv') or new.tmdb_id <= 0 then
    raise exception 'invalid title';
  end if;
  if char_length(btrim(new.body)) > 500 or (new.image_path is null and char_length(btrim(new.body)) < 1) then
    raise exception 'comment must be 1 to 500 characters';
  end if;

  perform pg_advisory_xact_lock(hashtextextended(uid::text, 0));
  select count(*)::integer, max(created_at)
    into recent_count, last_post
    from public.comments
    where user_id = uid and created_at > now() - interval '1 hour';
  if recent_count >= 10 then raise exception 'comment rate limit'; end if;
  if last_post is not null and last_post > now() - interval '10 seconds' then
    raise exception 'please wait before posting again';
  end if;

  if new.parent_id is not null and not exists (
    select 1 from public.comments parent
    where parent.id = new.parent_id
      and parent.kind = new.kind
      and parent.tmdb_id = new.tmdb_id
      and parent.parent_id is null
      and parent.moderation_status = 'visible'
      and not parent.hidden
  ) then
    raise exception 'invalid reply target';
  end if;

  new.hidden := false;
  new.report_count := 0;
  new.moderation_status := 'visible';
  return new;
end $$;
revoke all on function public.enforce_comment_write() from public, anon, authenticated;
drop trigger if exists comments_enforce_write on public.comments;
create trigger comments_enforce_write before insert on public.comments
  for each row execute function public.enforce_comment_write();
