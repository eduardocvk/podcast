import assert from 'node:assert/strict';
import test from 'node:test';
import { createPlayer, listeningHistory, replaceListeningHistory } from '../docs/player.js';

test('solo avisa del final natural y libera el audio descargado antes de reproducirlo de nuevo', () => {
  const episode = { id: 'one', key: 'one', title: 'Prueba', podcast: 'Podcast de prueba', audio: 'https://example.test/one.mp3' };
  const elements = new Map();
  const audio = Object.assign(new EventTarget(), {
    readyState: 1, currentTime: 0, pause() {}, play: async () => {},
  });
  elements.set('player-audio', audio);
  const document = new EventTarget();
  document.getElementById = id => {
    if (!elements.has(id)) elements.set(id, { dataset: {}, removeAttribute() {} });
    return elements.get(id);
  };
  document.body = { classList: { add() {}, remove() {} } };
  const previous = { document: globalThis.document, window: globalThis.window, localStorage: globalThis.localStorage };
  const storage = new Map();
  globalThis.document = document;
  globalThis.window = new EventTarget();
  globalThis.localStorage = { getItem: key => storage.get(key), setItem: (key, value) => storage.set(key, value) };
  const blob = URL.createObjectURL(new Blob(['audio de prueba']));
  const finished = [];
  try {
    const player = createPlayer(() => {}, () => blob, () => {}, records => finished.push(...records));
    player.mark(episode, true);
    player.play([episode]);
    assert.equal(audio.src, blob);
    audio.dispatchEvent(new Event('pause'));
    assert.deepEqual(finished, []);
    audio.dispatchEvent(new Event('ended'));
    assert.deepEqual(finished, [episode]);
    assert.equal(audio.src, episode.audio);
    assert.equal(listeningHistory()[0].complete, true);
  } finally {
    URL.revokeObjectURL(blob);
    Object.assign(globalThis, previous);
  }
});

test('un reproductor pausado sigue al móvil incluso al rebobinar y no devuelve una posición antigua', () => {
  const episode = { key: 'one', title: 'Prueba', podcast: 'Podcast', audio: 'https://example.test/one.mp3' };
  const audio = Object.assign(new EventTarget(), {
    readyState: 1, currentTime: 0, duration: 300, paused: true, pause() {}, play: async () => {},
    seekable: { length: 1, start: () => 0, end: () => 300 },
  });
  const doc = new EventTarget();
  const elements = new Map([['player-audio', audio]]);
  doc.getElementById = id => {
    if (!elements.has(id)) elements.set(id, { dataset: {}, removeAttribute() {} });
    return elements.get(id);
  };
  doc.body = { classList: { add() {}, remove() {} } };
  const previous = { document: globalThis.document, window: globalThis.window, localStorage: globalThis.localStorage };
  const storage = new Map();
  globalThis.document = doc;
  globalThis.window = new EventTarget();
  globalThis.localStorage = { getItem: key => storage.get(key), setItem: (key, value) => storage.set(key, value) };
  function remote(position, updatedAt) {
    replaceListeningHistory([{ ...episode, position, complete: false, updatedAt }]);
    window.dispatchEvent(new Event('podcast-snapshot-applied'));
  }
  try {
    createPlayer(() => {}).play([episode]);
    remote(120.5, 1);
    assert.equal(audio.currentTime, 120.5);
    remote(45.25, 2);
    assert.equal(audio.currentTime, 45.25);
    audio.dispatchEvent(new Event('seeked'));
    window.dispatchEvent(new Event('pagehide'));
    assert.equal(listeningHistory()[0].updatedAt, 2);
    audio.paused = false;
    remote(101, 3);
    assert.equal(audio.currentTime, 45.25);
    audio.currentTime = 51.75;
    audio.paused = true;
    audio.dispatchEvent(new Event('pause'));
    assert.equal(listeningHistory()[0].position, 51.75);
  } finally { Object.assign(globalThis, previous); }
});
