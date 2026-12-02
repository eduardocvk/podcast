import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import { runInNewContext } from 'node:vm';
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

test('el gesto táctil continúa cuando un elemento de la tarjeta pierde la captura', () => {
  const source = readFileSync(new URL('../docs/app.js', import.meta.url), 'utf8');
  const gestureCode = source.slice(source.indexOf('function enableGlobalSwipe('), source.indexOf('function listView('));
  const listeners = new Map();
  const row = {
    childNodes: [],
    dataset: {},
    classList: { add() {}, toggle() {}, remove() {} },
    append() {},
    addEventListener(name, handler) { listeners.set(name, handler); },
    getBoundingClientRect: () => ({ left: 10, right: 310, width: 300 }),
    setPointerCapture() { assert.fail('El toque debe conservar la captura implícita'); },
  };
  const commits = [];
  runInNewContext(gestureCode + '\nenableGlobalSwipe(row, "global", "episodio");', {
    row, performance, completesPlaylistSwipe, selectedEpisodes: new Set(),
    element: () => ({ style: {}, append() {}, setAttribute() {} }),
    persist: task => task({}), render() {}, notice() {},
    applyGlobalSwipe: (_, listId, key, right) => commits.push([listId, key, right]),
  });
  const target = { closest: () => null };
  const event = { pointerId: 7, pointerType: 'touch', isPrimary: true, button: 0, target, clientX: 160, clientY: 100 };
  const send = (name, changes = {}) => listeners.get(name)({ ...event, ...changes });
  send('pointerdown');
  send('pointermove', { clientX: 305 });
  send('lostpointercapture');
  assert.equal(row.dataset.swipe, 'move');
  send('pointerup', { clientX: 305 });
  assert.deepEqual(commits, [['global', 'episodio', true]]);

  send('pointerdown');
  send('pointermove', { clientX: 15 });
  assert.equal(row.dataset.swipe, 'remove');
  send('pointerup', { clientX: 15 });
  assert.deepEqual(commits[1], ['global', 'episodio', false]);

  send('pointerdown');
  send('pointermove', { clientX: 15 });
  send('pointercancel');
  send('pointerup', { clientX: 15 });
  assert.equal(commits.length, 2);
});
