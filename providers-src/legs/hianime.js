  function zeroPad(bytes, n) {
    var out = new Uint8Array(n);
    out.set(bytes.slice(0, n));
    return out;
  }

  async function megaDecrypt(enc, keyStr, ivStr) {
    var rawBytes = b64url(enc);
    var key = await crypto.subtle.importKey(
      'raw', zeroPad(new TextEncoder().encode(keyStr), 32), { name: 'AES-CBC' }, false, ['decrypt']);
    var pt = await crypto.subtle.decrypt(
      { name: 'AES-CBC', iv: new TextEncoder().encode(ivStr) }, key, rawBytes);
    return new TextDecoder().decode(pt);
  }

  async function hianime(ctx) {
    if (pwSkip('hianime', ctx)) return skipped();
    var cfg = ctx.cfg || {};
    var origin = cfg.origin || 'https://megaplay.buzz';
    var key = cfg.key || 'i?LMTAx0Q6,:}50U';
    var iv = cfg.iv || 'hlsMediaAttached';
    var ep = ctx.kind === 'movie' ? 'movie' : 'tv';
    var base = ctx.tmdbBase || 'https://api.themoviedb.org/3';
    var meta = await get(base + '/' + ep + '/' + ctx.tmdbId + '?api_key=' + ctx.tmdbKey, 'https://www.themoviedb.org/');
    if (meta === null) return empty();
    var title = '', fullTitle = '', isAnim = false;
    try {
      var o = JSON.parse(meta);
      fullTitle = o.name || o.title || ''; title = ctx.kind === 'movie' ? fullTitle : fullTitle.split(':')[0].trim();
      var genres = o.genres || [];
      for (var gi = 0; gi < genres.length; gi++) if (genres[gi].id === 16) { isAnim = true; break; }
    } catch (e) {}
    if (!isAnim) return skipped();
    if (!title) return empty();
    var gql = JSON.stringify({
      query: 'query($s:String){Page(page:1,perPage:5){media(search:$s,type:ANIME,sort:[POPULARITY_DESC]){idMal format episodes title{romaji english native} synonyms relations{edges{relationType node{idMal episodes}}}}}}',
      variables: { s: title },
    });
    var resp = await postJson('https://graphql.anilist.co', 'https://anilist.co/', gql, 8);
    var list = (resp && resp.data && resp.data.Page && resp.data.Page.media) || [];
    var want = normTitle(title), wantFull = normTitle(fullTitle), M = null;
    for (var mi = 0; mi < list.length; mi++) {
      var it = list[mi];
      if (!it || !it.idMal) continue;
      if (ctx.kind === 'movie' && it.format === 'TV') continue;
      var cands = [it.title && it.title.romaji, it.title && it.title.english, it.title && it.title.native]
        .concat(it.synonyms || []).filter(Boolean).map(normTitle);
      if (cands.indexOf(want) >= 0 || cands.indexOf(wantFull) >= 0) { M = it; break; }
    }
    if (!M) return empty();
    var mal = M.idMal || 0;
    if (mal <= 0) return empty();
    var n = parseInt(ctx.episode, 10);
    var epNum = ctx.kind === 'movie' ? 1 : (isNaN(n) || n <= 0 ? 1 : n);
    // tmdb flattens some anime into one long season, anilist keeps cours apart
    if (M.episodes && epNum > M.episodes) {
      var edges = (M.relations && M.relations.edges) || [];
      for (var q = 0; q < edges.length; q++) {
        var node = edges[q].node || {};
        if (edges[q].relationType !== 'SEQUEL' || !node.idMal || !node.episodes) continue;
        if (epNum - M.episodes <= node.episodes) {
          mal = node.idMal;
          epNum = epNum - M.episodes;
        }
        break;
      }
    }
    async function cut(kind) {
      var page = origin + '/stream/mal/' + mal + '/' + epNum + '/' + kind;
      var r = await http({ url: page, referer: page, timeout: 10 });
      if (r && (r.code === 403 || r.code === 429 || r.code >= 500)) {
        await new Promise(function (res) { setTimeout(res, 400); });
        r = await http({ url: page, referer: page, timeout: 10 });
      }
      var html = r && r.code === 200 ? r.body : null;
      if (html === null) return null;
      var idm = /data-id=["'](\d+)["']/.exec(html);
      if (!idm) return null;
      var srcBody = await get(origin + '/stream/getSources?id=' + idm[1] + '&id=' + idm[1], page, 10);
      if (srcBody === null) return null;
      var srcObj;
      try { srcObj = JSON.parse(srcBody); } catch (e) { return null; }
      var enc = srcObj.enc || '';
      if (!enc) return null;
      var master = '';
      try {
        var m = /([a-z0-9.-]+\.[a-z]+\/anime\/[a-f0-9]+\/[a-f0-9]+\/master\.m3u8)/
          .exec(await megaDecrypt(enc, key, iv));
        if (m) master = 'https://' + m[1];
      } catch (e) {}
      if (!master) return null;
      var manifest = await raw(master, origin + '/', 10);
      if (manifest === null || manifest.indexOf('#EXTM3U') < 0) return null;
      return { srcObj: srcObj, master: master, manifest: manifest };
    }

    // dub is a separate cut with its own source id, one cut missing must not kill leg
    var both = await Promise.all([cut('sub'), cut('dub')]);
    // some episodes 403 the sub source but serve the dub, use that cut and label it
    var dubOnly = !both[0] && both[1];
    if (dubOnly) { both[0] = both[1]; both[1] = null; }
    var sub = both[0];
    if (!sub) return empty();
    var srcObj = sub.srcObj;
    var master = sub.master;
    var manifest = sub.manifest;
    var subs = [];
    (srcObj.tracks || []).forEach(function (tr) {
      var u = tr.file || '';
      var l = tr.label || '';
      if (u.indexOf('http') === 0 && l.toLowerCase() === 'english') {
        subs.push({ label: 'English', url: u, src: 'hianime' });
      }
    });
    var e = enRenditions(manifest);
    var enSubs = e.subs || subs.length > 0;
    var rungs = masterVariants(manifest, master).map(function (v) {
      var f = fmt(v.url, true, 'hianime-' + v.label, v.height);
      f.referer = origin + '/';
      f.enSubs = enSubs;
      return f;
    });
    var auto = fmt(master, true, 'hianime-auto', maxHeight(rungs));
    auto.referer = origin + '/';
    auto.enSubs = enSubs;
    auto.enAudio = e.audio;
    var intro = introOf(srcObj.intro);
    var formats = [auto].concat(rungs);
    if (intro) formats.forEach(function (f) { f.intro = intro; });
    var dub = both[1];
    if (dub) {
      var dRungs = masterVariants(dub.manifest, dub.master).map(function (v) {
        var f = fmt(v.url, true, 'hianime-dub-' + v.label, v.height);
        f.referer = origin + '/';
        f.enSubs = enSubs;
        f.dub = 'English';
        return f;
      });
      var dAuto = fmt(dub.master, true, 'hianime-dub-auto', maxHeight(dRungs));
      dAuto.referer = origin + '/';
      dAuto.enSubs = enSubs;
      dAuto.dub = 'English';
      var dIntro = introOf(dub.srcObj.intro);
      var dSubs = [];
      (dub.srcObj.tracks || []).forEach(function (tr) {
        var u = tr.file || '';
        var l = tr.label || '';
        if (u.indexOf('http') === 0 && l.toLowerCase() === 'english') {
          dSubs.push({ label: 'English', url: u, src: 'hianime' });
        }
      });
      var dFormats = [dAuto].concat(dRungs);
      if (dIntro) dFormats.forEach(function (f) { f.intro = dIntro; });
      // dub cut points at the sub cut's own vtt which reads as jp captions over
      // dub audio, keep only captions the dub owns
      var ownDubSubs = dSubs.filter(function (s) {
        return !subs.some(function (o) { return o.url === s.url; });
      });
      dFormats.forEach(function (f) { f.subs = ownDubSubs; f.enSubs = ownDubSubs.length > 0; });
      formats = formats.concat(dFormats);
    }
    if (dubOnly) formats.forEach(function (f) { f.dub = 'English'; f.subs = subs; });
    return { formats: formats, subs: subs };
  }

