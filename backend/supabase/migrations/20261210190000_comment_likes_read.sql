-- realtime reactions: subscribers must be able to read reaction rows, rows only carry user, comment and value
drop policy if exists comment_likes_own on public.comment_likes;
drop policy if exists comment_likes_read on public.comment_likes;
create policy comment_likes_read on public.comment_likes for select to authenticated
  using (true);
