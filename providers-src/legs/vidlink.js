  async function vidlink(ctx) {
    var cfg = ctx.cfg || {};
    var api = cfg.api || 'https://vidlink.pro/api/b';
    var encUrl = cfg.enc || 'https://enc-dec.app/api/enc-vidlink?text=';
    var referer = cfg.referer || 'https://vidlink.pro/';
    var encBody = await get(encUrl + ctx.tmdbId, referer, 8);
    var enc = '';
    if (encBody !== null) {
      try { enc = JSON.parse(encBody).result || ''; } catch (e) {}
    }
    if (!enc) return empty();
    var path = ctx.kind === 'movie'
      ? 'movie/' + enc
      : 'tv/' + enc + '/' + ctx.season + '/' + ctx.episode;
    var body = await get(api + '/' + path, referer, 10);
    if (body === null) return empty();
    var stream;
    try { stream = JSON.parse(body).stream; } catch (e) {}
    if (!stream) return empty();
    var subs = [];
    (stream.captions || []).forEach(function (o) {
      var u = o.url || '';
      if (u.indexOf('http') === 0) subs.push({ label: o.language || 'Unknown', url: u, src: 'vidlink' });
    });
    var enSubs = subs.some(function (s) { return s.label.toLowerCase() === 'english'; });
    var formats = [];
    var q = stream.qualities || {};
    Object.keys(q).forEach(function (key) {
      var u = (q[key] && q[key].url) || '';
      if (u.indexOf('http') !== 0) return;
      var h = parseInt(key, 10);
      if (isNaN(h)) h = 0;
      var f = fmt(u, false, 'vidlink-' + (h > 0 ? h + 'p' : 'src'), h);
      f.headers = { 'User-Agent': 'okhttp/4.12.0' };
      f.enSubs = enSubs;
      formats.push(f);
    });
    formats.sort(function (a, b) { return b.height - a.height; });
    return { formats: formats, subs: subs };
  }

