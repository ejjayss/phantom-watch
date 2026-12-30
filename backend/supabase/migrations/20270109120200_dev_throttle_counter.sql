-- server owns created_at and the send counter no longer resets when rows are deleted
create table if not exists public.dev_send_quota (
  user_id uuid not null references auth.users (id) on delete cascade,
  window text not null,
  window_start timestamptz not null,
  sent int not null default 0,
  primary key (user_id, window, window_start)
);

alter table public.dev_send_quota enable row level security;
revoke all on table public.dev_send_quota from anon, authenticated;

create or replace function public.dev_messages_throttle() returns trigger
language plpgsql security definer set search_path = public as $$
declare
  m_count int;
  h_count int;
  m_start timestamptz := date_trunc('minute', now());
  h_start timestamptz := date_trunc('hour', now());
begin
  new.created_at := now();
  if public.is_developer() then return new; end if;

  insert into public.dev_send_quota (user_id, window, window_start, sent)
    values (new.sender_id, 'minute', m_start, 1)
    on conflict (user_id, window, window_start) do update
      set sent = public.dev_send_quota.sent + 1
    returning sent into m_count;
  if m_count > 30 then raise exception 'slow down'; end if;

  insert into public.dev_send_quota (user_id, window, window_start, sent)
    values (new.sender_id, 'hour', h_start, 1)
    on conflict (user_id, window, window_start) do update
      set sent = public.dev_send_quota.sent + 1
    returning sent into h_count;
  if h_count > 600 then raise exception 'slow down'; end if;

  delete from public.dev_send_quota where window_start < now() - interval '2 hours';
  return new;
end $$;
