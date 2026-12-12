  var STREAM_L = [1116352408, 1899447441, 3049323471, 3921009573, 961987163, 1508970993,
    2453635748, 2870763221, 3624381080, 310598401, 607225278, 1426881987, 1925078388,
    2162078206, 2614888103, 3248222580];
  var STREAM_U = [109, 118, 109, 49];
  function streamMix(e) {
    e = e >>> 0;
    e ^= e >>> 16;
    e = Math.imul(e, 2246822507) >>> 0;
    e ^= e >>> 13;
    e = Math.imul(e, 3266489909) >>> 0;
    return (e ^ (e >>> 16)) >>> 0;
  }
  function streamRot(e, t) {
    t &= 31;
    if (t === 0) return e >>> 0;
    return ((e << t) | (e >>> (32 - t))) >>> 0;
  }
  function streamFnv(s) {
    var h = 2166136261;
    for (var i = 0; i < s.length; i++) h = Math.imul(h ^ s.charCodeAt(i), 16777619) >>> 0;
    return streamMix(h);
  }
  function streamState(seed, mediaId) {
    var t = streamMix(streamFnv(seed) ^ streamMix((mediaId >>> 0) ^ 2654435769)) >>> 0;
    var a = Array(61);
    for (var i = 0; i < 8; i++) {
      var t2 = t % 61;
      t = streamRot((t + 2654435769) >>> 0, 7 + (7 & i));
      a[t2] = (t ^ streamMix(t)) >>> 0;
      t = streamMix((t + t2) >>> 0);
    }
    return { S: a, acc: streamMix(2779096485 ^ t) >>> 0 };
  }
  function streamStep(st, n) {
    var d = st.acc % 61;
    var i = st.S[d] >>> 0;
    var s = (i ^ Math.imul(2654435769, n + 1)) >>> 0;
    // sparse S slots flip the xor term, player parity matters here
    var r = d in st.S ? -1 : 0, l = (((st.acc ^ s) >>> 0) | ((st.acc & s & r) >>> 0)) >>> 0;
    var lv = (streamRot((l + st.acc) >>> 0, 31 & d) ^ streamRot(st.acc, 31 & Math.imul(d, 7))) >>> 0;
    var nv = streamMix((lv + 2654435769) >>> 0);
    st.S[d] = nv >>> 0;
    st.acc = nv >>> 0;
    return nv >>> 0;
  }
  function b64e(str) {
    var t = str.replace(/-/g, '+').replace(/_/g, '/');
    while (t.length % 4) t += '=';
    return Uint8Array.from(atob(t), function (ch) { return ch.charCodeAt(0); });
  }
  function streamDecrypt(body, seed, mediaId) {
    var raw = b64e(body);
    var st = streamState(seed, mediaId);
    var ks = new Uint8Array(raw.length);
    var n = 0;
    for (var off = 0; off < raw.length;) {
      var t = streamStep(st, n++);
      for (var k = 0; k < 4 && off < raw.length; k++, off++) ks[off] = (t >>> (k * 8)) & 255;
    }
    for (var i = 0; i < raw.length; i++) raw[i] ^= ks[i];
    for (var j = 0; j < STREAM_U.length; j++) if (raw[j] !== STREAM_U[j]) return null;
    return new TextDecoder().decode(raw.subarray(STREAM_U.length));
  }

  async function videasy(ctx) {
    var cfg = ctx.cfg || {};
    var api = (cfg.api || 'https://api.wecollege.net').replace(/\/+$/, '');
    var player = (cfg.player || 'https://www.vidy.st').replace(/\/+$/, '');
    var cities = cfg.cities && cfg.cities.length ? cfg.cities : ['miami', 'boise'];
    var title = ctx.title || '';
    if (!title) return skipped();
    var isTv = ctx.kind === 'tv';
    var ref = player + '/';
    var hdrs = {
      'Origin': ref,
      'Accept': '*/*',
      'Accept-Language': 'en-US,en;q=0.9',
      'sec-fetch-mode': 'cors',
      'sec-fetch-site': 'cross-site',
      'sec-fetch-dest': 'empty',
      'sec-ch-ua': '"Chromium";v="126", "Not.A/Brand";v="24"',
      'sec-ch-ua-mobile': '?1',
      'sec-ch-ua-platform': '"Android"',
    };
    var seedR = await http({ url: api + '/seed?mediaId=' + ctx.tmdbId, referer: ref, timeout: 8, headers: hdrs });
    var seed = '';
    var seedErr = '';
    if (seedR && !seedR.error && seedR.code === 200) {
      try { seed = JSON.parse(seedR.body).seed || ''; } catch (e) { seedErr = 'json'; }
    } else {
      seedErr = String((seedR && seedR.code) || (seedR && seedR.error) || 'none');
    }
    pw.log('videasy seed ' + (seed ? 'ok' : 'fail ' + seedErr));
    if (!seed) return empty();
    var qs = '?title=' + encodeURIComponent(title) +
      '&mediaType=' + (isTv ? 'tv' : 'movie') +
      '&year=' + (ctx.year || '') +
      '&episodeId=' + (isTv ? (ctx.episode || 1) : 1) +
      '&seasonId=' + (isTv ? (ctx.season || 1) : 1) +
      '&tmdbId=' + ctx.tmdbId +
      '&imdbId=' + encodeURIComponent(ctx.imdb || '') +
      '&enc=2&seed=' + seed;
    for (var i = 0; i < cities.length; i++) {
      var r = await http({ url: api + '/' + cities[i] + '/sources' + qs, referer: ref, timeout: 12, headers: hdrs });
      pw.log('videasy ' + cities[i] + ' ' + String((r && r.code) || (r && r.error) || 'none'));
      if (!r || r.error || r.code !== 200) continue;
      var pt = streamDecrypt(String(r.body || ''), seed, Number(ctx.tmdbId));
      if (!pt) continue;
      var root;
      try { root = JSON.parse(pt); } catch (e) { continue; }
      var subs = [];
      (root.subtitles || []).forEach(function (s) {
        var u = s && s.url || '';
        if (u.indexOf('http') !== 0) return;
        var l = String(s.lang || '').toLowerCase();
        if (l === 'eng') subs.push({ label: 'English', url: u, src: 'videasy' });
        else if (l === 'eng (forced)') subs.push({ label: 'English (forced)', url: u, src: 'videasy' });
      });
      var enSubs = subs.length > 0;
      var formats = [];
      (root.sources || []).forEach(function (s) {
        var u = typeof s === 'string' ? s : (s && s.url) || '';
        if (u.indexOf('http') !== 0) return;
        var q = String((s && s.quality) || '');
        var m = /(\d{3,4})p/i.exec(q);
        var h = /4k|2160/i.test(q) ? 2160 : (m ? parseInt(m[1], 10) : 0);
        var f = fmt(u, /\.m3u8|hls/i.test(u), 'videasy-' + (h ? h + 'p' : 'auto'), h);
        f.referer = ref;
        f.enSubs = enSubs;
        formats.push(f);
      });
      if (formats.length) {
        formats.sort(function (a, b) { return b.height - a.height; });
        return { formats: formats, subs: subs };
      }
    }
    return empty();
  }

