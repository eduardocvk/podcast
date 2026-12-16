let database;
let entries = [];
const transfers = new Map();
const limit = 256 * 1024 * 1024;

export function browserDownloads() { return entries; }

async function access(stores, mode, action) {
  database ||= new Promise((resolve, reject) => {
    const request = indexedDB.open('total-podcast-downloads', 1);
    request.onupgradeneeded = () => {
      request.result.createObjectStore('episodes', { keyPath: 'id' });
      request.result.createObjectStore('audio');
    };
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  }).catch(error => { database = null; throw error; });
  const db = await database;
  return new Promise((resolve, reject) => {
    const tx = db.transaction(stores, mode);
    const request = action(tx);
    tx.oncomplete = () => resolve(request?.result);
    tx.onabort = () => reject(tx.error || new Error('No se pudo guardar la descarga.'));
  });
}

function update(id, entry) {
  entries = entries.filter(item => item.id !== id);
  if (entry) entries.unshift(entry);
  window.dispatchEvent(new Event('podcast-downloads-change'));
}

export async function restoreBrowserDownloads() {
  const saved = await access(['episodes'], 'readonly', tx => tx.objectStore('episodes').getAll());
  const known = new Set(entries.map(item => item.id));
  entries.push(...saved.filter(item => !known.has(item.id)));
  window.dispatchEvent(new Event('podcast-downloads-change'));
}

export function startBrowserDownload(episode) {
  const url = new URL(episode.audio);
  if (url.protocol !== 'https:' || url.username || url.password) throw new Error('El editor debe ofrecer el audio por HTTPS.');
  const id = episode.key;
  if (entries.some(item => item.id === id && item.state !== 'error')) return;
  const entry = { id, key: id, title: episode.title, podcast: episode.podcast, audio: url.href,
    artwork: episode.artwork, duration: episode.duration, created: Date.now(), state: 'running', bytes: 0, total: 0 };
  const controller = new AbortController();
  transfers.set(id, controller);
  update(id, entry);
  void transfer(entry, controller);
}

async function transfer(entry, controller) {
  let reader;
  try {
    const response = await fetch(entry.audio, { signal: controller.signal, credentials: 'omit' });
    if (!response.ok || !response.body) throw new Error('El editor no entregó el audio.');
    const type = response.headers.get('Content-Type') || '';
    if (type && !/^(audio\/|application\/octet-stream)/i.test(type)) throw new Error('El enlace no devolvió un archivo de audio.');
    entry.total = Number(response.headers.get('Content-Length')) || 0;
    if (entry.total > limit) throw new Error('El archivo supera el límite de 256 MB de la web.');
    reader = response.body.getReader();
    const chunks = [];
    for (;;) {
      if (controller.resume) await controller.pending;
      if (controller.signal.aborted) return;
      const { done, value } = await reader.read();
      if (done) break;
      entry.bytes += value.byteLength;
      if (entry.bytes > limit) throw new Error('El archivo supera el límite de 256 MB de la web.');
      chunks.push(value);
    }
    if (!entry.bytes) throw new Error('El archivo de audio está vacío.');
    if (controller.signal.aborted) return;
    const saved = { ...entry, state: 'ready' };
    const blob = new Blob(chunks, { type: type || 'application/octet-stream' });
    await access(['episodes', 'audio'], 'readwrite', tx => {
      tx.objectStore('audio').put(blob, entry.id);
      return tx.objectStore('episodes').put(saved);
    });
    if (!controller.signal.aborted) update(entry.id, saved);
  } catch (error) {
    if (!controller.signal.aborted) update(entry.id, { ...entry, state: 'error',
      error: error instanceof TypeError ? 'El editor no permite descargar este audio desde la web.' : error.message });
  } finally {
    if (transfers.get(entry.id) === controller) transfers.delete(entry.id);
    if (reader) void reader.cancel().catch(() => {});
  }
}

export function pauseBrowserDownload(id, paused) {
  const active = transfers.get(id);
  const entry = entries.find(item => item.id === id);
  if (!active || !entry) throw new Error('La descarga ya no está activa.');
  if (paused && !active.resume) {
    active.pending = new Promise(resolve => { active.resume = resolve; });
  } else if (!paused && active.resume) {
    active.resume();
    active.resume = null;
  }
  entry.state = paused ? 'paused' : 'running';
  update(id, entry);
}

export async function removeBrowserDownload(id) {
  const active = transfers.get(id);
  if (active) { active.abort(); active.resume?.(); }
  // This transaction comes after any save already started by the cancelled transfer.
  await access(['episodes', 'audio'], 'readwrite', tx => {
    tx.objectStore('audio').delete(id);
    return tx.objectStore('episodes').delete(id);
  });
  update(id);
}

export async function browserAudio(id) {
  const blob = await access(['audio'], 'readonly', tx => tx.objectStore('audio').get(id));
  return blob ? URL.createObjectURL(blob) : null;
}
