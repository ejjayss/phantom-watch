-- the send trigger prunes expired quota rows, window_start was not indexed
create index if not exists dev_send_quota_window on public.dev_send_quota (window_start);
