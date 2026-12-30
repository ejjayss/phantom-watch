  async function light(ctx) {
    var cfg = ctx.cfg || {};
    var referer = cfg.referer || 'https://cinesrc.st/';
    var origin = referer.replace(/\/+$/, '');
    var query = '?apiKey=' + (cfg.key || '392948') + '&provider=' + (cfg.provider || 'light') + '&id=' + ctx.tmdbId;
    query += ctx.kind === 'movie' ? '&type=movie' : '&type=tv&season=' + ctx.season + '&episode=' + ctx.episode;
    var api = (cfg.api || 'https://cinesrc.st/api/stream').replace(/\/+$/, '');
    var r = await http({ url: api + query, timeout: 12 });
    if (!r || r.error) return empty();
    if (r.code === 404) return /no_streams/.test(r.body || '') ? skipped() : empty();
    if (r.code !== 200) return empty();
    var root;
    try { root = JSON.parse(r.body); } catch (e) { return empty(); }
    var master = ((root.url || [])[0] || {}).url || '';
    if (master.indexOf('http') !== 0) return empty();
    var m = await http({ url: master, referer: referer, headers: { Origin: origin }, timeout: 10 });
    var manifest = m && m.code === 200 ? m.body : '';
    var audio = manifest.split(/\r?\n/).some(function (l) {
      return l.indexOf('TYPE=AUDIO') > 0 && /LANGUAGE="?en/i.test(l) && !/commentary/i.test(l);
    });
    var subs = (root.captions || []).filter(function (c) { return c && c.url; })
      .map(function (c) { return { label: c.display || c.language || 'Unknown', url: c.url, src: 'light' }; });
    var f = fmt(master, true, 'light-auto', maxHeight(masterVariants(manifest, master)));
    f.headers = { Referer: referer, Origin: origin };
    f.enSubs = subs.some(function (s) { return /^english$/i.test(s.label); }); f.enAudio = audio; f.english = audio;
    return { formats: [f], subs: subs };
  }

