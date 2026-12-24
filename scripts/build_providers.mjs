// rebuild the shipped providers.js bundle from providers-src parts, in order
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const parts = [
  'providers-src/core.js',
  'providers-src/legs/love.js',
  'providers-src/legs/rock.js',
  'providers-src/shared.js',
  'providers-src/legs/light.js',
  'providers-src/legs/zee.js',
  'providers-src/legs/vix.js',
  'providers-src/legs/vap.js',
  'providers-src/legs/vidlink.js',
  'providers-src/legs/hianime.js',
  'providers-src/legs/paradise.js',
  'providers-src/legs/pinoy.js',
  'providers-src/legs/videasy.js',
  'providers-src/legs/net79.js',
  'providers-src/legs/allanime.js',
  'providers-src/legs/moviebox.js',
  'providers-src/legs/vidora.js',
  'providers-src/tail.js',
];
const bundle = parts.map((p) => fs.readFileSync(path.join(ROOT, p), 'utf8')).join('');
const out = path.join(ROOT, 'app/src/main/assets/providers.js');
if (process.argv.includes('--check')) {
  if (fs.readFileSync(out, 'utf8') !== bundle) {
    console.error('providers.js is stale, run node scripts/build_providers.mjs');
    process.exit(1);
  }
} else {
  fs.writeFileSync(out, bundle);
}
