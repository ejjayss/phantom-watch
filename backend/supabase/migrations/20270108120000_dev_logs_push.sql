-- let a user refresh the thread logs without having to send a message

create or replace function public.dev_logs_push(p_logs text) returns void
language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then
    raise exception 'no auth';
  end if;
  if p_logs is null or char_length(p_logs) < 1 or char_length(p_logs) > 40000 then
    raise exception 'bad logs';
  end if;
  if exists (select 1 from public.dev_thread_logs
             where thread_user_id = auth.uid() and updated_at > now() - interval '30 seconds') then
    raise exception 'slow down';
  end if;
  insert into public.dev_thread_logs (thread_user_id, logs, updated_at)
  values (auth.uid(), p_logs, now())
  on conflict (thread_user_id) do update
    set logs = excluded.logs, updated_at = excluded.updated_at;
end $$;

revoke all on function public.dev_logs_push(text) from public, anon;
grant execute on function public.dev_logs_push(text) to authenticated;

do $$
begin
  if not exists (select 1 from pg_publication_tables
                 where pubname = 'supabase_realtime' and schemaname = 'public'
                   and tablename = 'dev_thread_logs') then
    alter publication supabase_realtime add table public.dev_thread_logs;
  end if;
end $$;
