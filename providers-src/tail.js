  var legs = {
    love: love, rock: rock, vix: vix, zee: zee, light: light,
    paradise: paradise, vap: vap, vidlink: vidlink, hianime: hianime, pinoy: pinoy,
    net79: net79, videasy: videasy, allanime: allanime, vidora: vidora, moviebox: moviebox,
  };

  try {
    pw.log('subtle=' + !!(window.crypto && window.crypto.subtle) + ' secure=' + window.isSecureContext);
  } catch (e) {}
  window.__pwBridge = { httpDone: bridgeDone, httpFail: bridgeFail, voeDone: bridgeDone, execDone: bridgeDone };
  window.__pwRank = pwRank;
  window.__pwSkip = pwSkip;
  window.__pwPipeline = pwPipeline;
  window.__pwTopTier = pwTopTier;
  window.__pwSubsFor = pwSubsFor;
  window.__pwHttp = http;
  window.__pwNormalize = normalized;
  window.__pwSort = function (id, formatsJson, prefsJson) {
    var list, prefs = {};
    try { list = JSON.parse(formatsJson); } catch (e) { pw.fail(id, 'sort args'); return; }
    try { if (prefsJson) prefs = JSON.parse(prefsJson) || {}; } catch (e) { prefs = {}; }
    var order = pwRank(list, prefs).map(function (f) { return f.url; });
    pw.done(id, JSON.stringify({ order: order }));
  };
  window.__pwRun = function (id, name, argsJson) {
    var args;
    try { args = JSON.parse(argsJson); } catch (e) { pw.fail(id, 'args ' + e); return; }
    args.http = http;
    args.log = function (m) { try { pw.log(String(m)); } catch (e) {} };
    var fn = legs[name];
    if (!fn) { pw.fail(id, 'unknown leg ' + name); return; }
    Promise.resolve().then(function () { return fn(args); })
      .then(function (r) { pw.done(id, JSON.stringify(normalized(r))); })
      .catch(function (e) { pw.fail(id, String(e && e.message || e)); });
  };
})();
