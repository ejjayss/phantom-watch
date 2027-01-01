  async function vidora(ctx) {
    var cfg = ctx.cfg || {};
    var referer = cfg.referer || 'https://vidora.ac/';
    var mq = ctx.kind === 'movie' ? 'tmdbId=' + ctx.tmdbId + '&type=movie'
      : 'tmdbId=' + ctx.tmdbId + '&type=tv&seasonId=' + ctx.season + '&episodeId=' + ctx.episode;
    var body = await get((cfg.mbox || 'https://stream.hls.lol/mbox') + '?' + mq, referer, 10);
    if (body === null) return empty();
    var tracks = [];
    try { tracks = (JSON.parse(body) || {}).tracks || []; } catch (e) { return empty(); }
    tracks = tracks.filter(function (t) { return t.url && t.url.indexOf('atlantic.st') === -1; });
    var mk = function (t) {
      var f = fmt(t.url, false, 'vidora-' + (t.quality || 'auto'), parseInt(t.quality, 10) || 0);
      if (t.lang && !/^english$/i.test(t.lang)) f.english = false;
      if (t.mode === 'dub') f.dub = /^english$/i.test(t.lang || '') ? 'English' : (t.lang || 'Dub');
      return f;
    };
    var orig = tracks.filter(function (t) { return t.url && t.mode !== 'dub' && t.mode !== 'sub'; });
    var out = (orig.length ? orig : tracks.filter(function (t) { return t.url; })).map(mk);
    if (orig.length) tracks.forEach(function (t) {
      if (t.url && t.mode === 'dub') { var f = mk(t); f.dub = t.lang || 'Dub'; out.push(f); }
    });
    if (!out.length) return empty();
    // no leg subs here, player matches opensubtitles by file hash for sync
    return { formats: out, subs: [] };
  }

  /** @type {Object<string, LegFn>} */
