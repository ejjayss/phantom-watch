-- realtime reactions: publish the votes table and return top reaction types per comment
alter table public.comment_likes replica identity full;

do $$
begin
  if not exists (
    select 1 from pg_publication_tables
    where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = 'comment_likes'
  ) then
    alter publication supabase_realtime add table public.comment_likes;
  end if;
end $$;

drop function if exists public.comment_stats(text, integer);
create function public.comment_stats(p_kind text, p_tmdb integer)
returns table (comment_id bigint, likes integer, dislikes integer, mine integer, top_reactions jsonb)
language sql stable security definer set search_path = public as $$
  select
    c.id,
    (select count(*) from comment_likes l where l.comment_id = c.id and l.value > 0)::int,
    (select count(*) from comment_likes l where l.comment_id = c.id and l.value < 0)::int,
    coalesce((select l.value from comment_likes l
      where l.user_id = auth.uid() and l.comment_id = c.id), 0)::int,
    coalesce((
      select jsonb_agg(row_to_json(t)::jsonb order by t.n desc, t.v)
      from (
        select l.value as v, count(*)::int as n
        from comment_likes l
        where l.comment_id = c.id and l.value between 2 and 8
        group by l.value
        order by count(*) desc, l.value
        limit 3
      ) t
    ), '[]'::jsonb)
  from comments c
  where c.kind = p_kind and c.tmdb_id = p_tmdb and not c.hidden;
$$;

revoke all on function public.comment_stats(text, integer) from public, anon;
grant execute on function public.comment_stats(text, integer) to authenticated;
