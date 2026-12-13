  async function zee(ctx) {
    var cfg = ctx.cfg || {};
    var api = cfg.api || 'https://core.vidzee.wtf';
    var origin = cfg.origin || 'https://player.vidzee.wtf';
    var path = ctx.kind === 'movie'
      ? '/streams/movie/' + ctx.tmdbId
      : '/streams/tv/' + ctx.tmdbId + '/' + ctx.season + '/' + ctx.episode;
    var body = await get(api + path + '?s=' + (cfg.source || 'dcloud') + '&e=0', origin + '/');
    if (body === null) return empty();
    var url = '';
    try { url = JSON.parse(body).url || ''; } catch (e) {}
    if (url.indexOf('http') !== 0) return empty();
    var f = fmt(url, true, 'zee-dcloud-auto', 0);
    f.referer = origin + '/';
    return { formats: [f], subs: [] };
  }

