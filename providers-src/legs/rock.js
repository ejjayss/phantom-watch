  function hexBytes(hex) {
    var c = hex.trim();
    var out = new Uint8Array(c.length >> 1);
    for (var i = 0; i < out.length; i++) out[i] = parseInt(c.substring(i * 2, i * 2 + 2), 16);
    return out;
  }

  function b64url(s) {
    s = s.trim().replace(/-/g, '+').replace(/_/g, '/');
    while (s.length % 4) s += '=';
    return Uint8Array.from(atob(s), function (ch) { return ch.charCodeAt(0); });
  }

  async function rockDecrypt(enc, keyHex) {
    var raw = b64url(enc);
    var key = await crypto.subtle.importKey('raw', hexBytes(keyHex).slice(0, 32), { name: 'AES-GCM' }, false, ['decrypt']);
    var pt = await crypto.subtle.decrypt({ name: 'AES-GCM', iv: raw.slice(0, 12), tagLength: 128 }, key, raw.slice(12));
    return new TextDecoder().decode(pt);
  }

  async function imdbDigits(ctx) {
    if (ctx.imdb) return String(ctx.imdb).replace(/^tt/, '');
    if (!ctx.tmdbKey) return '';
    var base = ctx.tmdbBase || 'https://api.themoviedb.org/3';
    var path = (ctx.kind === 'movie' ? 'movie' : 'tv') + '/' + ctx.tmdbId + (ctx.kind === 'movie' ? '' : '/external_ids');
    var body = await get(base + '/' + path + '?api_key=' + encodeURIComponent(ctx.tmdbKey), '', 8);
    try { return ((JSON.parse(body).imdb_id || '').match(/\d+/) || [''])[0]; } catch (e) { return ''; }
  }

  async function getRange(url, referer, timeout) {
    var r = await http({ url: url, referer: referer, timeout: timeout || 8 });
    return r && r.code >= 200 && r.code < 300 ? r.body : null;
  }

  function rockFmt(c, url, isHls, label, height) {
    var f = fmt(url, isHls, label, height);
    f.english = c.english;
    return f;
  }

  async function probeRock(c, referer) {
    if (c.type === 'mp4' && c.url.indexOf('.m3u8') < 0) {
      return [rockFmt(c, c.url, false, 'rock-' + c.name, 1080)];
    }
    var text = await getRange(c.url, referer);
    if (text === null || text.indexOf('#EXTM3U') < 0) {
      if (c.url.indexOf('.mp4') >= 0) return [rockFmt(c, c.url, false, 'rock-' + c.name, 1080)];
      return [];
    }
    if (text.indexOf('#EXT-X-STREAM-INF') < 0) {
      return [rockFmt(c, c.url, true, 'rock-' + c.name, 0)];
    }
    return masterVariants(text, c.url).map(function (v) {
      return rockFmt(c, v.url, true, 'rock-' + c.name + '-' + v.label, v.height);
    });
  }

  async function rock(ctx) {
    var cfg = ctx.cfg || {};
    var api = (cfg.api || 'https://vidrock.net/api').replace(/\/+$/, '');
    var referer = cfg.referer || 'https://vidrock.net/';
    var key = cfg.key || '7f3e9c2a8b5d1f4e6a9c3b7d2e5f8a1c4b6d9e2f5a8c1b4d7e9f2a5c8b1d4e7f';
    var names = cfg.candidates && cfg.candidates.length ? cfg.candidates : ['flix', 'hind', 'telugu', 'tamil', 'hindi'];
    var movie = ctx.kind === 'movie';
    var path = movie ? 'movie/' + ctx.tmdbId : 'tv/' + ctx.tmdbId + '/' + ctx.season + '/' + ctx.episode;
    var body = await get(api + '/' + path, referer);
    if (body === null) return { formats: [], subs: [] };
    var obj;
    try { obj = JSON.parse(body); } catch (e) { return { formats: [], subs: [] }; }
    var keys = [];
    names.forEach(function (n) { keys.push(n, n + '_dub', n + '_sub'); });
    var uniq = [];
    Object.keys(obj).concat(keys).forEach(function (n) { if (uniq.indexOf(n) < 0) uniq.push(n); });
    var cands = [];
    uniq.slice(0, 6).forEach(function (name) {
      var e = obj[name];
      if (!e || typeof e !== 'object') return;
      var enc = e.url || '';
      if (!enc) return;
      cands.push({ name: name, enc: enc, type: e.type || '', lang: e.language || '' });
    });
    var out = await Promise.all(cands.map(async function (c) {
      var url;
      try { url = await rockDecrypt(c.enc, key); } catch (e) { return []; }
      if (url.indexOf('http') !== 0) return [];
      var english = !c.lang || c.lang.toLowerCase().indexOf('english') === 0;
      return probeRock({ name: c.name, url: url, type: c.type, english: english }, referer);
    }));
    var formats = [];
    out.forEach(function (list) { formats = formats.concat(list); });
    formats.sort(function (a, b) { return b.height - a.height; });
    formats.forEach(function (f) { f.referer = referer; });
    return { formats: formats, subs: [] };
  }

