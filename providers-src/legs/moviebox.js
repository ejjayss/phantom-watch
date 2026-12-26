  async function moviebox(ctx) {
    var cfg = ctx.cfg || {};
    var h5 = (cfg.h5 || 'https://h5.aoneroom.com').replace(/\/+$/, '');
    var api = (cfg.api || 'https://h5-api.aoneroom.com').replace(/\/+$/, '');
    var ua = 'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36';
    var base = { 'User-Agent': ua, Accept: 'application/json', 'X-No-High-Risk-Restrict': '1' };
    function norm(s) {
      return String(s || '').toLowerCase().replace(/\[[^\]]*\]/g, ' ').replace(/\([^)]*\)/g, ' ')
        .replace(/\b(?:s|season)\s*\d+(?:\s*-\s*s?\d+)?\b/g, ' ').replace(/[^a-z0-9]+/g, ' ').trim();
    }
    function call(url, referer) {
      return http({ url: url, referer: referer, headers: base, timeout: 10 });
    }
    var sr = await http({
      url: api + '/wefeed-h5api-bff/subject/search', method: 'POST',
      body: JSON.stringify({ keyword: ctx.title, page: 1, perPage: 20, subjectType: 0 }),
      referer: h5 + '/', headers: base, timeout: 12,
    });
    if (!sr || sr.error || sr.code !== 200) return empty();
    var items = [];
    try { items = (JSON.parse(sr.body).data || {}).items || []; } catch (e) { return empty(); }
    var wantType = ctx.kind === 'tv' ? 2 : 1;
    var want = norm(ctx.title);
    var best = null, score = 0;
    items.forEach(function (it) {
      if (!it || it.subjectType !== wantType || !it.detailPath) return;
      var t = norm(it.title);
      var s = t === want ? 3 : (t.indexOf(want) === 0 || want.indexOf(t) === 0 ? 2 : 0);
      if (s > score) { score = s; best = it; }
    });
    if (!best) return empty();
    var se = ctx.kind === 'tv' ? (parseInt(ctx.season, 10) || 1) : 0;
    var ep = ctx.kind === 'tv' ? (parseInt(ctx.episode, 10) || 1) : 0;
    var ref = h5 + '/spa/videoPlayPage/movies/' + best.detailPath + '?id=' + best.subjectId + '&type=/movie/detail';
    var play = call(
      h5 + '/wefeed-h5-bff/web/subject/play?subjectId=' + encodeURIComponent(best.subjectId) +
      '&se=' + se + '&ep=' + ep + '&detail_path=' + encodeURIComponent(best.detailPath),
      ref,
    );
    var pr = await play;
    if (!pr || pr.error || pr.code !== 200) return empty();
    var data = {};
    try { data = (JSON.parse(pr.body) || {}).data || {}; } catch (e) { return empty(); }
    var streams = (data.streams || []).filter(function (s) { return s && typeof s.url === 'string' && s.url.indexOf('http') === 0; });
    if (!streams.length) return empty();
    var cap = null;
    var first = streams[0];
    if (first.id) {
      var cr = await call(
        h5 + '/wefeed-h5-bff/web/subject/caption?format=' + encodeURIComponent(first.format || 'MP4') +
        '&id=' + encodeURIComponent(first.id) + '&subjectId=' + encodeURIComponent(best.subjectId) +
        '&detail_path=' + encodeURIComponent(best.detailPath),
        ref,
      );
      if (cr && !cr.error && cr.code === 200) {
        try { cap = ((JSON.parse(cr.body) || {}).data || {}).captions || []; } catch (e) { cap = null; }
      }
    }
    var subs = (cap || []).filter(function (c) { return c && c.url && c.url.indexOf('http') === 0; }).map(function (c) {
      var lan = String(c.lan || '').toLowerCase();
      return { label: lan.indexOf('en') === 0 ? 'English' : (c.lanName || c.lan || 'Unknown'), url: c.url, src: 'moviebox' };
    });
    var enSubs = subs.some(function (s) { return s.label === 'English'; });
    var formats = streams.map(function (s) {
      var h = parseInt(String(s.resolutions || s.resolution || '0'), 10) || 0;
      var f = fmt(s.url, false, 'moviebox-' + (h > 0 ? h + 'p' : 'src'), h);
      f.enSubs = enSubs;
      f.referer = 'https://123movienow.cc/';
      return f;
    });
    formats.sort(function (a, b) { return b.height - a.height; });
    return { formats: formats, subs: subs };
  }
