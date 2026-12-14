'use strict';
// runs shipped providers.js headless, same contract probe.js uses
const { AsyncLocalStorage } = require('node:async_hooks');
const vm = require('node:vm');
const { Worker, isMainThread, parentPort, workerData } = require('node:worker_threads');

const UA = process.env.PW_UA ||
  'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36';

const BUDGET = { paradise: 32000, hianime: 30000 };

// defined inside the context so no host object ever crosses the boundary
const SANDBOX_GLOBALS = `
globalThis.atob = function (s) {
  var t = String(s).replace(/[^A-Za-z0-9+/=]/g, '');
  var pad = t.length % 4;
  if (pad) t += '===='.slice(pad);
  var out = '';
  for (var i = 0; i < t.length; i += 4) {
    var n = 0;
    for (var j = 0; j < 4; j++) {
      var c = t.charAt(i + j);
      var v = c === '=' ? 0 : 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/'.indexOf(c);
      n = (n << 6) | v;
    }
    out += String.fromCharCode((n >> 16) & 255);
    if (t.charAt(i + 2) !== '=') out += String.fromCharCode((n >> 8) & 255);
    if (t.charAt(i + 3) !== '=') out += String.fromCharCode(n & 255);
  }
  return out;
};
globalThis.btoa = function (s) {
  var alpha = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/';
  var out = '';
  for (var i = 0; i < s.length; i += 3) {
    var a = s.charCodeAt(i) & 255;
    var b = i + 1 < s.length ? s.charCodeAt(i + 1) & 255 : 0;
    var c = i + 2 < s.length ? s.charCodeAt(i + 2) & 255 : 0;
    out += alpha.charAt(a >> 2);
    out += alpha.charAt(((a & 3) << 4) | (b >> 4));
    out += i + 1 < s.length ? alpha.charAt(((b & 15) << 2) | (c >> 6)) : '=';
    out += i + 2 < s.length ? alpha.charAt(c & 63) : '=';
  }
  return out;
};
globalThis.TextEncoder = function () {};
globalThis.TextEncoder.prototype.encode = function (str) {
  var bin = encodeURIComponent(String(str)).replace(/%([0-9A-Fa-f]{2})/g, function (_, h) {
    return String.fromCharCode(parseInt(h, 16));
  });
  var out = new Uint8Array(bin.length);
  for (var i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i) & 255;
  return out;
};
globalThis.TextDecoder = function () {};
globalThis.TextDecoder.prototype.decode = function (input) {
  var bytes = input instanceof Uint8Array ? input : new Uint8Array(input || []);
  var bin = '';
  for (var i = 0; i < bytes.length; i += 32768) {
    bin += String.fromCharCode.apply(null, bytes.subarray(i, i + 32768));
  }
  try { return decodeURIComponent(escape(bin)); } catch (e) { return bin; }
};
`;

// vm timeouts cannot bound work queued through Promise: the callback runs
// after runInContext returns, on this thread, forever. Run the code in a
// worker instead so a timeout can terminate every queued callback.
if (!isMainThread) {
  let res;
  try {
    const ctx = vm.createContext(Object.create(null));
    vm.runInContext(SANDBOX_GLOBALS, ctx, { timeout: 1000 });
    const result = vm.runInContext(String(workerData.code), ctx, { timeout: 1000 });
    ctx.__pwResult = result;
    res = { result: vm.runInContext('String(globalThis.__pwResult ?? "")', ctx, { timeout: 1000 }) };
  } catch (e) {
    res = { error: (e && e.name) || 'ERR' };
  }
  // let queued microtasks drain first: an endless one never reaches the
  // timer below, so the parent timeout terminates this worker instead
  setTimeout(() => parentPort.postMessage(res), 0);
}

function runSandbox(code) {
  return new Promise((resolve) => {
    let settled = false;
    const w = new Worker(__filename, { workerData: { code: String(code) } });
    const timer = setTimeout(() => finish({ error: 'Error' }), 3000);
    const finish = (res) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      w.terminate();
      resolve(res);
    };
    w.once('message', finish);
    w.once('error', (e) => finish({ error: (e && e.name) || 'ERR' }));
  });
}

function init(src) {
  const pending = new Map();
  let seq = 0;

  globalThis.window = globalThis;
  globalThis.pw = {
    http(id, json) {
      const req = JSON.parse(json);
      const headers = { 'user-agent': UA };
      if (req.referer) headers.referer = req.referer;
      if (req.headers) for (const k of Object.keys(req.headers)) headers[k.toLowerCase()] = req.headers[k];
      const method = String(req.method || 'GET').toUpperCase();
      const init = {
        headers,
        method,
        redirect: 'follow',
        signal: AbortSignal.timeout(Math.min(20, Math.max(1, req.timeout || 10)) * 1000),
      };
      if (method !== 'GET' && method !== 'HEAD' && req.body != null) {
        init.body = req.body;
        if (!headers['content-type']) headers['content-type'] = req.contentType || 'application/json';
      }
      fetch(req.url, init)
        .then(async (r) => {
          const body = await r.text();
          const h = {};
          r.headers.forEach((v, k) => { (h[k] ||= []).push(v); });
          globalThis.__pwBridge.httpDone(id, JSON.stringify({ code: r.status, headers: h, body }));
        })
        .catch((e) => globalThis.__pwBridge.httpDone(id, JSON.stringify({ error: e.name || 'ERR' })));
    },
    log() {},
    exec(id, code) {
      runSandbox(code).then((res) => globalThis.__pwBridge.execDone(id, JSON.stringify(res)));
    },
    done(id, out) {
      const p = pending.get(id);
      if (!p) return;
      pending.delete(id);
      let v = null;
      try { v = JSON.parse(out); } catch (e) {}
      p.ok(v);
    },
    fail(id, msg) {
      const p = pending.get(id);
      if (!p) return;
      pending.delete(id);
      p.bad(msg);
    },
  };

  new Function(src)();

  function runLeg(leg, args) {
    const id = 'p' + (++seq);
    const budget = BUDGET[leg] || 20000;
    return new Promise((resolve) => {
      const timer = setTimeout(() => {
        pending.delete(id);
        resolve({ r: null, err: 'timeout' });
      }, budget);
      pending.set(id, {
        ok: (r) => { clearTimeout(timer); resolve({ r }); },
        bad: (e) => { clearTimeout(timer); resolve({ r: null, err: e }); },
      });
      globalThis.__pwRun(id, leg, JSON.stringify(args));
    });
  }

  return {
    runLeg,
    rank: (formats) => globalThis.__pwRank(formats) || [],
    pipeline: (input) => globalThis.__pwPipeline(input) || { formats: [], subs: [], pick: null, usable: [] },
    topTier: (f) => !!globalThis.__pwTopTier(f),
    skip: (leg, ctx) => globalThis.__pwSkip(leg, ctx),
  };
}

module.exports = { init, UA, SANDBOX_GLOBALS, runSandbox };
