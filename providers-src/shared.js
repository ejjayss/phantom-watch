  function empty() {
    return { formats: [], subs: [] };
  }

  /** @param {string} url @param {string} referer @param {number} timeout @returns {Promise<string|null>} */
  async function raw(url, referer, timeout) {
    var r = await http({ url: url, referer: referer || '', timeout: timeout || 8 });
    return r && !r.error ? r.body : null;
  }

  /** @param {string} url @param {string} referer @param {any} body @param {number} timeout @returns {Promise<any>} */
  async function postJson(url, referer, body, timeout) {
    var r = await http({ url: url, referer: referer, method: 'POST', body: body, timeout: timeout || 10 });
    if (!r || r.error || r.code !== 200) return null;
    try { return JSON.parse(r.body); } catch (e) { return null; }
  }

  function enRenditions(text) {
    var re = /#EXT-X-MEDIA:[^\r\n]*/g;
    var m, subs = false, audio = false;
    while ((m = re.exec(text)) !== null) {
      if (!/LANGUAGE="?en/.test(m[0])) continue;
      if (m[0].indexOf('TYPE=SUBTITLES') >= 0) subs = true;
      if (m[0].indexOf('TYPE=AUDIO') >= 0) audio = true;
    }
    return { subs: subs, audio: audio };
  }

  function introOf(io) {
    return io && io.end > io.start ? { start: io.start, end: io.end } : null;
  }

  function urlencode(s) {
    return encodeURIComponent(s)
      .replace(/[!'()~]/g, function (c) { return '%' + c.charCodeAt(0).toString(16).toUpperCase(); })
      .replace(/%20/g, '+');
  }

  function maxHeight(list) {
    return list.length ? Math.max.apply(null, list.map(function (f) { return f.height; })) : 0;
  }

  // cinesrc light -> lightspeed.st, cdn gates on Origin not Referer (404 Removed)
  // and only master carries audio group, rungs are video only so a rung
  // picked from master plays silent
