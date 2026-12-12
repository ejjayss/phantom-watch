  async function unpackJs(packed) {
    var inner = String(packed).trim().replace(/^eval\(/, '');
    if (inner.endsWith(';')) inner = inner.slice(0, -1).trimEnd();
    if (inner.endsWith(')')) inner = inner.slice(0, -1);
    var r = await execRemote('(' + inner + ')');
    return r && typeof r.result === 'string' ? r.result : null;
  }

  function daySlug(iso) {
    var d = new Date(iso + 'T00:00:00Z');
    if (isNaN(d.getTime())) return '';
    var names = ['january', 'february', 'march', 'april', 'may', 'june', 'july',
      'august', 'september', 'october', 'november', 'december'];
    return names[d.getUTCMonth()] + '-' + d.getUTCDate() + '-' + d.getUTCFullYear();
  }

  async function tmdbTitles(ctx) {
    var base = ctx.tmdbBase || 'https://api.themoviedb.org/3';
    var kind = ctx.kind === 'movie' ? 'movie' : 'tv';
    var body = await get(base + '/' + kind + '/' + ctx.tmdbId + '?api_key=' + ctx.tmdbKey, 'https://www.themoviedb.org/', 10);
    var out = [];
    if (body !== null) {
      try {
        var o = JSON.parse(body);
        out = [o.title, o.name, o.original_title, o.original_name];
      } catch (e) {}
    }
    return out.filter(function (t) { return !!t; });
  }

  async function moviePage(site, query) {
    var want = normTitle(query);
    var rest = await get(site + '/wp-json/wp/v2/movies?per_page=10&_fields=link,title&search=' + urlencode(query), site + '/', 10);
    if (rest !== null) {
      try {
        var arr = JSON.parse(rest);
        for (var i = 0; i < arr.length; i++) {
          var o = arr[i] || {};
          if (normTitle(o.link).indexOf(want) !== -1 || normTitle(o.title && o.title.rendered).indexOf(want) !== -1) return o.link;
        }
      } catch (e) {}
    }
    var html = await get(site + '/?s=' + urlencode(query), site + '/', 12);
    if (html === null) return rest === null ? null : '';
    var re = /href="([^"]*\/movies\/[^"\/]+)\/?"/g;
    var m;
    while ((m = re.exec(html)) !== null) {
      if (normTitle(m[1]).indexOf(want) !== -1) return m[1].replace(/\/?$/, '/');
    }
    return '';
  }

  async function pinoyMovie(ctx, cfg, title) {
    var site = cfg.movie || 'https://pinoymoviepedia.ru';
    var page = await moviePage(site, title);
    if (page === null) return empty();
    if (!page) {
      var more = await tmdbTitles(ctx);
      for (var i = 0; i < more.length && !page; i++) {
        if (normTitle(more[i]) === normTitle(title)) continue;
        page = await moviePage(site, more[i]);
        if (page === null) return empty();
      }
    }
    if (!page) return skipped();
    var body = await get(page, site + '/', 12);
    if (body === null) return empty();
    var em = /https:\/\/abstream\.to\/embed\/([a-z0-9]+)/.exec(body);
    if (!em) {
      var vm = /https:\/\/voe\.sx\/e\/([a-z0-9]+)/.exec(body);
      // no native extractor (probe/ci) means title is out of reach here not a failure
      if (!vm || cfg.voe === false || typeof pw.voe !== 'function') return skipped();
      var v = await voe(vm[1]);
      if (!v || !v.url) return empty();
      var ref = v.referer || '';
      if (v.hls) {
        var mf = await raw(v.url, ref, 10);
        if (mf !== null && mf.indexOf('#EXTM3U') >= 0) {
          var e = enRenditions(mf);
          var rungs = masterVariants(mf, v.url).map(function (r) {
            var f = fmt(r.url, true, 'pinoy-' + r.label, r.height);
            f.referer = ref;
            f.enSubs = e.subs;
            return f;
          });
          if (rungs.length) {
            var auto = fmt(v.url, true, 'pinoy-auto', maxHeight(rungs));
            auto.referer = ref;
            auto.enSubs = e.subs;
            auto.enAudio = e.audio;
            return { formats: [auto].concat(rungs), subs: [] };
          }
        }
      }
      var vf = fmt(v.url, !!v.hls, 'pinoy-voe', -1);
      vf.referer = ref;
      return { formats: [vf], subs: [] };
    }
    var embed = await get('https://abstream.to/embed/' + em[1], page, 12);
    if (embed === null) return empty();
    var mm = /https:\/\/[^"'\s]*master\.m3u8[^"'\s]*/.exec(embed);
    if (!mm) return empty();
    var master = mm[0];
    var manifest = await raw(master, '', 10);
    if (manifest === null || manifest.indexOf('#EXTM3U') < 0) return empty();
    var e = enRenditions(manifest);
    var rungs = masterVariants(manifest, master).map(function (v) {
      var f = fmt(v.url, true, 'pinoy-' + v.label, v.height);
      f.enSubs = e.subs;
      return f;
    });
    var auto = fmt(master, true, 'pinoy-auto', maxHeight(rungs));
    auto.enSubs = e.subs;
    auto.enAudio = e.audio;
    return { formats: [auto].concat(rungs), subs: [] };
  }

  async function tvHit(tv, query, day) {
    var list = await get(tv + '/search.php?s=' + urlencode(query + ' ' + day.replace(/-/g, ' ')), tv + '/', 12);
    if (list === null) return null;
    var want = normTitle(query);
    var re = /href="(\/watch\/[^"]+)"/g;
    var m;
    while ((m = re.exec(list)) !== null) {
      if (m[1].indexOf('-' + day) > 0 && normTitle(m[1]).indexOf(want) !== -1) return m[1];
    }
    return '';
  }

  async function pinoyTv(ctx, cfg, title) {
    if (!ctx.tmdbKey) return skipped();
    var tv = cfg.tv || 'https://www.teleserye.su';
    var base = ctx.tmdbBase || 'https://api.themoviedb.org/3';
    var info = await get(base + '/tv/' + ctx.tmdbId + '/season/' + ctx.season + '/episode/' + ctx.episode + '?api_key=' + ctx.tmdbKey, 'https://www.themoviedb.org/', 10);
    if (info === null) return empty();
    var air = '';
    try { air = JSON.parse(info).air_date || ''; } catch (e) {}
    var day = daySlug(air);
    if (!day) return skipped();
    var hit = await tvHit(tv, title, day);
    if (hit === null) return empty();
    if (!hit) {
      var more = await tmdbTitles(ctx);
      for (var i = 0; i < more.length && !hit; i++) {
        if (normTitle(more[i]) === normTitle(title)) continue;
        hit = await tvHit(tv, more[i], day);
        if (hit === null) return empty();
      }
    }
    if (!hit) return skipped();
    var page = await get(tv + hit, tv + '/', 12);
    if (page === null) return empty();
    var pm = /(https:\/\/player\.[a-z0-9.]+\/[^"']*watch\.php\?v=[^"']+)/.exec(page);
    if (!pm) return empty();
    var player = await get(pm[1], tv + '/', 12);
    if (player === null) return empty();
    var at = player.indexOf('eval(function(p,a,c,k,e,d)');
    if (at < 0) return empty();
    var end = player.indexOf('</script>', at);
    var src = '';
    src = await unpackJs(player.slice(at, end < 0 ? undefined : end).trim());
    if (src === null) return empty();
    var fm = /"file":"([^"]+)"/.exec(src);
    if (!fm) return empty();
    var bs = String.fromCharCode(92);
    var file = fm[1].split(bs + 'u0026').join('&').split(bs + '/').join('/');
    var url = absUrl(file, pm[1]);
    return { formats: [fmt(url, /\.m3u8|m3u8\?/.test(url), 'pinoy-auto', -1)], subs: [] };
  }

  async function pinoy(ctx) {
    var cfg = ctx.cfg || {};
    var title = ctx.title || '';
    if (!title) return skipped();
    if (ctx.kind === 'movie') return pinoyMovie(ctx, cfg, title);
    return pinoyTv(ctx, cfg, title);
  }

