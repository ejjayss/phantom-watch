  function capVer(u) {
    var m = /(?:%2F|\/)v(\d+)(?:%2F|\/)/i.exec(u);
    return m ? parseInt(m[1], 10) : 0;
  }

  // disabled, captions desynced
  async function love(ctx) {
    var cfg = ctx.cfg || {};
    var api = cfg.api || 'https://api.vidlove.cc';
    var player = cfg.player || 'https://player.vidlove.cc';
    var sources = cfg.sources && cfg.sources.length ? cfg.sources : ['', 'vidapi', 'moviebox', 'dcloud', 'tcloud', 'moviebox2'];
    var movie = ctx.kind === 'movie';
    var base = movie
      ? api + '/movie?id=' + ctx.tmdbId + '&mode=json'
      : api + '/tv?id=' + ctx.tmdbId + '&season=' + ctx.season + '&episode=' + ctx.episode + '&mode=json';
    var embed = movie
      ? player + '/embed/movie/' + ctx.tmdbId
      : player + '/embed/tv/' + ctx.tmdbId + '/' + ctx.season + '/' + ctx.episode;
    var urls = sources.map(function (s) { return s ? base + '&sources=' + s : base; });
    var got = await Promise.all(urls.map(function (u) {
      return get(u, embed, 20, cfg.headers).catch(function () { return null; });
    }));
    var bodies = got.filter(Boolean);
    var formats = [];
    var subs = [];
    var seen = new Set();
    for (var bi = 0; bi < bodies.length; bi++) {
      var root;
      try { root = JSON.parse(bodies[bi]); } catch (e) { continue; }
      var src = root && root.source;
      if (!src) continue;
      var srcUrl = src.url || '';
      if (!srcUrl) continue;
      var tag = src.label || 'love';
      var box = /moviebox/i.test(tag);
      var qualities = src.qualities || [];
      for (var qi = 0; qi < qualities.length; qi++) {
        var u = qualities[qi] && qualities[qi].url || '';
        if (u.indexOf('http') !== 0) continue;
        var m = /(\d{3,4})p/.exec(qualities[qi].quality || '');
        var h = m ? parseInt(m[1], 10) : 0;
        formats.push(fmt(u, u.indexOf('.m3u8') >= 0, 'love-' + tag + '-' + (h > 0 ? h + 'p' : 'src'), box ? -h : h));
      }
      var manifest = src.manifest || '';
      if (manifest.indexOf('#EXTM3U') >= 0 && manifest.indexOf('#EXT-X-STREAM-INF') >= 0) {
        var variants = masterVariants(manifest, srcUrl);
        for (var vi = 0; vi < variants.length; vi++) {
          formats.push(fmt(variants[vi].url, true, 'love-' + tag + '-' + variants[vi].label, box ? -variants[vi].height : variants[vi].height));
        }
      } else if (manifest.indexOf('#EXTM3U') >= 0) {
        formats.push(fmt(srcUrl, true, 'love-' + tag + '-src', 0));
      }
      var subtitles = root.subtitles || [];
      for (var si = 0; si < subtitles.length; si++) {
        var f = subtitles[si] && subtitles[si].file || '';
        var l = (subtitles[si] && subtitles[si].label || '').trim() || 'Unknown';
        if (f.indexOf('http') === 0 && !seen.has(f)) {
          seen.add(f);
          subs.push({ label: l, url: f, src: 'love' });
        }
      }
    }
    if (!subs.length) {
      var capUrl = movie
        ? api + '/subtitles/movie/' + ctx.tmdbId
        : api + '/subtitles/tv/' + ctx.tmdbId + '/' + ctx.season + '/' + ctx.episode;
      var capBody = await get(capUrl, embed, 20, cfg.headers).catch(function () { return null; });
      if (capBody) {
        try {
          (JSON.parse(capBody) || []).forEach(function (c) {
            var u = c && c.file || '';
            if (u.indexOf('http') !== 0 || !/english/i.test(c.label || '') || seen.has(u)) return;
            seen.add(u);
            subs.push({ label: c.label, url: u, src: 'love' });
          });
        } catch (e) {}
      }
    }
    // cache keeps every revision, only newest is retimed for current encode
    subs.sort(function (a, b) { return capVer(b.url) - capVer(a.url); });
    var enSubs = subs.some(function (s) { return /english/i.test(s.label); });
    formats.sort(function (a, b) { return b.height - a.height; });
    formats.forEach(function (f) { f.referer = embed; f.enSubs = enSubs; });
    return { formats: formats, subs: subs };
  }

