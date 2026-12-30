-- one row per conversation, the inbox was scanning the newest 1000 messages and losing old threads
create or replace function public.dev_threads() returns table (
  thread_user_id uuid,
  display_name text,
  handle text,
  avatar_key text,
  body text,
  has_image boolean,
  has_logs boolean,
  last_at timestamptz,
  unread int
)
language sql security definer set search_path = public as $$
  select t.thread_user_id, p.display_name, p.handle, p.avatar_key,
         t.body, t.image_path is not null, t.logs is not null, t.created_at,
         (select count(*)::int from public.dev_messages u
           where u.thread_user_id = t.thread_user_id
             and u.read_at is null and u.sender_id <> auth.uid())
    from (
      select distinct on (thread_user_id) *
        from public.dev_messages
       order by thread_user_id, created_at desc
    ) t
    left join public.profiles p on p.user_id = t.thread_user_id
   where public.is_developer()
   order by t.created_at desc
$$;

revoke all on function public.dev_threads() from public, anon;
grant execute on function public.dev_threads() to authenticated;
