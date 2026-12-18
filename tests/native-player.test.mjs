import assert from 'node:assert/strict';
import test from 'node:test';
import { createNativePlayer } from '../docs/native-player.js';

function setup() {
  const elements = new Map();
  const document = new EventTarget();
  document.getElementById = id => {
    if (!elements.has(id)) elements.set(id, {
      hidden: true, classList: new Set(), setAttribute() {},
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
  assert.deepEqual(fixture.calls.slice(2), [['toggle'], ['skip', 30], ['skip', -30], ['seek', 41]]);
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

test('notifica finales naturales con y sin playlist y conserva la lista de origen', () => {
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
  assert.deepEqual(removals.map(({ key, playlistId }) => [key, playlistId]), [['first', 'global'], ['fuera-de-playlist', undefined]]);
  assert.equal(fixture.history().find(item => item.key === 'second').position, 20);
});

test('actualiza el tiempo sin reconstruir la ficha y vuelve a resolverla al cambiar la biblioteca', () => {
  const fixture = setup();
  let version = 0, presentations = 0, durations = 0;
  fixture.setState({ episode: first, playing: true, duration: 120, position: 1 });
  createNativePlayer(fixture.bridge, () => {}, () => null, () => durations++, () => {},
    episode => { presentations++; return { ...episode, podcast: 'Programa ' + version }; }, () => version);
  for (let position = 2; position <= 60; position++) {
    fixture.setState({ episode: first, playing: true, duration: 120, position });
    fixture.tick();
  }
  assert.equal(presentations, 1);
  assert.equal(durations, 1);
  assert.equal(fixture.get('native-player-time').textContent, '1:00 / 2:00');
  version++;
  fixture.tick();
  assert.equal(fixture.get('player-show').textContent, 'Programa 1');
  fixture.setState({ episode: second, playing: false, duration: 90, position: 0 });
  fixture.tick();
  assert.equal(fixture.get('player-title').textContent, 'Segundo');
  assert.equal(fixture.get('native-player-toggle').textContent, 'Reproducir');
});

test('si Android rechaza la cola, conserva el audio actual y explica el error', () => {
  const fixture = setup();
  fixture.setState({ episode: first, playing: true, duration: 60, position: 11 });
  fixture.bridge.load = () => false;
  const player = createNativePlayer(fixture.bridge, () => {}, () => null);
  player.play([second]);
  fixture.tick();
  assert.equal(fixture.get('player-title').textContent, first.title);
  assert.equal(fixture.get('native-player-toggle').disabled, false);
  assert.equal(fixture.get('status').hidden, false);
  assert.match(fixture.get('status').textContent, /No se pudo preparar/);
});

test('usa la velocidad del programa sin sobrescribirla al cambiar un episodio y refleja el servicio', () => {
  const fixture = setup();
  const feed = 'https://example.test/series';
  const episode = { ...first, key: JSON.stringify([feed, first.id]) };
  localStorage.setItem('podcast-speed-v1', '1.2');
  localStorage.setItem('podcast-rates-v1', JSON.stringify({ [feed]: 1.6 }));
  const player = createNativePlayer(fixture.bridge, () => {}, () => null);
  const speed = fixture.get('player-speed');
  player.play([episode,second]);
  assert.equal(fixture.calls.at(-1)[3],1.6);
  speed.value = '1.8';
  speed.onchange();
  assert.deepEqual(fixture.calls.at(-1),['speed',1.8]);
  assert.equal(localStorage.getItem('podcast-speed-v1'),'1.2');
  fixture.setState({ episode:second, playing:true, speed:1.2, duration:40, position:5 });
  fixture.tick();
  assert.equal(speed.value,'1.2');
  player.play([second]);
  assert.equal(fixture.calls.at(-1)[3],1.2);
  player.play([episode]);
  assert.equal(fixture.calls.at(-1)[3],1.6);
});

test('actualiza el tiempo restante y retira el siguiente episodio al final de la cola', () => {
  const fixture = setup();
  const next = [];
  fixture.setState({ episode: first, next: second, position: 15, duration: 95, playing: true });
  createNativePlayer(fixture.bridge, () => {}, () => null, undefined, undefined, undefined, undefined,
    episode => next.push(episode?.key));
  assert.equal(fixture.get('player-elapsed').textContent, '0:15');
  assert.equal(fixture.get('player-remaining').textContent, '−1:20');
  fixture.setState({ episode: second, position: 0, duration: 0, playing: false });
  fixture.tick();
  assert.equal(fixture.get('player-remaining').textContent, '—');
  assert.deepEqual(next, ['second', undefined]);
});
