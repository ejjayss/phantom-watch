-- a developer photo lives under the dev's uid, the customer whose thread holds it must read it too
drop policy if exists dev_chat_photos_select on storage.objects;
create policy dev_chat_photos_select on storage.objects for select to authenticated
  using (
    bucket_id = 'dev-chat-photos' and (
      (storage.foldername(name))[1] = auth.uid()::text
      or public.is_developer()
      or exists (
        select 1 from public.dev_messages m
        where m.thread_user_id = auth.uid() and m.image_path = name
      )
    )
  );
