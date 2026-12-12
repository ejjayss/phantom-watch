-- developer badge: role lives on profiles, users cannot write it themselves
alter table public.profiles
  add column if not exists role text not null default 'user';

alter table public.profiles
  drop constraint if exists profiles_role_check,
  add constraint profiles_role_check check (role in ('user', 'developer'));

create or replace function public.enforce_profile_role()
returns trigger
language plpgsql security definer set search_path = public, auth as $$
begin
  if coalesce(auth.role(), '') = 'authenticated' then
    if TG_OP = 'INSERT' then
      new.role := 'user';
    elsif TG_OP = 'UPDATE' then
      new.role := old.role;
    end if;
  end if;
  return new;
end $$;
revoke all on function public.enforce_profile_role() from public, anon, authenticated;
drop trigger if exists profiles_enforce_role on public.profiles;
create trigger profiles_enforce_role before insert or update on public.profiles
  for each row execute function public.enforce_profile_role();
