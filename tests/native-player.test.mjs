import assert from 'node:assert/strict';
import test from 'node:test';
import { createNativePlayer } from '../docs/native-player.js';

function setup() {
  const elements = new Map();
  const document = new EventTarget();
  document.getElementById = id => {
    if (!elements.has(id)) elements.set(id, {
      hidden: true, setAttribute() {},
      value: '1', options: [{ value: '1' }, { value: '1.5' }],
    });
    return elements.get(id);
  };
  document.body = { classList: new Set() };
  document.body.classList.remove = document.body.classList.delete;
  const storage = new Map();
  globalThis.localStorage = { getItem: key => storage.get(key), setItem: (key, value) => storage.set(key, value) };
  globalThis.document = document;
  globalThis.window = new EventTarget();
  let tick;
  window.setInterval = callback => { tick = callback; };
  const calls = [];
  let state = {};
  let progress = [];
  const bridge = {
    state: () => JSON.stringify(state),
    progress: () => JSON.stringify(progress),
    load: (queue, index, speed) => calls.push(['load', JSON.parse(queue), index, speed]),
    acknowledge: versions => {
      const saved = JSON.parse(versions);
      calls.push(['acknowledge', saved]);
      progress = progress.filter(item => saved[item.key] !== item.updatedAt);
    },
    close: save => { calls.push(['close', save]); state = {}; },
    skip: seconds => calls.push(['skip', seconds]),
    seek: seconds => calls.push(['seek', seconds]),
    speed: rate => calls.push(['speed', rate]),
    toggle: () => calls.push(['toggle']),
  };
  const history = () => JSON.parse(storage.get('podcast-listening-v1') || '[]');
  return {
    calls, history, bridge, tick: () => tick(), get: document.getElementById,
    setState: next => { state = next; },
    setProgress: next => { progress = next; },
  };
}

const first = { key: 'first', id: '1', title: 'Primero', podcast: 'Prueba', audio: 'https://example.test/1.mp3' };
const second = { ...first, key: 'second', id: '2', title: 'Segundo' };

test('transfiere cola, reanudación, archivo descargado y controles a Android', () => {
  const fixture = setup();
  fixture.setProgress([{ ...second, position: 15, complete: false, updatedAt: 100 }]);
  const player = createNativePlayer(fixture.bridge, () => {}, episode => episode === second ? '/offline-audio/file' : null);
  player.play([{ ...first, description: 'Texto del episodio que no necesita el servicio nativo.' }, second], 1);
  assert.deepEqual(fixture.calls[1], ['load', [{ ...first, resume: 0, download: '' }, { ...second, resume: 15, download: 'file' }], 1, 1]);
  fixture.setState({ episode: second, playing: true, offline: true, duration: 95, position: 15 });
  fixture.tick();
  assert.equal(fixture.get('native-player-toggle').textContent, 'Pausar');
  assert.equal(fixture.get('native-player-time').textContent, '0:15 / 1:35');
  assert.equal(fixture.get('player-show').textContent, 'Prueba · Sin conexión');
  fixture.get('native-player-toggle').onclick();
  fixture.get('player-forward').onclick();
  fixture.get('player-back').onclick();
  fixture.get('native-player-position').value = '41';
  fixture.get('native-player-position').onchange();
  assert.deepEqual(fixture.calls.slice(2), [['toggle'], ['skip', 30], ['skip', -15], ['seek', 41]]);
});

test('recupera la posición nativa y conserva las marcas de escucha posteriores', () => {
  const fixture = setup();
  fixture.setState({ episode: first, playing: false, duration: 60, position: 22 });
  fixture.setProgress([{ ...first, position: 22, complete: false, updatedAt: 100 }]);
  const player = createNativePlayer(fixture.bridge, () => {}, () => null);
  assert.equal(fixture.get('native-player-toggle').textContent, 'Reproducir');
  assert.equal(fixture.history()[0].position, 22);
  player.mark(first, true);
  assert.deepEqual(fixture.calls[1], ['close', false]);
  fixture.setProgress([{ ...first, position: 30, complete: false, updatedAt: 101 }]);
  fixture.tick();
  assert.equal(fixture.history()[0].complete, true);
  assert.deepEqual(fixture.calls[2], ['acknowledge', { first: 101 }]);
});

test('solo solicita retirar finales naturales de una playlist y conserva la lista de origen', () => {
  const fixture = setup();
  const removals = [];
  createNativePlayer(fixture.bridge, () => {}, () => null, () => {}, records => removals.push(...records));
  fixture.setProgress([
    { ...first, playlistId: 'global', position: 0, complete: true, updatedAt: 200 },
    { ...second, playlistId: 'otra', position: 20, complete: false, updatedAt: 201 },
    { ...first, key: 'fuera-de-playlist', position: 0, complete: true, updatedAt: 202 },
  ]);
  fixture.tick();
  fixture.tick();
  assert.deepEqual(removals.map(({ key, playlistId }) => [key, playlistId]), [['first', 'global']]);
  assert.equal(fixture.history().find(item => item.key === 'second').position, 20);
});
