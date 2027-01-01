import assert from 'node:assert';
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

globalThis.window = globalThis;
const doneCalls = [];
globalThis.pw = {
  http() {},
  log() {},
  exec(id, code) {
    let res;
    try {
      const ctx = vm.createContext(Object.assign(Object.create(null), {
        atob: globalThis.atob,
        btoa: globalThis.btoa,
        TextEncoder: globalThis.TextEncoder,
        TextDecoder: globalThis.TextDecoder,
      }));
      const result = vm.runInContext(String(code), ctx, { timeout: 1000 });
      res = { result: typeof result === 'string' ? result : String(result ?? '') };
    } catch (e) {
      res = { error: (e && e.name) || 'ERR' };
    }
    window.__pwBridge.execDone(id, JSON.stringify(res));
  },
  done(id, out) {
    doneCalls.push({ id, out });
  },
  fail(id, msg) {
    throw new Error(`pw.fail ${id}: ${msg}`);
  },
};

new Function(fs.readFileSync(path.join(ROOT, 'app/src/main/assets/providers.js'), 'utf8'))();

function fixture() {
  const text = fs.readFileSync(path.join(ROOT, 'app/src/test/resources/pick_order.txt'), 'utf8');
  const lines = text.split('\n').map((l) => l.trim()).filter((l) => l && !l.startsWith('#'));
  const split = lines.indexOf('order');
  const formats = lines.slice(0, split).map((l) => {
    const [url, label, height, english, enSubs, enAudio] = l.split('|');
    return {
      url,
      label,
      height: Number(height),
      english: english === 'true',
      enSubs: enSubs === 'true',
      enAudio: enAudio === 'true',
      isHls: true,
      referer: '',
    };
  });
  return { formats, order: lines.slice(split + 1) };
}

test('pick order matches the shared fixture', () => {
  const { formats, order } = fixture();
  assert.deepEqual(window.__pwRank(formats).map((f) => f.url), order);
});

test('shared pipeline ranks, dedups and picks the same as the phone', () => {
  const { formats, order } = fixture();
  const dup = Object.assign({}, formats.find((f) => f.url === order[0]), { url: 'duplicate' });
  const out = window.__pwPipeline({ formats: formats.concat([dup]), subs: [] });
  const got = out.formats.map((f) => f.url);
  assert.deepEqual(got.filter((u) => u !== 'duplicate'), order);
  assert.equal(got.indexOf('duplicate'), got.indexOf(order[0]) + 1);
  assert.equal(out.pick.url, order[0]);
});

test('shared pipeline sinks blocked hosts and binds subs per format', () => {
  const formats = [
    { url: 'https://good.example/a', label: 'leg-1080p', height: 1080, enSubs: true, isHls: false },
    { url: 'https://bad.example/b', label: 'leg-720p', height: 720, enSubs: true, isHls: false },
  ];
  const subs = [
    { label: 'English', url: 's1', src: 'leg' },
    { label: 'Other', url: 's2', src: 'other' },
  ];
  const out = window.__pwPipeline({ formats, subs, blocked: ['bad.example'] });
  assert.deepEqual(out.formats.map((f) => f.url), ['https://good.example/a', 'https://bad.example/b']);
  assert.equal(out.pick.url, 'https://good.example/a');
  assert.deepEqual(out.usable.map((s) => s.url), ['s1']);
  assert.deepEqual(window.__pwSubsFor({ label: 'rock-x' }, subs), []);
});

test('pick order does not mutate the input', () => {
  const { formats } = fixture();
  const before = formats.map((f) => f.url);
  window.__pwRank(formats);
  assert.deepEqual(formats.map((f) => f.url), before);
});

test('bridge sort returns the same order', () => {
  const { formats, order } = fixture();
  doneCalls.length = 0;
  window.__pwSort('x1', JSON.stringify(formats));
  assert.equal(doneCalls.length, 1);
  assert.deepEqual(JSON.parse(doneCalls[0].out).order, order);
});

test('pref audio dub lifts dub formats above subs', () => {
  const sub = { url: 'sub', label: 'hianime-1080p', height: 1080, english: true, enSubs: true, enAudio: false, isHls: true };
  const dub = { url: 'dub', label: 'hianime-dub-1080p', height: 1080, english: true, enSubs: false, enAudio: false, dub: 'English', isHls: true };
  assert.deepEqual(window.__pwRank([sub, dub]).map((f) => f.url), ['sub', 'dub']);
  assert.deepEqual(window.__pwRank([sub, dub], { prefAudio: 2 }).map((f) => f.url), ['dub', 'sub']);
  doneCalls.length = 0;
  window.__pwSort('p1', JSON.stringify([sub, dub]), JSON.stringify({ prefAudio: 2 }));
  assert.deepEqual(JSON.parse(doneCalls[0].out).order, ['dub', 'sub']);
});

test('auto prefers streams with subs over higher resolution without', () => {
  const noSubs = { url: 'bad-1080', label: 'videasy-1080p', height: 1080, english: true, enSubs: false, enAudio: false, isHls: true };
  const withSubs = { url: 'good-2160', label: 'light-auto', height: 2160, english: true, enSubs: true, enAudio: true, isHls: true };
  assert.deepEqual(window.__pwRank([noSubs, withSubs]).map((f) => f.url), ['good-2160', 'bad-1080']);
  assert.deepEqual(window.__pwRank([noSubs, withSubs], { prefQualities: [1080, 720, 2160, 1440, 0] }).map((f) => f.url), ['bad-1080', 'good-2160']);
});

test('pref quality puts the chosen rung first', () => {
  const rung = (h) => ({ url: String(h), label: 'hianime-' + h + 'p', height: h, english: true, enSubs: true, enAudio: false, isHls: true });
  const list = [rung(1080), rung(720), rung(480)];
  assert.deepEqual(window.__pwRank(list).map((f) => f.url), ['1080', '720', '480']);
  assert.deepEqual(window.__pwRank(list, { prefQuality: 1 }).map((f) => f.url), ['720', '1080', '480']);
  assert.deepEqual(window.__pwRank(list, { prefQuality: 4 }).map((f) => f.url), ['1080', '720', '480']);
  assert.deepEqual(window.__pwRank([rung(2160)], { prefQuality: 1 }).map((f) => f.url), ['2160']);
});

test('off-rung heights follow their nearest rung', () => {
  const rung = (h) => ({ url: String(h), label: 'hianime-' + h + 'p', height: h, english: true, enSubs: true, enAudio: false, isHls: true });
  const list = [rung(720), rung(1088), rung(480)];
  assert.deepEqual(window.__pwRank(list, { prefQualities: [1080, 720, 2160, 1440, 0] }).map((f) => f.url), ['1088', '720', '480']);
});

test('pref quality order ranks rungs by the dragged list and auto catches the rest', () => {
  const rung = (h) => ({ url: String(h), label: 'hianime-' + h + 'p', height: h, english: true, enSubs: true, enAudio: false, isHls: true });
  const list = [rung(1080), rung(720), rung(480), rung(2160)];
  assert.deepEqual(window.__pwRank(list, { prefQualities: [720, 1080, 2160, 0] }).map((f) => f.url), ['720', '1080', '2160', '480']);
  assert.deepEqual(window.__pwRank(list, { prefQualities: [1080, 2160, 720, 0] }).map((f) => f.url), ['1080', '2160', '720', '480']);
  assert.deepEqual(window.__pwRank(list, { prefQualities: [2160, 720, 1080, 0] }).map((f) => f.url), ['2160', '720', '1080', '480']);
  assert.deepEqual(window.__pwRank(list, { prefQualities: [0, 1080, 720, 2160] }).map((f) => f.url), ['2160', '1080', '720', '480']);
});

test('pref audio languages order dubbed rungs', () => {
  const sub = { url: 'sub', label: 'hianime-1080p', height: 1080, english: true, enSubs: true, enAudio: false, isHls: true };
  const dubEn = { url: 'dubEn', label: 'hianime-dub-1080p', height: 1080, english: true, enSubs: false, enAudio: false, dub: 'English', isHls: true };
  const dubEs = { url: 'dubEs', label: 'vidora-dub-1080p', height: 1080, english: false, enSubs: false, enAudio: false, dub: 'Spanish', isHls: true };
  const list = [sub, dubEn, dubEs];
  assert.deepEqual(window.__pwRank(list, { prefAudio: 2, prefAudioLangs: ['Spanish', 'English'] }).map((f) => f.url), ['dubEs', 'dubEn', 'sub']);
  assert.deepEqual(window.__pwRank(list, { prefAudio: 2, prefAudioLangs: ['English', 'Spanish'] }).map((f) => f.url), ['dubEn', 'dubEs', 'sub']);
});

test('legs that cannot serve the title are skipped', () => {
  assert.equal(window.__pwSkip('vap', { kind: 'movie', imdb: '' }), true);
  assert.equal(window.__pwSkip('vap', { kind: 'movie', imdb: 'tt1' }), false);
  assert.equal(window.__pwSkip('paradise', { kind: 'movie', season: '1', title: 'x' }), true);
  assert.equal(window.__pwSkip('paradise', { kind: 'tv', season: '2', title: 'x' }), true);
  assert.equal(window.__pwSkip('paradise', { kind: 'tv', season: '1', title: 'x' }), false);
  assert.equal(window.__pwSkip('hianime', { kind: 'movie' }), false);
  assert.equal(window.__pwSkip('hianime', { kind: 'movie', isAnim: false }), false);
  assert.equal(window.__pwSkip('hianime', { kind: 'movie', isAnim: true }), false);
  assert.equal(window.__pwSkip('hianime', { kind: 'tv' }), false);
  assert.equal(window.__pwSkip('love', { kind: 'movie' }), false);
});

test('legs report skipped instead of empty', async () => {
  doneCalls.length = 0;
  window.__pwRun('x2', 'paradise', JSON.stringify({ kind: 'movie', season: '1', title: 'x' }));
  await new Promise((r) => setTimeout(r, 0));
  assert.equal(doneCalls.length, 1);
  assert.equal(JSON.parse(doneCalls[0].out).skipped, true);
});

test('hianime skips non-animation titles from TMDB', async () => {
  doneCalls.length = 0;
  const prevHttp = globalThis.pw.http;
  globalThis.pw.http = (id, json) => {
    const req = JSON.parse(json);
    if (req.url.includes('/movie/1058424')) {
      window.__pwBridge.httpDone(
        id,
        JSON.stringify({
          code: 200,
          body: JSON.stringify({
            title: 'Hope',
            genres: [{ id: 878, name: 'Science Fiction' }],
          }),
        })
      );
    }
  };
  try {
    window.__pwRun('x3', 'hianime', JSON.stringify({
      kind: 'movie',
      tmdbId: '1058424',
      tmdbKey: 'k',
      tmdbBase: 'https://api.themoviedb.org/3',
    }));
    await new Promise((r) => setTimeout(r, 10));
    assert.equal(doneCalls.length, 1);
    const res = JSON.parse(doneCalls[0].out);
    assert.equal(res.skipped, true);
    assert.deepEqual(res.formats, []);
  } finally {
    globalThis.pw.http = prevHttp;
  }
});

test('hianime rejects title mismatches from AniList', async () => {
  doneCalls.length = 0;
  const prevHttp = globalThis.pw.http;
  globalThis.pw.http = (id, json) => {
    const req = JSON.parse(json);
    if (req.url.includes('/movie/109445')) {
      window.__pwBridge.httpDone(
        id,
        JSON.stringify({
          code: 200,
          body: JSON.stringify({
            title: 'Frozen',
            genres: [{ id: 16, name: 'Animation' }],
          }),
        })
      );
    } else if (req.url.includes('graphql.anilist.co')) {
      window.__pwBridge.httpDone(
        id,
        JSON.stringify({
          code: 200,
          body: JSON.stringify({
            data: {
              Page: {
                media: [{
                  idMal: 61492,
                  title: { romaji: 'Entotsu-machi no Poupelle', english: 'Chimney Town' },
                  synonyms: [],
                }],
              },
            },
          }),
        })
      );
    }
  };
  try {
    window.__pwRun('x4', 'hianime', JSON.stringify({
      kind: 'movie',
      tmdbId: '109445',
      tmdbKey: 'k',
      tmdbBase: 'https://api.themoviedb.org/3',
    }));
    await new Promise((r) => setTimeout(r, 10));
    assert.equal(doneCalls.length, 1);
    const res = JSON.parse(doneCalls[0].out);
    assert.equal(res.skipped, undefined);
    assert.deepEqual(res.formats, []);
  } finally {
    globalThis.pw.http = prevHttp;
  }
});

function withHttp(handler, run) {
  const prev = globalThis.pw.http;
  globalThis.pw.http = handler;
  return Promise.resolve()
    .then(run)
    .finally(() => {
      globalThis.pw.http = prev;
    });
}

test('net79 skips titles the mirror does not carry', async () => {
  doneCalls.length = 0;
  await withHttp(
    (id) => {
      window.__pwBridge.httpDone(id, JSON.stringify({ code: 200, body: '{"ok":true,"noSource":true}' }));
    },
    async () => {
      window.__pwRun('n1', 'net79', JSON.stringify({ kind: 'movie', tmdbId: '414906' }));
      await new Promise((r) => setTimeout(r, 10));
    }
  );
  assert.equal(doneCalls.length, 1);
  assert.equal(JSON.parse(doneCalls[0].out).skipped, true);
});

test('net79 maps streams to formats and keeps only English subs', async () => {
  doneCalls.length = 0;
  const srt = 'https://cacdn.example/subtitle/en.srt';
  let asked = '';
  await withHttp(
    (id, json) => {
      asked = JSON.parse(json).url;
      window.__pwBridge.httpDone(
        id,
        JSON.stringify({
          code: 200,
          body: JSON.stringify({
            ok: true,
            fallbackHls: '/api/loffe/tt1',
            streams: [
              { url: 'https://cdn.example/720.mp4', resolution: 720 },
              { url: 'https://cdn.example/2160.mp4', resolution: 2160 },
              { url: 'https://cdn.example/480.mp4', resolution: 480 },
            ],
            captions: [
              { lang: 'en', name: 'English', url: 'https://net79.cc/api/proxy/video?url=' + encodeURIComponent(srt) },
              { lang: 'ar', name: 'Arabic', url: 'https://net79.cc/api/proxy/video?url=x' },
            ],
          }),
        })
      );
    },
    async () => {
      window.__pwRun('n2', 'net79', JSON.stringify({ kind: 'tv', tmdbId: '66732', season: '2', episode: '3' }));
      await new Promise((r) => setTimeout(r, 10));
    }
  );
  assert.match(asked, /type=tv&season=2&episode=3/);
  const res = JSON.parse(doneCalls[0].out);
  assert.deepEqual(res.formats.map((f) => f.height), [2160, 720, 480, 0]);
  assert.deepEqual(res.subs.map((s) => s.url), [srt]);
  assert.equal(res.formats[0].enSubs, true);
  assert.equal(res.formats[0].isHls, false);
  assert.equal(res.formats[3].isHls, true);
});

const STREAM_SEED = 'testseed.forTestingOnly-1234567890';
const STREAM_CIPHER =
  '7jD6xRME49QVXtBvLRMCz-1Fe2jzCT-erLBtYvLbt5JZzi3F94HRXn9StAww6AO2ZgQe6mK2hkESWqOIkJUdqfsqBuEZS15ZFKPQXCLKT6hWy4PuJ0Vqe9tgL7tvJzpEAYKABNWYW-cxFf7Xy7gSwzqKO64HNOm_uo_T04ScftcrIgtyc4_bO2CfPtnwWVk4O7-dW2KJUKgTsGOSXaX9gAyL-RHeSYsFWGFIacCD2lzZ20CiwGzMJ3zs4e7kz5UYKwSfNlpbrGbB4OrbDJFLAxzS6nX8guLHAWwhHWAq6Kd8FE9joiQUQtcwPKj71D_ZDgVK6Q';

test('videasy decrypts its sources payload via /seed', async () => {
  doneCalls.length = 0;
  const asked = [];
  await withHttp(
    (id, json) => {
      const url = JSON.parse(json).url;
      asked.push(url);
      if (/^callback/.test(url)) return;
      if (url.includes('/seed?mediaId=1596275')) {
        window.__pwBridge.httpDone(id, JSON.stringify({ code: 200, body: JSON.stringify({ seed: STREAM_SEED, ttlMs: 30000 }) }));
      } else if (url.includes('/miami/sources')) {
        window.__pwBridge.httpDone(id, JSON.stringify({ code: 200, body: STREAM_CIPHER }));
      }
    },
    async () => {
      window.__pwRun(
        'v1',
        'videasy',
        JSON.stringify({ kind: 'movie', tmdbId: '1596275', title: 'Test', imdb: 'tt37180686', cfg: { api: 'https://api.wecollege.net', player: 'https://www.vidy.st', cities: ['miami'] } })
      );
      await new Promise((r) => setTimeout(r, 10));
    }
  );
  const res = JSON.parse(doneCalls[0].out);
  assert.deepEqual(res.formats.map((f) => f.height), [2160, 1080]);
  assert.equal(res.formats[0].isHls, true);
  assert.equal(res.formats[0].label, 'videasy-2160p');
  assert.equal(res.formats[0].enSubs, false);
  assert.deepEqual(res.subs, []);
  assert.match(asked.find((u) => u.includes('/sources')), /enc=2/);
});

test('videasy returns empty when /seed is rate limited', async () => {
  doneCalls.length = 0;
  await withHttp(
    (id, json) => {
      window.__pwBridge.httpDone(id, JSON.stringify({ code: 429, body: '{"error":"rate_limited"}' }));
    },
    async () => {
      window.__pwRun('v2', 'videasy', JSON.stringify({ kind: 'movie', tmdbId: '1596275', title: 'Test', cfg: { cities: ['miami'] } }));
      await new Promise((r) => setTimeout(r, 10));
    }
  );
  const res = JSON.parse(doneCalls[0].out);
  assert.deepEqual(res.formats, []);
});

test('allanime needs a tmdb key to search by title', () => {
  assert.equal(window.__pwSkip('allanime', {}), true);
  assert.equal(window.__pwSkip('allanime', { tmdbKey: 'k' }), false);
});

test('allanime skips live action titles from TMDB', async () => {
  doneCalls.length = 0;
  await withHttp(
    (id, json) => {
      const req = JSON.parse(json);
      if (req.url.includes('/movie/1058424')) {
        window.__pwBridge.httpDone(
          id,
          JSON.stringify({
            code: 200,
            body: JSON.stringify({ title: 'Hope', genres: [{ id: 878, name: 'Science Fiction' }] }),
          })
        );
      }
    },
    async () => {
      window.__pwRun('aa1', 'allanime', JSON.stringify({
        kind: 'movie',
        tmdbId: '1058424',
        tmdbKey: 'k',
        tmdbBase: 'https://api.themoviedb.org/3',
      }));
      await new Promise((r) => setTimeout(r, 10));
    }
  );
  assert.equal(doneCalls.length, 1);
  assert.equal(JSON.parse(doneCalls[0].out).skipped, true);
});

test('allanime answers empty when the crypto chunk cannot be read', async () => {
  doneCalls.length = 0;
  const asked = [];
  await withHttp(
    (id, json) => {
      const req = JSON.parse(json);
      asked.push(req.url);
      if (req.url.includes('api.themoviedb.org')) {
        window.__pwBridge.httpDone(
          id,
          JSON.stringify({ code: 200, body: JSON.stringify({ name: 'Solo Leveling', genres: [{ id: 16 }] }) })
        );
      } else if (req.url.includes('api.mkissa.net/api')) {
        window.__pwBridge.httpDone(
          id,
          JSON.stringify({ code: 200, body: JSON.stringify({ data: { shows: { edges: [{ _id: 'x1', name: 'Solo Leveling', englishName: 'Solo Leveling', availableEpisodes: { sub: 1, dub: 1 } }] } } }) })
        );
      } else {
        // site answers without app entry, discovery gives up
        window.__pwBridge.httpDone(id, JSON.stringify({ code: 200, body: '<html></html>' }));
      }
    },
    async () => {
      window.__pwRun('aa2', 'allanime', JSON.stringify({
        kind: 'tv',
        tmdbId: '127532',
        season: '1',
        episode: '1',
        tmdbKey: 'k',
        tmdbBase: 'https://api.themoviedb.org/3',
      }));
      await new Promise((r) => setTimeout(r, 30));
    }
  );
  const res = JSON.parse(doneCalls[0].out);
  assert.deepEqual(res.formats, []);
  assert.equal(res.skipped, undefined);
  assert.ok(asked.some((u) => u.startsWith('https://mkissa.to')));
});

test('vidora reads mbox mp4 tracks without leg subs', async () => {
  doneCalls.length = 0;
  await withHttp(
    (id, json) => {
      const u = JSON.parse(json).url;
      let body = '{}';
      if (u.includes('/mbox')) body = JSON.stringify({ server: 'Lyra', subtitles: [], tracks: [
        { quality: '1080p', lang: 'Original', mode: 'original', codec: 'hevc', url: 'https://cdn.example/v1080.mp4' },
        { quality: '720p', lang: 'Original', mode: 'original', codec: 'hevc', url: 'https://cdn.example/v720.mp4' },
        { quality: '1080p', lang: 'English', mode: 'dub', codec: 'h264', url: 'https://cdn.example/en1080.mp4' },
        { quality: '1080p', lang: 'Spanish (LatAm)', mode: 'dub', codec: 'h264', url: 'https://cdn.example/es1080.mp4' },
      ] });
      window.__pwBridge.httpDone(id, JSON.stringify({ code: 200, body }));
    },
    async () => {
      window.__pwRun('vo3', 'vidora', JSON.stringify({
        kind: 'movie', tmdbId: '1690098', title: 'Test', imdb: 'tt42576213',
        cfg: { mbox: 'https://stream.hls.lol/mbox', referer: 'https://vidora.ac/' },
      }));
      await new Promise((r) => setTimeout(r, 20));
    }
  );
  const res = JSON.parse(doneCalls[0].out);
  assert.deepEqual(res.formats.map((f) => f.label), ['vidora-1080p', 'vidora-720p', 'vidora-1080p', 'vidora-1080p']);
  assert.deepEqual(res.formats.map((f) => f.height), [1080, 720, 1080, 1080]);
  assert.equal(res.formats[2].dub, 'English');
  assert.equal(res.formats[3].dub, 'Spanish (LatAm)');
  assert.equal(res.formats[0].enSubs, false);
  assert.deepEqual(res.subs, []);
});

test('vidora skips atlantic placeholder tracks', async () => {
  doneCalls.length = 0;
  await withHttp(
    (id, json) => {
      const u = JSON.parse(json).url;
      let body = '{}';
      if (u.includes('/mbox')) body = JSON.stringify({ server: 'Lyra', subtitles: [], tracks: [
        { quality: '1080p', lang: 'English', mode: 'original', codec: 'h264', url: 'https://atlantic.st/edge-x/official/abc.mp4' },
        { quality: '720p', lang: 'English', mode: 'original', codec: 'h264', url: 'https://cdn.example/v720.mp4' },
      ] });
      window.__pwBridge.httpDone(id, JSON.stringify({ code: 200, body }));
    },
    async () => {
      window.__pwRun('vo4', 'vidora', JSON.stringify({
        kind: 'movie', tmdbId: '1690098', title: 'Test', imdb: 'tt42576213',
        cfg: { mbox: 'https://stream.hls.lol/mbox', referer: 'https://vidora.ac/' },
      }));
      await new Promise((r) => setTimeout(r, 20));
    }
  );
  const res = JSON.parse(doneCalls[0].out);
  assert.deepEqual(res.formats.map((f) => f.label), ['vidora-720p']);
});

test('hianime resolves a movie to its own entry, not the series', async () => {
  doneCalls.length = 0;
  const asked = [];
  await withHttp(
    (id, json) => {
      const req = JSON.parse(json);
      asked.push(req.url);
      let code = 200;
      let body = '';
      if (req.url.includes('/movie/503314')) {
        body = JSON.stringify({ title: 'Dragon Ball Super: Broly', genres: [{ id: 16, name: 'Animation' }] });
      } else if (req.url.includes('graphql.anilist.co')) {
        const search = JSON.parse(req.body).variables.s;
        const media = search === 'Dragon Ball Super: Broly'
          ? [
              { idMal: 30694, format: 'TV', episodes: 131, title: { romaji: 'Dragon Ball Super', english: 'Dragon Ball Super' } },
              { idMal: 36946, format: 'MOVIE', episodes: 1, title: { romaji: 'Dragon Ball Super: Broly', english: 'Dragon Ball Super: Broly' } },
            ]
          : [{ idMal: 30694, format: 'TV', episodes: 131, title: { romaji: 'Dragon Ball Super', english: 'Dragon Ball Super' } }];
        body = JSON.stringify({ data: { Page: { media } } });
      }
      window.__pwBridge.httpDone(id, JSON.stringify({ code, body }));
    },
    async () => {
      window.__pwRun('h5', 'hianime', JSON.stringify({
        kind: 'movie', tmdbId: '503314', tmdbKey: 'k', tmdbBase: 'https://api.themoviedb.org/3',
      }));
      await new Promise((r) => setTimeout(r, 10));
    }
  );
  assert.ok(asked.some((u) => u.includes('/stream/mal/36946/1/')));
  assert.ok(!asked.some((u) => u.includes('/stream/mal/30694/')));
});

test('hianime never maps a movie to a TV entry', async () => {
  doneCalls.length = 0;
  const asked = [];
  await withHttp(
    (id, json) => {
      const req = JSON.parse(json);
      asked.push(req.url);
      let body = '';
      if (req.url.includes('/movie/503314')) {
        body = JSON.stringify({ title: 'Dragon Ball Super: Broly', genres: [{ id: 16, name: 'Animation' }] });
      } else if (req.url.includes('graphql.anilist.co')) {
        body = JSON.stringify({
          data: {
            Page: {
              media: [{ idMal: 36946, format: 'TV', episodes: 131, title: { romaji: 'Dragon Ball Super: Broly', english: 'Dragon Ball Super: Broly' } }],
            },
          },
        });
      }
      window.__pwBridge.httpDone(id, JSON.stringify({ code: 200, body }));
    },
    async () => {
      window.__pwRun('h6', 'hianime', JSON.stringify({
        kind: 'movie', tmdbId: '503314', tmdbKey: 'k', tmdbBase: 'https://api.themoviedb.org/3',
      }));
      await new Promise((r) => setTimeout(r, 10));
    }
  );
  assert.deepEqual(JSON.parse(doneCalls[0].out).formats, []);
  assert.ok(!asked.some((u) => u.includes('/stream/mal/')));
});

test('pinoy unpacks the player packer through the sandbox exec', async () => {
  doneCalls.length = 0;
  const PACKED = String.raw`eval(function(p,a,c,k,e,d){e=function(c){return(c<a?'':e(parseInt(c/a)))+((c=c%a)>35?String.fromCharCode(c+29):c.toString(36))};if(!''.replace(/^/,String)){while(c--)d[e(c)]=k[c]||e(c);p=p.replace(/\w+/g,function(a){return d[a]||a});return p}return p}('0 1={"2":"3://4.5/6.7"};',62,8,'var|p|file|https|cdn|example|movie|mp4'.split('|'),0,{}))`;
  await withHttp(
    (id, json) => {
      const req = JSON.parse(json);
      let body = '';
      if (req.url.includes('/tv/999/season/1/episode/2')) {
        body = JSON.stringify({ air_date: '2026-01-05' });
      } else if (req.url.includes('/search.php')) {
        body = '<a href="/watch/test-show-january-5-2026.html">x</a>';
      } else if (req.url.includes('/watch/test-show-january-5-2026')) {
        body = '<a href="https://player.example.com/watch.php?v=abc123">play</a>';
      } else if (req.url.includes('player.example.com/watch.php')) {
        body = '<script>' + PACKED + '</script>';
      }
      window.__pwBridge.httpDone(id, JSON.stringify({ code: 200, body }));
    },
    async () => {
      window.__pwRun('p9', 'pinoy', JSON.stringify({
        kind: 'tv', tmdbId: '999', season: '1', episode: '2', title: 'Test Show', tmdbKey: 'k',
        tmdbBase: 'https://api.themoviedb.org/3',
        cfg: { tv: 'https://www.teleserye.su' },
      }));
      await new Promise((r) => setTimeout(r, 50));
    }
  );
  const res = JSON.parse(doneCalls[0].out);
  assert.equal(res.formats.length, 1);
  assert.equal(res.formats[0].url, 'https://cdn.example/movie.mp4');
  assert.equal(res.formats[0].label, 'pinoy-auto');
});

test('http rejects after its timeout when the bridge never answers', async () => {
  const prevHttp = globalThis.pw.http;
  globalThis.pw.http = () => {};
  try {
    await assert.rejects(window.__pwHttp({ url: 'https://x.invalid/', timeout: 1 }), /timeout/);
  } finally {
    globalThis.pw.http = prevHttp;
  }
});

test('leg results are normalized at the choke point', () => {
  const out = window.__pwNormalize({
    formats: [
      { url: 'https://a/x.m3u8', label: 'x-1080p', height: 1080 },
      { url: '', label: 'bad', height: 720 },
      { url: 'https://a/y.m3u8', height: '720' },
      null,
    ],
    subs: [
      { label: 'English', url: 'https://s/e.vtt' },
      { url: '', label: 'x' },
      { url: 'https://s/u.vtt' },
    ],
    skipped: true,
  });
  assert.deepEqual(out.formats.map((f) => f.url), ['https://a/x.m3u8', 'https://a/y.m3u8']);
  assert.equal(out.formats[1].height, 0);
  assert.equal(out.formats[1].label, '');
  assert.deepEqual(out.subs.map((s) => s.url), ['https://s/e.vtt', 'https://s/u.vtt']);
  assert.equal(out.subs[1].label, 'Unknown');
  assert.equal(out.skipped, true);
  assert.throws(() => window.__pwNormalize(null));
});

test('every configured leg is registered', async () => {
  const cfg = JSON.parse(fs.readFileSync(path.join(ROOT, 'app/src/main/assets/providers.json'), 'utf8'));
  const prevHttp = globalThis.pw.http;
  globalThis.pw.http = (id) => {
    window.__pwBridge.httpDone(id, JSON.stringify({ error: 'ERR' }));
  };
  try {
    for (const name of Object.keys(cfg.legs)) {
      doneCalls.length = 0;
      window.__pwRun('smoke-' + name, name, JSON.stringify({
        tmdbId: '1', kind: 'movie', season: '1', episode: '1', title: 'Test',
        tmdbKey: 'testkey', tmdbBase: 'https://api.themoviedb.org/3',
        cfg: cfg.legs[name] || {},
      }));
      const deadline = Date.now() + 10000;
      while (!doneCalls.length && Date.now() < deadline) {
        await new Promise((r) => setTimeout(r, 10));
      }
      assert.equal(doneCalls.length, 1, name + ' should answer');
      const out = JSON.parse(doneCalls[0].out);
      assert.ok(Array.isArray(out.formats), name + ' formats array');
      assert.ok(Array.isArray(out.subs), name + ' subs array');
    }
  } finally {
    globalThis.pw.http = prevHttp;
  }
});
