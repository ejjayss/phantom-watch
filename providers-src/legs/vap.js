  async function vap(ctx) {
    if (pwSkip('vap', ctx)) return skipped();
    if (!ctx.imdb) return empty();
    var cfg = ctx.cfg || {};
    var api = cfg.api || 'https://streamdata.vaplayer.ru/api.php';
    var origin = cfg.origin || 'https://nextgencloudfabric.com';
    var movie = ctx.kind === 'movie';
    var query = movie
      ? 'imdb=' + ctx.imdb + '&type=movie'
      : 'imdb=' + ctx.imdb + '&type=tv&season=' + ctx.season + '&episode=' + ctx.episode;
    var referer = movie
      ? origin + '/embed/movie/' + ctx.imdb
      : origin + '/embed/tv/' + ctx.imdb + '/' + ctx.season + '/' + ctx.episode;
    var body = await get(api + '?' + query, referer, 10);
    if (body === null) return empty();
    var master = '';
    try {
      var urls = JSON.parse(body).data.stream_urls;
      master = urls[0] || '';
    } catch (e) {}
    if (!master || master.indexOf('http') !== 0) return empty();
    var manifest = await raw(master, origin + '/', 8);
    if (manifest === null || manifest.indexOf('#EXTM3U') < 0) return empty();
    var e = enRenditions(manifest);
    var rungs = masterVariants(manifest, master).map(function (v) {
      var f = fmt(v.url, true, 'vap-' + v.label, v.height);
      f.referer = origin + '/';
      return f;
    });
    var auto = fmt(master, true, 'vap-auto', maxHeight(rungs));
    auto.referer = origin + '/';
    auto.enSubs = e.subs;
    auto.enAudio = e.audio;
    return { formats: [auto].concat(rungs), subs: [] };
  }

