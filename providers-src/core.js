// contract: __pwRun(id, leg, argsJson); window.pw = { http, done, fail, log }
// resolve(ctx) -> { formats: [{url,isHls,label,height,english,referer,headers?,enSubs}], subs: [{label,url,src}] }
// a leg that cannot serve the title returns { formats: [], subs: [], skipped: true }
// OTA script swaps in on resume, the host rebuilds this realm when it changes
(function () {

  var pending = new Map();
  var seq = 0;

  /** @returns {LegResult} */
  function skipped() {
    return { formats: [], subs: [], skipped: true };
  }

  // pick order: real height, sub over dub, known height, preferred rung, 1080p or higher with en subs,
  // fixed rung over auto, en subs, subs with verified english audio, english, height
  // auto height is ladder ceiling not what it serves, 0 height once won and sat dead
  // 268p auto while its own 1080p rung served 804
  // dub pref flips the dub tier, quality pref matches height ahead of the 1080p subs rule
  /** @param {Format} f @param {{prefAudio?: number, prefQuality?: number, prefQualities?: number[], prefAudioLangs?: string[]}} [prefs] @returns {number[]} */
  function rankOf(f, prefs) {
    var h = typeof f.height === 'number' ? f.height : 0;
    var auto = /-auto$/.test(f.label || '');
    var p = prefs || {};
    var dub = f.dub ? 1 : 0;
    var qh = [0, 720, 1080, 1440, 2160][p.prefQuality || 0] || 0;
    var qord = Array.isArray(p.prefQualities) && p.prefQualities.length ? p.prefQualities : (qh > 0 ? [qh] : []);
    var rungs = [720, 1080, 1440, 2160], hr = 0; if (h >= 720) for (var ri = 0; ri < rungs.length; ri++) { if (!hr || Math.abs(rungs[ri] - h) < Math.abs(hr - h)) hr = rungs[ri]; } var qpos = hr > 0 ? qord.indexOf(hr) : -1; if (qpos < 0) qpos = qord.indexOf(0);
    var qscore = qord.length ? qord.length - (qpos < 0 ? qord.length : qpos) : 0, alangs = Array.isArray(p.prefAudioLangs) ? p.prefAudioLangs : [], ascore = 0;
    var dl = f.dub ? String(f.dub).toLowerCase() : '';
    if (dl) for (var ai = 0; ai < alangs.length; ai++) { var want = String(alangs[ai] || '').toLowerCase(); if (want && (dl === want || dl.indexOf(want) === 0)) { ascore = alangs.length - ai; break; } }
    return [
      h < 0 ? 0 : 1,
      p.prefAudio === 2 ? dub : (dub ? 0 : 1),
      ascore,
      h > 0 ? 1 : 0,
      qscore,
      (f.enSubs && h >= 1080) ? 1 : 0,
      auto ? 0 : 1,
      f.enSubs ? 1 : 0,
      (f.enSubs && f.enAudio) ? 1 : 0,
      f.english !== false ? 1 : 0,
      h
    ];
  }

  /** @param {Format[]} formats @param {{prefAudio?: number, prefQuality?: number}} [prefs] @returns {Format[]} */
  function pwRank(formats, prefs) {
    return (formats || []).slice().sort(function (a, b) {
      var x = rankOf(a, prefs);
      var y = rankOf(b, prefs);
      for (var i = 0; i < x.length; i++) {
        if (x[i] !== y[i]) return y[i] - x[i];
      }
      return 0;
    });
  }

  // webview and node evaluate this file, ordering and sub binding stay one implementation
  /** @param {any[]} list @param {Function} key @returns {any[]} */
  function pwUnique(list, key) {
    var seen = {}, out = [];
    for (var i = 0; i < (list || []).length; i++) {
      var x = list[i], k = x ? key(x) : '';
      if (!k || seen[k]) continue;
      seen[k] = 1;
      out.push(x);
    }
    return out;
  }

  /** @param {string} url @returns {string} */
  function pwHost(url) {
    try { return new URL(url).host; } catch (e) { return ''; }
  }

  /** @param {Format[]} formats @param {string[]} blocked @returns {Format[]} */
  function pwSink(formats, blocked) {
    var b = {};
    (blocked || []).forEach(function (h) { if (h) b[h] = 1; });
    var ok = [], bad = [];
    (formats || []).forEach(function (f) { (b[pwHost(f.url)] ? bad : ok).push(f); });
    return ok.concat(bad);
  }

  /** @param {Format} f @returns {boolean} */
  function pwTopTier(f) {
    var h = typeof f.height === 'number' ? f.height : 0;
    return h >= 1080 && (f.enSubs || f.enAudio || !!f.dub) && !/-auto$/.test(f.label || '');
  }

  // sub never crosses legs, rock cut has no captions from any leg
  /** @param {Format} f @param {Sub[]} subs @returns {Sub[]} */
  function pwSubsFor(f, subs) {
    if (!f || /^rock-/.test(f.label || '')) return [];
    return (subs || []).filter(function (s) {
      return !s.src || String(f.label || '').indexOf(s.src) === 0;
    });
  }

  /** @param {any} input @returns {PipelineOut} */
  function pwPipeline(input) {
    input = input || {};
    var dead = {}, subs = input.subs || [];
    (input.dead || []).forEach(function (u) { if (u) dead[u] = 1; });
    var live = pwUnique((input.formats || []).filter(function (f) {
      return f && f.url && !dead[f.url];
    }), function (f) { return f.url; });
    var ordered = pwSink(pwRank(live), input.blocked);
    var pick = ordered[0] || null;
    return {
      formats: ordered,
      subs: pwUnique(subs, function (s) { return s.url; }),
      pick: pick,
      usable: pick ? pwSubsFor(pick, subs) : [],
    };
  }

  /** @param {any} r @returns {LegResult} */
  function normalized(r) {
    if (!r || typeof r !== 'object') throw new Error('bad leg result');
    var formats = [];
    (Array.isArray(r.formats) ? r.formats : []).forEach(function (f) {
      if (!f || typeof f.url !== 'string' || !f.url) return;
      if (typeof f.height !== 'number') f.height = 0;
      if (typeof f.label !== 'string') f.label = '';
      formats.push(f);
    });
    var subs = [];
    (Array.isArray(r.subs) ? r.subs : []).forEach(function (s) {
      if (!s || typeof s.url !== 'string' || !s.url) return;
      if (typeof s.label !== 'string' || !s.label) s.label = 'Unknown';
      subs.push(s);
    });
    /** @type {LegResult} */
    var out = { formats: formats, subs: subs };
    if (r.skipped) out.skipped = true;
    return out;
  }

  // legs that cant serve this title at all, app and probe.js share this
  /** @param {any} name @param {any} ctx @returns {boolean} */
  function pwSkip(name, ctx) {
    ctx = ctx || {};
    if (name === 'vap') return !ctx.imdb;
    // allanime needs a tmdb title to search by
    if (name === 'allanime') return !ctx.tmdbKey;
    if (name === 'paradise') return ctx.kind !== 'tv' || String(ctx.season) !== '1' || !ctx.title;
    return false;
  }

  /** @param {{url: string, method?: string, referer?: string, timeout?: number, headers?: Object<string, string>, body?: any, contentType?: string}} req @returns {Promise<any>} */
  function http(req) {
    return new Promise(function (resolve, reject) {
      var id = 'h' + (++seq);
      // the bridge enforces req.timeout itself, this only bounds a hung bridge
      var timer = setTimeout(function () {
        if (pending.delete(id)) reject(new Error('timeout'));
      }, (((req && req.timeout) || 10) * 1000) + 2000);
      pending.set(id, { resolve: resolve, reject: reject, timer: timer });
      pw.http(id, JSON.stringify(req || {}));
    });
  }

  /** @param {string} id @param {string} json */
  function bridgeDone(id, json) {
    var p = pending.get(id);
    if (!p) return;
    pending.delete(id);
    if (p.timer) clearTimeout(p.timer);
    try { p.resolve(JSON.parse(json)); } catch (e) { p.reject(e); }
  }

  /** @param {string} id @param {string} msg */
  function bridgeFail(id, msg) {
    var p = pending.get(id);
    if (!p) return;
    pending.delete(id);
    if (p.timer) clearTimeout(p.timer);
    p.reject(new Error(msg || 'bridge'));
  }

  // native extractor, no pw.voe in node/probe so caller skips
  /** @param {string} code @returns {Promise<any>} */
  function voe(code) {
    return new Promise(function (resolve) {
      if (!pw || typeof pw.voe !== 'function') { resolve(null); return; }
      var id = 'v' + (++seq);
      pending.set(id, { resolve: resolve, reject: function () { resolve(null); } });
      try { pw.voe(id, String(code)); } catch (e) { pending.delete(id); resolve(null); }
    });
  }

  // sandbox only: the host runs this isolated, never in this realm
  /** @param {string} code @returns {Promise<any>} */
  function execRemote(code) {
    return new Promise(function (resolve) {
      if (!pw || typeof pw.exec !== 'function') { resolve(null); return; }
      var id = 'x' + (++seq);
      var timer = setTimeout(function () { pending.delete(id); resolve(null); }, 10000);
      pending.set(id, {
        resolve: function (v) { clearTimeout(timer); resolve(v); },
        reject: function () { clearTimeout(timer); resolve(null); },
      });
      try { pw.exec(id, String(code)); } catch (e) { clearTimeout(timer); pending.delete(id); resolve(null); }
    });
  }

  /** @param {string} rel @param {string} base @returns {string} */
  function absUrl(rel, base) {
    try { return new URL(rel, base).toString(); } catch (e) { return rel; }
  }

  /** @param {string} text @param {string} base @returns {Format[]} */
  function masterVariants(text, base) {
    var out = [];
    var height = -1;
    var lines = text.split(/\r\n|\r|\n/);
    for (var i = 0; i < lines.length; i++) {
      var t = lines[i].trim();
      if (t.indexOf('#EXT-X-STREAM-INF') === 0) {
        var m = /RESOLUTION=\d+x(\d+)/.exec(t);
        height = m ? parseInt(m[1], 10) : 0;
      } else if (t && t.charAt(0) !== '#' && height >= 0) {
        out.push(fmt(absUrl(t, base), true, height > 0 ? height + 'p' : 'auto', height));
        height = -1;
      }
    }
    return out.sort(function (a, b) { return b.height - a.height; });
  }

  /** @param {string} url @param {boolean} isHls @param {string} label @param {number} height @returns {Format} */
  function fmt(url, isHls, label, height) {
    return { url: url, isHls: isHls, label: label, height: height, english: true, referer: '', enSubs: false, enAudio: false };
  }

  /** @param {string} t @returns {string} */
  function normTitle(t) {
    return String(t || '').toLowerCase().replace(/[^a-z0-9]+/g, '');
  }

  /** @param {string} url @param {string} referer @param {number} [timeout] @param {any} [headers] @returns {Promise<string|null>} */
  async function get(url, referer, timeout, headers) {
    var r = await http({ url: url, referer: referer || '', timeout: timeout || 10, headers: headers });
    return r && r.code === 200 ? r.body : null;
  }

