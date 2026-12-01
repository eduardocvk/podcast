import assert from 'node:assert/strict';
import { createHash, randomBytes } from 'node:crypto';

const base = process.env.PODCAST_TEST_FUNCTIONS;
assert.ok(base, 'Define PODCAST_TEST_FUNCTIONS con la URL base de Edge Functions.');
const web = 'https://eduardocvk.github.io';
const android = 'https://podcast.local';
const alphabet = '23456789ABCDEFGHJKLMNPQRSTUVWXYZ';
const libraryCode = Array.from(randomBytes(26), byte => alphabet[byte & 31]).join('');
const unknownLibrary = Array.from(randomBytes(26), byte => alphabet[byte & 31]).join('');
const at = Math.floor(Date.now() / 1000);
const audio = 'https://www.w3schools.com/html/horse.mp3';
const item = { id: 'primero', key: JSON.stringify(['https://example.com/feed.xml', 'primero']), title: 'Episodio de prueba', date: '', audio, mime: 'audio/mpeg', podcast: 'Prueba' };
const hidden = { ...item, id: 'otro', key: JSON.stringify(['https://example.com/feed.xml', 'otro']) };
const watchId = createHash('sha256').update(item.key).digest('hex').slice(0, 32);
const otherId = createHash('sha256').update(hidden.key).digest('hex').slice(0, 32);
const snapshot = {
  podcasts: [],
  playlists: [{ id: 'listen', name: 'Senda', entries: [item] }],
  history: [{ ...item, position: 120, complete: false, updatedAt: (at - 120) * 1000 }, { ...hidden, position: 900, complete: false, updatedAt: at * 1000 }],
};

async function call(path, { method = 'GET', watchKey, code, payload, expected = 200, origin = web } = {}) {
  const response = await fetch(`${base}/${path}`, {
    method,
    headers: {
      ...(origin ? { Origin: origin } : {}), ...(watchKey ? { 'X-Podcast-Key': watchKey } : {}),
      ...(code ? { 'X-Podcast-Library': code } : {}), ...(payload ? { 'Content-Type': 'application/json' } : {}),
    },
    body: payload ? JSON.stringify(payload) : undefined,
    signal: AbortSignal.timeout(15000),
  });
  const body = await response.json();
  assert.equal(response.status, expected, `${path} ${method}: ${body?.error || response.statusText}`);
  if (origin) assert.equal(response.headers.get('access-control-allow-origin'), origin);
  return body;
}

const library = options => call('podcast-library-sync', { code: libraryCode, ...options });
const watch = (action, options) => call(`podcast-watch-sync?action=${action}`, options);
let owner;
let created = false;
try {
  await library({ method: 'POST', payload: { snapshot } });
  created = true;
  const pair = await watch('pair', { method: 'POST', origin: null });
  owner = await watch('claim', { method: 'POST', payload: { code: pair.code } });
  const selection = {
    lists: [{ name: 'Senda', ids: [watchId] }],
    episodes: [{ id: watchId, title: item.title, podcast: item.podcast, key: item.key, date: '', mime: item.mime, url: audio, format: 'mp3' }],
  };
  await watch('owner', { method: 'PUT', watchKey: owner.key, code: unknownLibrary, payload: selection, expected: 404 });
  const result = await watch('owner', { method: 'PUT', watchKey: owner.key, code: libraryCode, payload: selection });
  assert.equal(result.progressLinked, true);
  const firstBrowser = await watch('owner', { code: libraryCode });
  const mobile = await watch('owner', { code: libraryCode, origin: android });
  assert.equal(firstBrowser.total, 1);
  assert.deepEqual(mobile.lists, firstBrowser.lists);
  await watch('owner', { code: unknownLibrary, expected: 404 });
  await watch('owner', { method: 'PUT', code: libraryCode, origin: android, payload: selection });

  await watch('progress', { method: 'POST', watchKey: owner.key, payload: { events: {} }, expected: 401 });
  const exchange = (link, events = {}) => watch('progress', { method: 'POST', watchKey: pair.key, origin: null, payload: { link, events } });
  const initial = await exchange('');
  assert.equal(initial.progress[watchId].position, 120);
  assert.equal(initial.progress[otherId], undefined);
  assert.equal(initial.episodes[0].key, undefined);
  assert.equal(initial.libraryHash, undefined);
  assert.equal((await exchange('old-link', { [watchId]: { position: 2, complete: false, at } })).progress[watchId].position, 120);
  const legacy = await watch('watch', { watchKey: pair.key });
  assert.equal(legacy.revision, initial.revision);
  assert.equal(legacy.progress, undefined);
  await watch(`watch&revision=${initial.revision}`, { method: 'POST', watchKey: pair.key });
  const stale = await library({ origin: android });
  const updates = {
    [watchId]: { position: 330, complete: false, at },
    [otherId]: { position: 3, complete: false, at: at + 1 },
  };
  const merged = await exchange(initial.link, updates);
  assert.deepEqual(merged.accepted, [watchId]);
  assert.equal(merged.progress[watchId].position, 330);
  const mobileLibrary = await library({ origin: android });
  assert.equal(mobileLibrary.snapshot.history.find(entry => entry.key === item.key).position, 330);
  assert.equal(mobileLibrary.snapshot.history.find(entry => entry.key === hidden.key).position, 900);
  assert.equal(mobileLibrary.snapshot.playlists[0].name, 'Senda');
  await library({ method: 'PUT', expected: 409, payload: { revision: stale.revision, snapshot: stale.snapshot } });
  await exchange(initial.link, updates);
  assert.equal((await library()).revision, mobileLibrary.revision);
  const older = await exchange(initial.link, { [watchId]: { position: 4, complete: false, at: at - 1 } });
  assert.equal(older.progress[watchId].position, 330);
  const edited = { ...mobileLibrary.snapshot, history: mobileLibrary.snapshot.history.map(entry => entry.key === item.key
    ? { ...entry, position: 80, updatedAt: at * 1000 + 500 } : entry) };
  await library({ method: 'PUT', origin: android, payload: { revision: mobileLibrary.revision, snapshot: edited } });
  assert.equal((await exchange(initial.link, updates)).progress[watchId].position, 80);

  await watch('owner', { method: 'PUT', watchKey: owner.key, payload: { lists: [], episodes: [] } });
  const removed = await exchange(initial.link, { [watchId]: { position: 0, complete: true, at: at + 1 } });
  assert.deepEqual(removed.accepted, [watchId]);
  assert.deepEqual(removed.progress, {});
  assert.equal((await library()).snapshot.history.find(entry => entry.key === item.key).complete, true);
  await library({ method: 'DELETE' });
  created = false;
  assert.equal((await exchange(initial.link, updates)).link, '');
  console.log('Garmin ↔ biblioteca: ámbitos, posiciones, reintentos, concurrencia, selección retirada y revocación verificados.');
} finally {
  if (owner) await watch('owner', { method: 'DELETE', watchKey: owner.key });
  if (created) await library({ method: 'DELETE' });
}

