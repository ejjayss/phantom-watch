  async function vidlink(ctx) {
    var cfg = ctx.cfg || {}, api = cfg.api || 'https://vidlink.pro/api/b';
    var encUrl = cfg.enc || 'https://enc-dec.app/api/enc-vidlink?text=', referer = cfg.referer || 'https://vidlink.pro/';
    var encBody = await get(encUrl + ctx.tmdbId, referer, 8), enc = '';
    if (encBody !== null) { try { enc = JSON.parse(encBody).result || ''; } catch (e) {} }
    if (!enc) return empty();
    var path = ctx.kind === 'movie' ? 'movie/' + enc : 'tv/' + enc + '/' + ctx.season + '/' + ctx.episode;
    function usable(u) { return typeof u === 'string' && u.indexOf('http') === 0 && !/\s/.test(u) && u.indexOf('fzmovies') < 0; }
    async function fetchStream(env) {
      var headers = env ? { 'Origin': 'https://vidlink.pro', 'X-Playback-Environment': env } : null;
      var body = await get(api + '/' + path, referer, 10, headers);
      if (body === null) return null;
      try { return (JSON.parse(body) || {}).stream || null; } catch (e) { return null; }
    }
    function parse(stream) {
      if (!stream) return { formats: [], subs: [] };
      var subs = [];
      (stream.captions || []).forEach(function (o) {
        var u = o.url || '';
        if (u.indexOf('http') === 0) subs.push({ label: o.language || 'Unknown', url: u, src: 'vidlink' });
      });
      var enSubs = subs.some(function (s) { return s.label.toLowerCase() === 'english'; });
      var formats = [], q = stream.qualities || {};
      Object.keys(q).forEach(function (key) {
        var u = (q[key] && q[key].url) || '';
        if (!usable(u)) return;
        var h = parseInt(key, 10) || 0, f = fmt(u, false, 'vidlink-' + (h > 0 ? h + 'p' : 'src'), h);
        f.headers = { 'User-Agent': 'okhttp/4.12.0' }; f.enSubs = enSubs; formats.push(f);
      });
      if (!formats.length && usable(stream.playlist)) {
        var headers = { 'User-Agent': 'okhttp/4.12.0' }, ph = stream.playlistHeaders || {};
        Object.keys(ph).forEach(function (k) { if (typeof ph[k] === 'string') headers[k] = ph[k]; });
        var m = /_(\d{3,4})_/.exec(stream.playlist), dh = m ? parseInt(m[1], 10) : 0;
        var df = fmt(stream.playlist, false, 'vidlink-' + (dh > 0 ? dh + 'p' : 'dash'), dh);
        df.headers = headers; df.enSubs = enSubs; formats.push(df);
      }
      formats.sort(function (a, b) { return b.height - a.height; });
      return { formats: formats, subs: subs };
    }
    var out = parse(await fetchStream('')); if (!out.formats.length) out = parse(await fetchStream('dash-hevc'));
    return out;
  }
