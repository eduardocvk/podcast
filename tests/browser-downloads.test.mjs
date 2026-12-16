import test from 'node:test';
import assert from 'node:assert/strict';
import { browserDownloads, startBrowserDownload, pauseBrowserDownload } from '../docs/browser-downloads.js';

test('la descarga web conserva los bytes durante la pausa y continúa en el mismo flujo', async t => {
  const previous = globalThis.window;
  globalThis.window = new EventTarget();
  t.after(() => { globalThis.window = previous; });
  let stream;
  const body = new ReadableStream({ start(controller) { stream = controller; } });
  const fetch = t.mock.method(globalThis, 'fetch', async () => new Response(body, {
    headers: { 'Content-Type': 'audio/mpeg', 'Content-Length': '12' },
  }));
  const tick = () => new Promise(resolve => setImmediate(resolve));
  startBrowserDownload({ key: 'demo', audio: 'https://example.test/demo.mp3', duration: 120 });
  pauseBrowserDownload('demo', true);
  stream.enqueue(new Uint8Array(4));
  await tick();
  assert.equal(browserDownloads()[0].state, 'paused');
  assert.equal(browserDownloads()[0].bytes, 0);
  pauseBrowserDownload('demo', false);
  await tick();
  assert.equal(browserDownloads()[0].bytes, 4);
  pauseBrowserDownload('demo', true);
  stream.enqueue(new Uint8Array(4));
  stream.enqueue(new Uint8Array(4));
  await tick();
  assert.equal(browserDownloads()[0].state, 'paused');
  assert.ok(browserDownloads()[0].bytes < 12);
  pauseBrowserDownload('demo', false);
  await tick();
  assert.equal(browserDownloads()[0].bytes, 12);
  assert.equal(fetch.mock.callCount(), 1);
  stream.error(new Error('Corte de prueba'));
  await tick();
  assert.equal(browserDownloads()[0].state, 'error');
});
