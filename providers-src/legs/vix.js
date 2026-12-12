  async function vix(ctx) {
    var cfg = ctx.cfg || {};
    var site = cfg.site || 'https://vixsrc.to';
    var referer = site + '/';
    var api = ctx.kind === 'movie'
      ? site + '/api/movie/' + ctx.tmdbId
      : site + '/api/tv/' + ctx.tmdbId + '/' + ctx.season + '/' + ctx.episode;
    var body = await getRange(api, referer);
    if (body === null) return empty();
    var src = '';
    try { src = JSON.parse(body).src || ''; } catch (e) {}
    if (src.indexOf('/embed/') !== 0) return empty();
    var page = await raw(site + src, referer, 8);
    if (page === null) return empty();
    var token = /['"]token['"]:\s?['"]([^'"]*)['"]/.exec(page);
    var expires = /['"]expires['"]:\s?['"]([^'"]*)['"]/.exec(page);
    var pageUrl = /url:\s?['"]([^'"]*)['"]/.exec(page);
    if (!token || !expires || !pageUrl) return empty();
    if (!token[1] || !expires[1] || !pageUrl[1]) return empty();
    var base;
    try { base = new URL(pageUrl[1]); } catch (e) { return empty(); }
    var q = base.search ? base.search.slice(1) + '&' : '';
    var master = base.protocol + '//' + base.host + base.pathname + '.m3u8?' + q +
      'token=' + token[1] + '&expires=' + expires[1];
    var manifest = await raw(master, referer, 8);
    if (manifest === null) return empty();
    var rungs = masterVariants(manifest, master).map(function (v) {
      var f = fmt(v.url, true, 'vix-' + v.label, v.height);
      return f;
    });
    if (!rungs.length) return empty();
    var e = enRenditions(manifest);
    var auto = fmt(master, true, 'vix-auto', maxHeight(rungs));
    auto.referer = referer;
    auto.enSubs = e.subs;
    auto.enAudio = e.audio;
    // bare rung is video only here, vixsrc keeps sound in separate rendition
    var splitAudio = /#EXT-X-MEDIA:[^\r\n]*TYPE=AUDIO/.test(manifest);
    return { formats: splitAudio ? [auto] : [auto].concat(rungs), subs: [] };
  }

