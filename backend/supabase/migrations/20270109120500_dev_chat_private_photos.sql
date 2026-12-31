-- chat photos leave the public comment bucket, only the owner and the dev may read them
insert into storage.buckets (id, name, public)
values ('dev-chat-photos', 'dev-chat-photos', false)
on conflict (id) do update set public = false;

drop policy if exists dev_chat_photos_insert on storage.objects;
create policy dev_chat_photos_insert on storage.objects for insert to authenticated
  with check (
    bucket_id = 'dev-chat-photos' and (storage.foldername(name))[1] = auth.uid()::text
  );

drop policy if exists dev_chat_photos_select on storage.objects;
create policy dev_chat_photos_select on storage.objects for select to authenticated
  using (
    bucket_id = 'dev-chat-photos'
    and ((storage.foldername(name))[1] = auth.uid()::text or public.is_developer())
  );

drop policy if exists dev_chat_photos_delete on storage.objects;
create policy dev_chat_photos_delete on storage.objects for delete to authenticated
  using (
    bucket_id = 'dev-chat-photos'
    and ((storage.foldername(name))[1] = auth.uid()::text or public.is_developer())
  );
