-- timed claim for push sends: attempts alone lets an overlapping sweep pass
-- the claim check while the first sender is still sending, so notify-push
-- stamps claimed_at and other callers skip rows claimed within 3 minutes

alter table public.notifications
  add column if not exists claimed_at timestamptz;
