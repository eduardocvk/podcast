import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import test from 'node:test';

const source = await readFile(new URL('../docs/library-sync.js', import.meta.url));
const { librarySnapshot, mergeSnapshots, restoreLocalAudio } = await import(`data:text/javascript;base64,${source.toString('base64')}`);

const entry = key => ({ key });
const list = (entries, name = 'Correr') => ({ id: 'list-1', name, entries: entries.map(entry) });
const library = (playlists = [], history = []) => ({ playlists, history, podcasts: [] });
const keys = result => result.playlists[0].entries.map(item => item.key);

test('mantiene el audio local en Android y omite sus datos de la biblioteca compartida', () => {
  const normal = { key: 'podcast', id: 'one', title: 'Episodio', audio: 'https://example.test/one.mp3' };
  const local = { key: 'local', audio: 'https://podcast.local/local-audio/00000000-0000-0000-0000-000000000000' };
  const playlists = [{ id: 'list-1', name: 'Correr', entries: [normal, local] }];
  const history = [{ ...local, position: 15, complete: false, updatedAt: 100 }];
  const shared = librarySnapshot(library(playlists, history), history);
  assert.deepEqual(keys(shared), ['podcast']);
  assert.deepEqual(shared.history, []);
  assert.deepEqual(restoreLocalAudio([{ ...playlists[0], name: 'Viaje', entries: [normal] }], playlists),
    [{ ...playlists[0], name: 'Viaje' }]);
});

test('recupera el ID del historial antiguo generado por el widget para sincronizar Correr', () => {
  const key = JSON.stringify(['https://example.test/feed', 'guid-del-episodio']);
  const old = { key, title: 'Episodio', audio: 'https://example.test/one.mp3', position: 15, complete: false, updatedAt: 100 };
  const shared = librarySnapshot(library([list([])], [old]), [old]);
  assert.equal(shared.history[0].id, 'guid-del-episodio');
  assert.equal(shared.history[0].key, key);
  assert.equal(shared.history[0].position, 15);
  assert.equal(old.id, undefined);
});

test('preserva el orden remoto y las adiciones de ambos dispositivos', () => {
  const baseline = library([list(['a', 'b', 'c'])]);
  const local = library([list(['a', 'b', 'c', 'd'], 'Cambió el nombre')]);
  const remote = library([list(['c', 'b', 'a', 'e'])]);
  const result = mergeSnapshots(baseline, local, remote);
  assert.equal(result.playlists[0].name, 'Cambió el nombre');
  assert.deepEqual(keys(result), ['c', 'b', 'a', 'e', 'd']);
});

test('respeta una eliminación y combina el cambio de orden y una adición', () => {
  const baseline = library([list(['a', 'b', 'c'])]);
  const local = library([list(['c', 'a'])]);
  const remote = library([list(['a', 'b', 'c', 'd'])]);
  assert.deepEqual(keys(mergeSnapshots(baseline, local, remote)), ['c', 'a', 'd']);
});

test('mantiene una edición simultánea a la eliminación de la lista', () => {
  const baseline = library([list(['a', 'b'])]);
  assert.deepEqual(mergeSnapshots(baseline, library(), library([list(['a', 'b', 'c'])])).playlists,
    [list(['a', 'b', 'c'])]);
});

test('si ambos reordenan los episodios comunes, gana el orden ya guardado', () => {
  const baseline = library([list(['a', 'b', 'c'])]);
  const local = library([list(['b', 'a', 'c'])]);
  const remote = library([list(['a', 'c', 'b'])]);
  assert.deepEqual(keys(mergeSnapshots(baseline, local, remote)), ['a', 'c', 'b']);
});

test('conserva el progreso más reciente aunque su posición sea menor', () => {
  const baseline = { key: 'pod-1', updatedAt: 100, position: 100, complete: false };
  const finished = { ...baseline, updatedAt: 200, position: 0, complete: true };
  const stale = { ...baseline, updatedAt: 150, position: 300 };
  assert.deepEqual(mergeSnapshots(library([], [baseline]), library([], [finished]), library([], [stale])).history, [finished]);
});
