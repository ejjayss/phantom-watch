-- comment author names: an explicit profile display name wins over the generated pseudonym
alter table public.profiles
  add column if not exists display_name text;

alter table public.profiles
  drop constraint if exists profiles_display_name_check,
  add constraint profiles_display_name_check check (
    display_name is null or char_length(btrim(display_name)) between 1 and 30
  );
