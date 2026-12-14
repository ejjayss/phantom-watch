import test from 'node:test';
import assert from 'node:assert/strict';
import { createHmac } from 'node:crypto';
import { b64, unb64, sig, proxyUrl } from './index.js';
import { rewrite } from './playlist.js';

test('base64url round trips unicode', () => {
  const s = 'https://cdn.test/üñ?x=1&y=2';
  assert.equal(unb64(b64(s)), s);
});

test('signature matches oracle hmac', async () => {
  const secret = 'unit-secret';
  const url = 'https://cdn.test/a.mp4';
  const h = b64(JSON.stringify({ 'User-Agent': 'okhttp/4.12.0' }));
  const expected = createHmac('sha256', secret).update(url + '\n' + h).digest('base64url').slice(0, 22);
  assert.equal(await sig(secret, url, h), expected);
});

test('proxy url carries headers and signature', async () => {
  const out = await proxyUrl('https://relay.test', 'https://cdn.test/a.mp4', { referer: 'https://site.test/' }, 'k');
  const q = new URL(out).searchParams;
  assert.equal(unb64(q.get('u')), 'https://cdn.test/a.mp4');
  assert.deepEqual(JSON.parse(unb64(q.get('h'))), { referer: 'https://site.test/' });
  assert.equal(q.get('s'), await sig('k', 'https://cdn.test/a.mp4', q.get('h')));
});

// same cases as backend/server/pw/playlist.test.mjs: this copy rewrites the
// same playlists on the wire, so a drift here would break playback silently
const BASE = 'https://cdn.example/hls/master.m3u8';
const link = (u) => `PROXY(${u})`;

test('rewrites URI attributes on KEY, MAP and MEDIA tags', () => {
  const src = [
    '#EXTM3U',
    '#EXT-X-TARGETDURATION:10',
    '#EXT-X-KEY:METHOD=AES-128,URI="key.bin",IV=0x00',
    '#EXT-X-MAP:URI="init.mp4"',
    '#EXT-X-MEDIA:TYPE=SUBTITLES,URI="sub/en.vtt",LANGUAGE="en"',
    'seg1.ts',
  ].join('\n');
  const out = rewrite(src, BASE, link);
  assert.match(out, /URI="PROXY\(https:\/\/cdn\.example\/hls\/key\.bin\)"/);
  assert.match(out, /URI="PROXY\(https:\/\/cdn\.example\/hls\/init\.mp4\)"/);
  assert.match(out, /URI="PROXY\(https:\/\/cdn\.example\/hls\/sub\/en\.vtt\)"/);
  assert.match(out, /^PROXY\(https:\/\/cdn\.example\/hls\/seg1\.ts\)$/m);
  assert.ok(out.includes('#EXT-X-TARGETDURATION:10'), 'non-URI tags stay untouched');
});

test('leaves a KEY tag with METHOD=NONE and no URI alone', () => {
  const out = rewrite('#EXTM3U\n#EXT-X-KEY:METHOD=NONE\nseg1.ts', BASE, link);
  assert.ok(out.startsWith('#EXTM3U\n#EXT-X-KEY:METHOD=NONE\n'));
  assert.ok(out.includes('PROXY(https://cdn.example/hls/seg1.ts)'));
});

test('preserves CRLF line endings', () => {
  const src = '#EXTM3U\r\n#EXT-X-MAP:URI="init.mp4"\r\nseg1.ts\r\n';
  const out = rewrite(src, BASE, link);
  assert.ok(out.includes('\r\n'));
  assert.ok(!/(^|[^\r])\n/.test(out), 'every newline stays CRLF');
  assert.match(out, /URI="PROXY\(https:\/\/cdn\.example\/hls\/init\.mp4\)"\r\n/);
});

test('does not follow absolute URIs through the base', () => {
  const out = rewrite('#EXT-X-MAP:URI="https://other.example/init.mp4"', BASE, link);
  assert.equal(out, '#EXT-X-MAP:URI="PROXY(https://other.example/init.mp4)"');
});
