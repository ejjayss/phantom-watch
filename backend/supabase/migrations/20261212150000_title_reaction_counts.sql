-- title reactions: return per reaction counts and the reactor list for the player sheet
drop function if exists public.cast_vote(text, integer, smallint);
drop function if exists public.title_stats(text, integer);

create function public.title_stats(p_kind text, p_tmdb integer)
returns table (likes integer, dislikes integer, mine integer, reactions jsonb)
language sql stable security definer set search_path = public as $$
  select
    (select count(*) from votes v
      where v.kind = p_kind and v.tmdb_id = p_tmdb and v.value > 0)::int,
    (select count(*) from votes v
      where v.kind = p_kind and v.tmdb_id = p_tmdb and v.value < 0)::int,
    coalesce((select v.value from votes v
      where v.user_id = auth.uid() and v.kind = p_kind and v.tmdb_id = p_tmdb), 0)::int,
    coalesce((
      select jsonb_agg(row_to_json(t)::jsonb order by t.n desc, t.v)
      from (
        select v.value as v, count(*)::int as n
        from votes v
        where v.kind = p_kind and v.tmdb_id = p_tmdb and v.value between 2 and 8
        group by v.value
      ) t
    ), '[]'::jsonb);
$$;

create function public.cast_vote(p_kind text, p_tmdb integer, p_value smallint)
returns table (likes integer, dislikes integer, mine integer, reactions jsonb)
language plpgsql security definer set search_path = public as $$
declare
  uid uuid := auth.uid();
  cur smallint;
begin
  if uid is null then raise exception 'auth required'; end if;
  if p_value not between -1 and 8 then raise exception 'bad vote'; end if;

  select v.value into cur from votes v
    where v.user_id = uid and v.kind = p_kind and v.tmdb_id = p_tmdb;

  if cur = p_value then
    delete from votes where user_id = uid and kind = p_kind and tmdb_id = p_tmdb;
  elsif cur is null then
    insert into votes (user_id, kind, tmdb_id, value) values (uid, p_kind, p_tmdb, p_value);
  else
    update votes set value = p_value
      where user_id = uid and kind = p_kind and tmdb_id = p_tmdb;
  end if;

  return query select * from public.title_stats(p_kind, p_tmdb);
end $$;

create function public.title_reactors(p_kind text, p_tmdb integer)
returns table (user_id uuid, value smallint, created_at timestamptz)
language sql stable security definer set search_path = public as $$
  select v.user_id, v.value, v.created_at
  from votes v
  where v.kind = p_kind and v.tmdb_id = p_tmdb and v.value between 2 and 8
  order by v.created_at desc
  limit 200;
$$;

revoke all on function public.title_stats(text, integer) from public, anon;
revoke all on function public.cast_vote(text, integer, smallint) from public, anon;
revoke all on function public.title_reactors(text, integer) from public, anon;
grant execute on function public.title_stats(text, integer) to authenticated;
grant execute on function public.cast_vote(text, integer, smallint) to authenticated;
grant execute on function public.title_reactors(text, integer) to authenticated;
