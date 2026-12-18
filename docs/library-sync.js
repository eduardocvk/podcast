const endpoint = 'https://odbvjlvjgudvjklnnaym.supabase.co/functions/v1/podcast-library-sync';
const storageKey = 'eduardocvk-podcast-library-sync-v1';
const alphabet = '23456789ABCDEFGHJKLMNPQRSTUVWXYZ';
const codePattern = /^[23456789ABCDEFGHJKLMNPQRSTUVWXYZ]{26}$/;
const empty = () => ({ podcasts: [], playlists: [], history: [] });
const equal = (a, b) => JSON.stringify(a) === JSON.stringify(b);

function normalizedEpisode(item) {
  let id = item.id;
  if (typeof id !== 'string' || !id.trim()) {
    try {
      const parts = JSON.parse(item.key);
      if (Array.isArray(parts) && typeof parts[1] === 'string') id = parts[1];
    } catch { /* Older keys can be plain strings. */ }
    if (typeof id !== 'string' || !id.trim()) id = item.key;
  }
  return { id: id.slice(0, 2048), title: item.title.slice(0, 300), date: (item.date || '').slice(0, 40), audio: item.audio,
    mime: (item.mime || '').slice(0, 80), key: item.key, podcast: (item.podcast || '').slice(0, 300),
    ...(Number.isFinite(item.duration) ? { duration: item.duration } : {}), ...(item.artwork ? { artwork: item.artwork } : {}) };
}

export function librarySnapshot(library, history) {
  return {
    podcasts: library.podcasts.map(({ feed, catalogueId, title, author, artwork }) => ({ feed, catalogueId: catalogueId || '', title, author: author || '', ...(artwork ? { artwork } : {}) })),
    playlists: library.playlists.map(({ id, name, entries }) => ({ id, name, entries: entries.filter(item => !isLocalAudio(item)).map(normalizedEpisode) })),
    history: history.filter(item => !isLocalAudio(item) && Number.isSafeInteger(item.updatedAt) && Number.isFinite(item.position) && typeof item.complete === 'boolean')
      .map(item => ({ ...normalizedEpisode(item), position: item.position, complete: item.complete, updatedAt: item.updatedAt })),
  };
}

function mapBy(values, key) { return new Map(values.map(value => [value[key], value])); }

function mergedItems(base, local, remote, key, reconcile) {
  const before = mapBy(base, key), here = mapBy(local, key), there = mapBy(remote, key);
  const result = [];
  for (const id of new Set([...there.keys(), ...here.keys(), ...before.keys()])) {
    const old = before.get(id), a = here.get(id), b = there.get(id);
    const item = equal(a, b) || equal(b, old) ? a : equal(a, old) ? b : reconcile(old, a, b);
    if (item !== undefined) result.push(item);
  }
  return result;
}

function mergePlaylist(old, a, b) {
  // An edit to a playlist survives a simultaneous deletion on another device.
  if (!a || !b) return a ?? b;
  const before = old?.entries || [];
  const entries = mergedItems(before, a.entries, b.entries, 'key', (_, here, there) => {
    if (!here || !there) return undefined;
    return { ...there, ...(!there.artwork && here.artwork ? { artwork: here.artwork } : {}),
      ...(!Number.isFinite(there.duration) && Number.isFinite(here.duration) ? { duration: here.duration } : {}) };
  });
  const ids = new Set(entries.map(entry => entry.key));
  const common = before.filter(entry => ids.has(entry.key)).map(entry => entry.key);
  const existing = new Set(common);
  const localOrder = a.entries.filter(entry => existing.has(entry.key)).map(entry => entry.key);
  const remoteOrder = b.entries.filter(entry => existing.has(entry.key)).map(entry => entry.key);
  const localReordered = !equal(localOrder, common) && equal(remoteOrder, common);
  const ordered = new Set((localReordered ? a : b).entries.map(entry => entry.key));
  const index = mapBy(entries, 'key');
  for (const id of index.keys()) ordered.add(id);
  const name = b.name === old?.name ? a.name : b.name;
  return { id: a.id, name, entries: [...ordered].filter(id => index.has(id)).map(id => index.get(id)) };
}

// Global is the pending queue. Only a local finish tells us which other list
// to remove from. Shared history alone must not erase saved copies.
export function pruneFinished(playlists, history, finished = []) {
  const keys = new Map(), audio = new Map();
  for (const record of history) {
    for (const [map, id] of [[keys, record.key], [audio, record.audio]]) {
      if (id && (!map.has(id) || map.get(id).updatedAt < record.updatedAt)) map.set(id, record);
    }
  }
  return playlists.map(list => {
    const global = list.name.trim().toLowerCase() === 'global';
    const removed = new Set(finished.filter(item => item.playlistId === list.id).map(item => item.key));
    if (!global && !removed.size) return list;
    const entries = list.entries.filter(entry => {
      if (!global) return !removed.has(entry.key);
      const direct = keys.get(entry.key), alias = audio.get(entry.audio);
      const latest = alias && (!direct || alias.updatedAt > direct.updatedAt) ? alias : direct;
      return !latest?.complete;
    });
    return entries.length === list.entries.length ? list : { ...list, entries };
  });
}

export function mergeSnapshots(base, local, remote) {
  const merged = {
    podcasts: mergedItems(base.podcasts, local.podcasts, remote.podcasts, 'feed', (_, a, b) => a && b ? b : undefined),
    playlists: mergedItems(base.playlists, local.playlists, remote.playlists, 'id', mergePlaylist),
    history: mergedItems(base.history, local.history, remote.history, 'key', (_, a, b) =>
      !a || !b ? a ?? b : (a.updatedAt > b.updatedAt ? a : b))
      .sort((a, b) => b.updatedAt - a.updatedAt || a.key.localeCompare(b.key)).slice(0, 250),
  };
  merged.playlists = pruneFinished(merged.playlists, merged.history);
  return merged;
}

function readMeta() {
  try {
    const stored = JSON.parse(localStorage.getItem(storageKey));
    return codePattern.test(stored?.key) && stored.base && Number.isInteger(stored.revision) ? stored : null;
  } catch { return null; }
}

function cleanCode(value) { return value.toUpperCase().replace(/[\s-]/g, ''); }
function generateCode() { return Array.from(crypto.getRandomValues(new Uint8Array(26)), value => alphabet[value & 31]).join(''); }

export function displayCode(value) { return value.match(/.{1,5}/g).join(' '); }

async function request(code, method, data, since) {
  const url = new URL(endpoint);
  if (since !== undefined) url.searchParams.set('since', since);
  const response = await fetch(url, {
    method,
    headers: { 'X-Podcast-Library': code, ...(data ? { 'Content-Type': 'application/json' } : {}) },
    body: data ? JSON.stringify(data) : undefined,
    signal: AbortSignal.timeout(14000),
  });
  const payload = await response.json();
  if (!response.ok) {
    const error = new Error(payload.error || 'No se pudo sincronizar.');
    error.status = response.status;
    throw error;
  }
  return payload;
}

export function createLibrarySync({ getSnapshot, applySnapshot, onState }) {
  let link = readMeta();
  let running = null;
  let scheduled;
  let due = Infinity;
  let message = '';

  function remember(next) {
    if (next) localStorage.setItem(storageKey, JSON.stringify(next));
    else localStorage.removeItem(storageKey);
    link = next;
  }

  function status() { return { code: link?.key, at: link?.updatedAt, running: Boolean(running), message }; }
  function update(text = '') { message = text; onState(status()); }

  function launch(task) {
    if (running) return running;
    running = Promise.resolve().then(task).finally(() => { running = null; onState(status()); });
    update();
    return running;
  }

  function schedule(delay = 4500) {
    if (!link) return;
    const deadline = Date.now() + delay;
    if (deadline >= due) return;
    clearTimeout(scheduled);
    due = deadline;
    scheduled = setTimeout(() => {
      due = Infinity;
      void sync().catch(() => {});
    }, delay);
  }

  function install(baseBeforeRequest, sent, key, server) {
    // Merge edits made during the request back into the server result before updating local storage.
    const latest = getSnapshot();
    const applied = equal(baseBeforeRequest, latest) ? sent : mergeSnapshots(baseBeforeRequest, latest, sent);
    if (!equal(applied, latest)) applySnapshot(applied);
    remember({ key, base: sent, revision: server.revision, updatedAt: new Date().toISOString() });
    if (!equal(applied, sent)) schedule();
  }

  async function synchronize(key, baseline, firstRemote) {
    let remote = firstRemote;
    for (let attempt = 0; attempt < 3; attempt++) {
      remote ??= await request(key, 'GET', undefined, attempt === 0 ? baseline.revision : undefined);
      const state = remote.snapshot ?? baseline.base;
      const local = getSnapshot();
      const merged = mergeSnapshots(baseline.base, local, state);
      try {
        const saved = equal(merged, state) ? remote : await request(key, 'PUT', { revision: remote.revision, snapshot: merged });
        install(local, merged, key, saved);
        return;
      } catch (error) {
        if (error.status !== 409 || attempt === 2) throw error;
        remote = null;
      }
    }
  }

  function sync() {
    if (!link) return Promise.resolve();
    if (!navigator.onLine) { update('Sin conexión. Tus cambios siguen guardados aquí.'); return Promise.resolve(); }
    return launch(async () => {
      try { await synchronize(link.key, link); update(); }
      catch (error) {
        update(error.status === 404 ? 'La biblioteca compartida ya no existe. Puedes desvincular este dispositivo.' : 'La sincronización quedó pendiente. Tus cambios siguen guardados aquí.');
        throw error;
      }
    });
  }

  function create() {
    if (link || running) return Promise.reject(new Error('Ya hay una biblioteca vinculada o un envío en curso.'));
    return launch(async () => {
      const key = generateCode(), local = getSnapshot();
      const server = await request(key, 'POST', { snapshot: local });
      install(local, local, key, server);
    });
  }

  function join(text) {
    if (link || running) return Promise.reject(new Error('Ya hay una biblioteca vinculada o un envío en curso.'));
    const key = cleanCode(text);
    if (!codePattern.test(key)) return Promise.reject(new Error('Introduce un código privado de 26 caracteres.'));
    return launch(async () => {
      await synchronize(key, { base: empty() });
    });
  }

  function unlink(deleteRemote = false) {
    if (!link || running) return Promise.reject(new Error('Espera a que termine la sincronización.'));
    return launch(async () => {
      if (deleteRemote) await request(link.key, 'DELETE');
      clearTimeout(scheduled);
      due = Infinity;
      remember(null);
      update();
    });
  }

  function resume() { if (link && !document.hidden) void sync().catch(() => {}); }
  function start() {
    window.addEventListener('online', resume);
    window.addEventListener('focus', resume);
    function flush() {
      if (!link || due === Infinity) return;
      clearTimeout(scheduled);
      due = Infinity;
      void sync().catch(() => {});
    }
    window.addEventListener('pagehide', flush);
    window.addEventListener('podcast-player-paused', flush);
    document.addEventListener('visibilitychange', () => { if (document.hidden) flush(); });
    window.addEventListener('offline', () => { if (link) update('Sin conexión. Tus cambios siguen guardados aquí.'); });
    document.addEventListener('visibilitychange', resume);
    setInterval(resume, 15000);
    resume();
  }

  return { status, start, schedule, sync, create, join, unlink };
}
export function isLocalAudio(episode) {
  return /^https:\/\/podcast\.local\/local-audio\/[a-f0-9-]{36}$/.test(episode?.audio);
}

export function restoreLocalAudio(playlists, previous) {
  const saved = new Map(previous.map(list => [list.id, list.entries]));
  return playlists.map(list => {
    const entries = [...list.entries];
    (saved.get(list.id) || []).forEach((item, index) => {
      if (isLocalAudio(item)) entries.splice(index, 0, item);
    });
    return { ...list, entries };
  });
}


