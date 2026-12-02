import assert from 'node:assert/strict';
import test from 'node:test';
import { applyGlobalSwipe, completesPlaylistSwipe } from '../docs/library.js';

test('exige un deslizamiento completo hacia cualquiera de los lados', () => {
  const row = { left: 10, right: 310, width: 300 };
  assert.equal(completesPlaylistSwipe(row, 160, 185), false);
  assert.equal(completesPlaylistSwipe(row, 160, 305), true);
  assert.equal(completesPlaylistSwipe(row, 160, 15), true);
  assert.equal(completesPlaylistSwipe(row, 47, 265), true);
  assert.equal(completesPlaylistSwipe(row, 296, 310), false);
});

test('mueve a Correr sin duplicar y quita de Global sin tocar otras listas', () => {
  const entry = { key: 'uno', audio: 'https://example.test/uno.mp3' };
  const duplicate = { ...entry, key: 'mismo-audio' };
  const second = { key: 'dos', audio: 'https://example.test/dos.mp3' };
  const global = { id: 'a', name: 'Global', entries: [entry, second] };
  const correr = { id: 'b', name: 'Correr', entries: [duplicate] };
  const other = { id: 'c', name: 'Otra', entries: [second] };
  const library = { playlists: [global, correr, other] };
  applyGlobalSwipe(library, 'a', 'uno', true);
  assert.deepEqual(global.entries, [second]);
  assert.deepEqual(correr.entries, [duplicate]);
  applyGlobalSwipe(library, 'a', 'dos', false);
  assert.deepEqual(global.entries, []);
  assert.deepEqual(other.entries, [second]);
  assert.throws(() => applyGlobalSwipe(library, 'c', 'dos', false), /Global/);
});
