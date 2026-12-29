create table if not exists public.dev_message_reactions (
  message_id bigint not null references public.dev_messages (id) on delete cascade,
  user_id uuid not null references auth.users (id) on delete cascade,
  reaction int not null check (reaction between 0 and 6),
  created_at timestamptz not null default now(),
  primary key (message_id, user_id)
);

alter table public.dev_message_reactions enable row level security;

drop policy if exists dev_reactions_read on public.dev_message_reactions;
create policy dev_reactions_read on public.dev_message_reactions for select to authenticated
  using (exists (
    select 1 from public.dev_messages m
    where m.id = message_id and (m.thread_user_id = auth.uid() or public.is_developer())
  ));

drop policy if exists dev_reactions_own on public.dev_message_reactions;
create policy dev_reactions_own on public.dev_message_reactions for all to authenticated
  using (user_id = auth.uid())
  with check (user_id = auth.uid() and exists (
    select 1 from public.dev_messages m
    where m.id = message_id and (m.thread_user_id = auth.uid() or public.is_developer())
  ));

do $$
begin
  if not exists (select 1 from pg_publication_tables
                 where pubname = 'supabase_realtime' and schemaname = 'public'
                   and tablename = 'dev_message_reactions') then
    alter publication supabase_realtime add table public.dev_message_reactions;
  end if;
end $$;
