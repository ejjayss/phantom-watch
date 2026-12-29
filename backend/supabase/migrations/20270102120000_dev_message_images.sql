-- photos in the developer thread, stored in the comment-images bucket under the
-- sender's own folder so the existing storage policies cover them

alter table public.dev_messages
  add column if not exists image_path text,
  add column if not exists image_w int,
  add column if not exists image_h int;

alter table public.dev_messages drop constraint if exists dev_messages_body_check;
alter table public.dev_messages
  add constraint dev_messages_body_check
  check (
    char_length(btrim(body)) <= 1000
    and (char_length(btrim(body)) >= 1 or image_path is not null)
  );
