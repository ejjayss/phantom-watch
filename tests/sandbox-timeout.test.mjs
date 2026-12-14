import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const { runSandbox } = require('../backend/server/pw/bridge.js');

test('sandbox returns a plain result', async () => {
  const r = await runSandbox('1 + 2');
  assert.equal(r.result, '3');
});

test('sandbox bounds a queued infinite loop', async () => {
  const t0 = Date.now();
  const r = await runSandbox('Promise.resolve().then(() => { while (true) {} })');
  assert.ok(r.error, 'expected an error result');
  assert.ok(Date.now() - t0 < 8000, 'should finish well under the test timeout');
});

test('sandbox bounds a synchronous infinite loop', async () => {
  const r = await runSandbox('while (true) {}');
  assert.ok(r.error, 'expected an error result');
});
