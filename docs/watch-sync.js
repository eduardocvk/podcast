const endpoint = 'https://odbvjlvjgudvjklnnaym.supabase.co/functions/v1/podcast-watch-sync';
const keyName = 'eduardocvk-podcast-watch-owner-v1';

export function linkedWatch() { return localStorage.getItem(keyName); }
export function forgetWatch() { localStorage.removeItem(keyName); }

async function request(action, method = 'GET', payload, key = linkedWatch(), libraryCode) {
  const response = await fetch(`${endpoint}?action=${action}`, {
    method,
    headers: { ...(payload ? { 'Content-Type': 'application/json' } : {}), ...(key ? { 'X-Podcast-Key': key } : {}),
      ...(libraryCode ? { 'X-Podcast-Library': libraryCode } : {}) },
    body: payload ? JSON.stringify(payload) : undefined,
    signal: AbortSignal.timeout(12000),
  });
  const data = await response.json();
  if (!response.ok) {
    if (response.status === 401 && action === 'owner') forgetWatch();
    const error = new Error(data.error || 'No se pudo conectar con el reloj.');
    error.status = response.status;
    throw error;
  }
  return data;
}

export async function linkWatch(code, libraryCode) {
  const result = await request('claim', 'POST', { code }, null, libraryCode);
  localStorage.setItem(keyName, result.key);
}

export function watchStatus(libraryCode) { return request('owner', 'GET', undefined, linkedWatch(), libraryCode); }

export async function unlinkWatch(libraryCode) {
  await request('owner', 'DELETE', undefined, linkedWatch(), libraryCode);
  forgetWatch();
}

function audioFormat(url, mime = '') {
  const types = { 'audio/mpeg': 'mp3', 'audio/mp3': 'mp3', 'audio/mp4': 'm4a', 'audio/x-m4a': 'm4a', 'audio/wav': 'wav', 'audio/x-wav': 'wav' };
  if (types[mime]) return types[mime];
  const extension = /\.([a-z0-9]{2,6})$/i.exec(url.pathname)?.[1].toLowerCase();
  if (['mp3', 'm4a', 'wav'].includes(extension)) return extension;
  if (['opus', 'ogg', 'oga', 'webm', 'flac', 'aac', 'mp4', 'm3u', 'm3u8'].includes(extension) || /^audio\//.test(mime)) return null;
  return 'mp3'; // Podcast enclosures with extensionless tracking links are commonly MP3.
}

async function episodeId(key) {
  const digest = new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(key)));
  return [...digest.subarray(0, 16)].map(byte => byte.toString(16).padStart(2, '0')).join('');
}

export async function sendToWatch(sources, libraryCode) {
  const episodes = new Map();
  const lists = [];
  if (sources.length > 3) throw new Error('Selecciona como máximo tres podcasts o playlists.');
  for (const source of sources) {
    const ids = [];
    for (const episode of source.episodes) {
      const url = new URL(episode.audio);
      const format = audioFormat(url, episode.mime);
      if (url.protocol !== 'https:' || !format) throw new Error(`El audio de «${episode.title}» no es compatible. Elige otro episodio.`);
      const id = await episodeId(episode.key);
      ids.push(id);
      if (!episodes.has(id)) episodes.set(id, { id, title: episode.title.slice(0, 90), podcast: episode.podcast.slice(0, 65), url: url.href, format,
        key: episode.key, date: episode.date, mime: episode.mime, ...(episode.artwork ? { artwork: episode.artwork } : {}) });
    }
    if (ids.length) lists.push({ name: source.name.slice(0, 50), ids });
  }
  if (episodes.size > 12) throw new Error('Selecciona hasta doce episodios distintos.');
  return request('owner', 'PUT', { lists, episodes: [...episodes.values()] }, linkedWatch(), libraryCode);
}

