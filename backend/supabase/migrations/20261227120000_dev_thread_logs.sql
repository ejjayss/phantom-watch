-- keep user log dumps off the message rows and readable only by the developer

create table if not exists public.dev_thread_logs (
  thread_user_id uuid primary key references auth.users (id) on delete cascade,
  logs text not null check (char_length(logs) <= 40000),
  updated_at timestamptz not null default now()
);

alter table public.dev_thread_logs enable row level security;

drop policy if exists dev_thread_logs_read on public.dev_thread_logs;
create policy dev_thread_logs_read on public.dev_thread_logs for select to authenticated
  using (public.is_developer());

insert into public.dev_thread_logs (thread_user_id, logs, updated_at)
select distinct on (thread_user_id) thread_user_id, logs, created_at
from public.dev_messages
where logs is not null and char_length(logs) between 1 and 40000
order by thread_user_id, created_at desc
on conflict (thread_user_id) do update
  set logs = excluded.logs, updated_at = excluded.updated_at;

create or replace function public.dev_messages_store_logs() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  if new.logs is not null then
    insert into public.dev_thread_logs (thread_user_id, logs, updated_at)
    values (new.thread_user_id, new.logs, now())
    on conflict (thread_user_id) do update
      set logs = excluded.logs, updated_at = excluded.updated_at;
    new.logs := null;
  end if;
  return new;
end $$;

drop trigger if exists dev_messages_store_logs on public.dev_messages;
create trigger dev_messages_store_logs before insert on public.dev_messages
  for each row execute function public.dev_messages_store_logs();

update public.dev_messages set logs = null where logs is not null;
