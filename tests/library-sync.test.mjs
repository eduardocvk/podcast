import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import test from 'node:test';

const source = await readFile(new URL('../docs/library-sync.js', import.meta.url));
const { createLibrarySync, pruneFinished, librarySnapshot, mergeSnapshots, restoreLocalAudio } = await import(`data:text/javascript;base64,${source.toString('base64')}`);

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

test('las actualizaciones sucesivas no posponen la sincronización y la pausa vacía el envío pendiente', async t => {
  const events = new EventTarget();
  const doc = new EventTarget();
  const requests = [];
  const timers = new Map();
  const snapshot = { podcasts: [], playlists: [], history: [] };
  const meta = { key: 'A'.repeat(26), revision: 1, base: snapshot };
  const globals = {
    document: doc, window: events, navigator: { onLine: true },
    localStorage: { getItem: () => JSON.stringify(meta), setItem() {} },
    setInterval() {}, setTimeout(fn, delay) { timers.set(fn, delay); return fn; }, clearTimeout(id) { timers.delete(id); },
    fetch: async (_, options) => {
      requests.push(options.method);
      return { ok: true, json: async () => ({ revision: 1, snapshot }) };
    },
  };
  for (const [key, value] of Object.entries(globals)) {
    const old = Object.getOwnPropertyDescriptor(globalThis, key);
    Object.defineProperty(globalThis, key, { value, configurable: true, writable: true });
    t.after(() => old ? Object.defineProperty(globalThis, key, old) : delete globalThis[key]);
  }
  const client = createLibrarySync({ getSnapshot: () => snapshot, applySnapshot() {}, onState() {} });
  client.start();
  await client.sync();
  client.schedule(10000);
  const first = [...timers.keys()][0];
  client.schedule(10000);
  assert.ok(timers.has(first));
  doc.hidden = true;
  events.dispatchEvent(new Event('podcast-player-paused'));
  assert.equal(timers.size, 0);
  assert.equal(client.status().running, true);
  await client.sync();
  assert.deepEqual(requests, ['GET','GET']);
});

test('Global descarta escuchados al sincronizar sin borrar otras copias ni el historial', () => {
  const global = list(['one','two'], ' Global ');
  const running = { ...list(['one','two']), id:'run' };
  const saved = { ...list(['one'],'Guardados'), id:'saved' };
  const old = library([global,running,saved]);
  const done = { key:'one', updatedAt:123, complete:true, position:0 };
  const remote = { ...old, history:[done] };
  const clean = mergeSnapshots(old,old,remote);
  assert.deepEqual(keys(clean),['two']);
  assert.deepEqual(clean.history,[done]);
  assert.deepEqual(clean.playlists.slice(1),[running,saved]);
  assert.deepEqual(mergeSnapshots(remote,clean,remote),clean);
  const local = pruneFinished(old.playlists,[done],[{...done,playlistId:'run'}]);
  assert.deepEqual(local.map(l=>l.entries.map(e=>e.key)),[['two'],['two'],['one']]);
});

test('Global reconoce el audio importado y respeta una nueva escucha posterior', () => {
  const audio='https://example.test/one.mp3';
  const global={id:'g',name:'Global',entries:[{key:'one',audio}]};
  const done={key:'import',audio,updatedAt:10,complete:true};
  assert.deepEqual(pruneFinished([global],[done])[0].entries,[]);
  const recent={key:'one',audio,updatedAt:20,complete:false,position:30};
  assert.deepEqual(pruneFinished([global],[recent,done]),[global]);
});
