alter table public.dev_messages
  add column if not exists reply_to_id bigint references public.dev_messages (id) on delete set null,
  add column if not exists reply_quote text;

create index if not exists dev_messages_reply_idx on public.dev_messages (reply_to_id);
