  async function paradise(ctx) {
    if (pwSkip('paradise', ctx)) return skipped();
    if (ctx.kind !== 'tv' || String(ctx.season) !== '1' || !ctx.title) return empty();
    var cfg = ctx.cfg || {};
    var api = cfg.api || 'https://api.animeparadise.moe';
    var stream = cfg.stream || 'https://stream.animeparadise.moe';
    var origin = cfg.origin || 'https://animeparadise.moe';
    var ref = origin + '/';

    async function getJson(path) {
      var r = await http({ url: api + path, referer: ref, timeout: 15 });
      if (!r || r.error || r.code !== 200) return null;
      try { return JSON.parse(r.body); } catch (e) { return null; }
    }

    var want = normTitle(ctx.title);
    var showId = '';
    var search = await getJson('/search?q=' + urlencode(ctx.title) + '&limit=20');
    var list = (search && search.data) || [];
    for (var i = 0; i < list.length; i++) {
      var o = list[i] || {};
      var li = o.link || '';
      if (normTitle(o.title) !== want && normTitle(li) !== want) continue;
      var id = o._id || '';
      if (!id || !li) continue;
      var info = await getJson('/anime/' + li);
      var type = info && info.data && info.data.type;
      if (type !== 'TV') continue;
      showId = id;
      break;
    }
    if (!showId) return empty();
    var originId = showId;
    function pickUid(list, n) {
      for (var j = 0; j < list.length; j++) {
        var e = list[j] || {};
        var num = e.number == null ? '' : String(e.number);
        if (num === String(n) && e.uid) return e.uid;
      }
      return '';
    }
    var eps = await getJson('/anime/' + showId + '/episode');
    var arr = (eps && eps.data) || [];
    var uid = pickUid(arr, ctx.episode);
    // same flattening as hianime, provider lists next cour as its own show
    if (!uid && arr.length && Number(ctx.episode) > arr.length) {
      var s2 = await getJson('/search?q=' + urlencode(ctx.title + ' Season 2') + '&limit=20');
      var l2 = (s2 && s2.data) || [];
      for (var k = 0; k < l2.length && !uid; k++) {
        var o2 = l2[k] || {};
        if (!o2._id || normTitle(o2.link || '').indexOf(want) !== 0) continue;
        var i2 = await getJson('/anime/' + o2.link);
        if (!i2 || !i2.data || i2.data.type !== 'TV') continue;
        var x2 = await getJson('/anime/' + o2._id + '/episode');
        uid = pickUid((x2 && x2.data) || [], Number(ctx.episode) - arr.length);
        if (uid) originId = o2._id;
      }
    }
    if (!uid) return empty();
    var epData = await getJson('/ep/' + uid + '?origin=' + originId);
    var ep = epData && epData.data && epData.data.episode;
    var streamLink = (ep && ep.streamLink) || '';
    if (!streamLink) return empty();
    var subs = [];
    ((ep && ep.subData) || []).forEach(function (s) {
      var u = s.src || '';
      var l = s.label || '';
      if (s.type === 'vtt' && u.indexOf('http') === 0 && /english/i.test(l)) {
        subs.push({ label: l, url: u, src: 'paradise' });
      }
    });
    var masterUrl = stream + '/m3u8?url=' + urlencode(streamLink);
    var manifest = await raw(masterUrl, ref, 20);
    if (manifest === null || manifest.indexOf('#EXTM3U') < 0) return empty();
    var e2 = enRenditions(manifest);
    var enSubs = e2.subs || subs.length > 0;
    var rungs = masterVariants(manifest, masterUrl).map(function (v) {
      var f = fmt(v.url, true, 'paradise-' + v.label, v.height);
      f.referer = ref;
      f.enSubs = enSubs;
      return f;
    });
    var auto = fmt(masterUrl, true, 'paradise-auto', maxHeight(rungs));
    auto.referer = ref;
    auto.enSubs = enSubs;
    auto.enAudio = e2.audio;
    var intro = introOf((ep.skipData || {}).intro);
    var outro = introOf((ep.skipData || {}).outro);
    var formats = /#EXT-X-MEDIA:[^\r\n]*TYPE=AUDIO/.test(manifest) ? [auto] : [auto].concat(rungs);
    if (intro) formats.forEach(function (f) { f.intro = intro; });
    if (outro) formats.forEach(function (f) { f.outro = outro; });
    return { formats: formats, subs: subs };
  }

