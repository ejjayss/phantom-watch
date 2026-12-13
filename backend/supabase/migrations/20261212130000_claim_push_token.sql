-- accounts stranded by a sign in that switched uid before the client started
-- deleting its old registration: the token row stays owned by the anonymous
-- account and the update rule rejects every upsert from the new account. the
-- caller proves device possession by naming the token, the row moves over.
create or replace function public.claim_push_token(p_token text) returns void
language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then raise exception 'auth required'; end if;
  update public.device_tokens
     set user_id = auth.uid(), updated_at = now()
   where token = p_token;
end $$;

revoke all on function public.claim_push_token(text) from public, anon;
grant execute on function public.claim_push_token(text) to authenticated;
