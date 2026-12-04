import assert from 'node:assert/strict';
import test from 'node:test';
import { playbackSpeed } from '../docs/player.js';
import { readM3u, readAudioDuration, saveLibrary } from '../docs/library.js';

test('recupera EXTINF para un episodio ya conocido sin perder su identidad', () => {
  const audio = 'https://example.test/episodio.mp3';
  const episode = { id: 'guid', key: 'feed-guid', title: 'Episodio', audio, duration: 0 };
  const playlist = '#EXTM3U\n#EXTINF:126,Nombre del M3U\n' + audio;
  assert.deepEqual(readM3u(playlist, new Map([[audio, episode]])).entries, [{ ...episode, duration: 126 }]);
  assert.equal(episode.duration, 0);
});

test('lee los metadatos de un audio y libera la carga incluso si el archivo falla', async () => {
  const previousAudio = globalThis.Audio;
  const released = [];
  globalThis.Audio = class {
    set src(url) {
      this.url = url;
      queueMicrotask(() => {
        if (url.endsWith('error')) this.onerror();
        else {
          this.duration = 125.8;
          this.onloadedmetadata();
        }
      });
    }
    removeAttribute(name) { assert.equal(name, 'src'); }
    load() { released.push(this.url); }
  };
  try {
    assert.equal(await readAudioDuration('https://example.test/audio'), 125);
    assert.equal(await readAudioDuration('https://example.test/error'), null);
    assert.equal(released.length, 2);
  } finally { globalThis.Audio = previousAudio; }
});

test('hace espacio en la caché RSS para guardar duraciones sin tocar la playlist', () => {
  const previousStorage = globalThis.localStorage;
  let stored;
  globalThis.localStorage = { setItem(_, value) {
    if (value.length > 1000) throw new DOMException('Cuota agotada', 'QuotaExceededError');
    stored = JSON.parse(value);
  } };
  const entry = { key: 'episodio', duration: 125, description: 'Descripción de la playlist' };
  const library = { podcasts: [{ episodes: [{ duration: 125, description: 'a'.repeat(2000) }] }],
    playlists: [{ entries: [entry] }] };
  try {
    saveLibrary(library);
    assert.deepEqual(stored.playlists[0].entries, [entry]);
    assert.deepEqual(stored.podcasts[0].episodes, [{ duration: 125, description: '' }]);
  } finally { globalThis.localStorage = previousStorage; }
});

test('ajusta la velocidad a décimas y respeta los límites de 0,5 y 2', () => {
  assert.equal(playbackSpeed(0.5 - 0.1), 0.5);
  assert.equal(playbackSpeed(0.8 + 0.1), 0.9);
  assert.equal(playbackSpeed(1 + 0.1), 1.1);
  assert.equal(playbackSpeed(2 + 0.1), 2);
  assert.equal(playbackSpeed(null), 1);
});
