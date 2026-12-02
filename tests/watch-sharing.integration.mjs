import assert from 'node:assert/strict';
import { createHash, randomBytes } from 'node:crypto';

const base = process.env.PODCAST_TEST_FUNCTIONS;
assert.ok(base, 'Define PODCAST_TEST_FUNCTIONS con la URL base de Edge Functions.');
const alphabet = '23456789ABCDEFGHJKLMNPQRSTUVWXYZ';
const code = () => Array.from(randomBytes(26), byte => alphabet[byte & 31]).join('');
const library = code(), other = code();
const origins = ['https://eduardocvk.github.io', 'https://podcast.local'];
const snapshot = { podcasts: [], playlists: [], history: [] };
const episodeKey = JSON.stringify(['https://publisher.org/feed', 'test']);
const episodeId = createHash('sha256').update(episodeKey).digest('hex').slice(0, 32);
const selection = { lists: [{ name: 'Correr', ids: [episodeId] }], episodes: [{ id: episodeId, key: episodeKey, title: 'Prueba', podcast: 'Prueba', url: 'https://www.w3schools.com/html/horse.mp3', artwork: 'https://www.w3schools.com/html/pic_trulli.jpg', format: 'mp3', date: '', mime: 'audio/mpeg' }] };
async function call(service, action, { method = 'GET', code, key, payload, expected = 200, origin = origins[0] } = {}) {
  const response = await fetch(`${base}/${service}${action ? `?action=${action}` : ''}`, { method,
    headers: { Origin: origin, ...(code ? { 'X-Podcast-Library': code } : {}), ...(key ? { 'X-Podcast-Key': key } : {}), ...(payload ? { 'Content-Type': 'application/json' } : {}) },
    body: payload ? JSON.stringify(payload) : undefined, signal: AbortSignal.timeout(15000) });
  const data = await response.json();
  assert.equal(response.status, expected, `${service} ${action} ${method}: ${data.error || response.statusText}`);
  return data;
}
const lib = (c, options) => call('podcast-library-sync', '', { code: c, ...options });
const watch = (action, options) => call('podcast-watch-sync', action, options);
let createdLibrary = false, createdOther = false, owner;
try {
  await lib(library, { method: 'POST', payload: { snapshot } }); createdLibrary = true;
  await lib(other, { method: 'POST', payload: { snapshot } }); createdOther = true;
  const pair = await watch('pair', { method: 'POST' });
  owner = await watch('claim', { method: 'POST', code: library, payload: { code: pair.code } });
  assert.equal((await watch('owner', { code: library, origin: origins[1] })).total, 0);
  await watch('owner', { code: other, expected: 404 });
  await watch('owner', { method: 'PUT', code: library, origin: origins[1], payload: selection });
  assert.equal((await watch('owner', { code: library })).total, 1);
  const received = await watch('watch', { key: pair.key });
  assert.equal(received.lists[0].name, 'Correr');
  assert.equal(received.episodes[0].artwork, 'https://www.w3schools.com/html/pic_trulli.jpg');
  await watch('owner', { method: 'DELETE', code: library }); owner = null;
  await watch('owner', { code: library, expected: 404 });
  console.log('Vinculación compartida: dos dispositivos, aislamiento y desvinculación verificados.');
} finally {
  if (owner) await watch('owner', { method: 'DELETE', key: owner.key });
  if (createdLibrary) await lib(library, { method: 'DELETE' });
  if (createdOther) await lib(other, { method: 'DELETE' });
}

