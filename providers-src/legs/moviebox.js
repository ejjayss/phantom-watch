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
    function tagOf(title) {
      var m = /\[([^\]]+)\]|\(([^)]+)\)/.exec(String(title || ''));
      return m ? String(m[1] || m[2] || '').trim() : '';
    }
    var cands = [];
    items.forEach(function (it) {
      if (!it || it.subjectType !== wantType || !it.detailPath) return;
      var t = norm(it.title);
      var s = t === want ? 3 : (t.indexOf(want) === 0 || want.indexOf(t) === 0 ? 2 : 0);
      if (s <= 0) return;
      var tag = tagOf(it.title);
      // only same-title localisations count as dubs, a sequel's tagalog copy is another movie
      if (tag && t !== want) return;
      cands.push({ it: it, tag: tag, score: s - (tag ? 1 : 0) });
    });
    if (!cands.length) return empty();
    cands.sort(function (a, b) { return b.score - a.score; });
    var best = cands[0].it;
    var se = ctx.kind === 'tv' ? (parseInt(ctx.season, 10) || 1) : 0;
    var ep = ctx.kind === 'tv' ? (parseInt(ctx.episode, 10) || 1) : 0;
    async function playOf(it) {
      var ref = h5 + '/spa/videoPlayPage/movies/' + it.detailPath + '?id=' + it.subjectId + '&type=/movie/detail';
      var pr = await call(
        h5 + '/wefeed-h5-bff/web/subject/play?subjectId=' + encodeURIComponent(it.subjectId) +
        '&se=' + se + '&ep=' + ep + '&detail_path=' + encodeURIComponent(it.detailPath),
        ref,
      );
      if (!pr || pr.error || pr.code !== 200) return [];
      var data = {};
      try { data = (JSON.parse(pr.body) || {}).data || {}; } catch (e) { return []; }
      return (data.streams || []).filter(function (s) { return s && typeof s.url === 'string' && s.url.indexOf('http') === 0; });
    }
    var streams = await playOf(best);
    if (!streams.length) return empty();
    async function captionsOf(it, streams) {
      var first = streams[0];
      if (!first || !first.id) return [];
      var r = await call(
        h5 + '/wefeed-h5-bff/web/subject/caption?format=' + encodeURIComponent(first.format || 'MP4') +
        '&id=' + encodeURIComponent(first.id) + '&subjectId=' + encodeURIComponent(it.subjectId) +
        '&detail_path=' + encodeURIComponent(it.detailPath),
        h5 + '/spa/videoPlayPage/movies/' + it.detailPath + '?id=' + it.subjectId + '&type=/movie/detail',
      );
      if (!r || r.error || r.code !== 200) return [];
      var cap = [];
      try { cap = ((JSON.parse(r.body) || {}).data || {}).captions || []; } catch (e) { return []; }
      return cap.filter(function (c) { return c && c.url && c.url.indexOf('http') === 0; }).map(function (c) {
        var lan = String(c.lan || '').toLowerCase();
        return { label: lan.indexOf('en') === 0 ? 'English' : (c.lanName || c.lan || 'Unknown'), url: c.url, src: 'moviebox' };
      });
    }
    var subs = await captionsOf(best, streams);
    var enSubs = subs.some(function (s) { return s.label === 'English'; });
    function toFormat(s, subsOfCut) {
      var h = parseInt(String(s.resolutions || s.resolution || '0'), 10) || 0;
      var f = fmt(s.url, false, 'moviebox-' + (h > 0 ? h + 'p' : 'src'), h);
      f.subs = subsOfCut;
      f.enSubs = subsOfCut.some(function (x) { return x.label === 'English'; });
      f.referer = 'https://123movienow.cc/';
      return f;
    }
    var formats = streams.map(function (s) { return toFormat(s, subs); });
    var tagged = cands.filter(function (c) { return c.tag && c.it !== best; }).slice(0, 3);
    // each localisation has its own caption set, its cut must carry its own only
    var extra = await Promise.all(tagged.map(async function (c) {
      var list = await playOf(c.it).catch(function () { return []; });
      var tSubs = list.length ? await captionsOf(c.it, list).catch(function () { return []; }) : [];
      return { tag: c.tag, list: list, subs: tSubs };
    }));
    extra.forEach(function (e) {
      e.list.forEach(function (s) {
        var f = toFormat(s, e.subs);
        f.dub = e.tag;
        formats.push(f);
      });
    });
    formats.sort(function (a, b) { return b.height - a.height; });
    return { formats: formats, subs: subs };
  }
