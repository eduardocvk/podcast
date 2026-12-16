import { isLocalAudio } from './library-sync.js?v=10';

const storageKey = 'podcast-library-v1';
const empty = () => ({ podcasts: [], playlists: [] });

export function readLibrary() {
  try { return validateLibrary(JSON.parse(localStorage.getItem(storageKey))); }
  catch { return empty(); }
}

export function saveLibrary(library) {
  try {
    localStorage.setItem(storageKey, JSON.stringify(library));
  } catch (error) {
    if (error.name !== 'QuotaExceededError') throw error;
    // RSS descriptions can be retrieved again. Keep playlist entries and their metadata.
    const podcasts = library.podcasts.map(podcast => ({
      ...podcast,
      episodes: podcast.episodes.map(episode => ({ ...episode, description: '' })),
    }));
    localStorage.setItem(storageKey, JSON.stringify({ ...library, podcasts }));
    library.podcasts = podcasts;
  }
  if (typeof globalThis.PodcastWidgets?.savePlaylists === 'function') {
    try {
      const byEpisodeKey = new Map();
      const artworkByAudio = new Map();
      const feedByAudio = new Map();
      for (const podcast of library.podcasts) for (const episode of podcast.episodes) {
        byEpisodeKey.set(JSON.stringify([podcast.feed, episode.id]), { episode: episode.artwork, podcast: podcast.artwork, duration: episode.duration });
        if (!feedByAudio.has(episode.audio)) feedByAudio.set(episode.audio, podcast.feed);
        else if (feedByAudio.get(episode.audio) !== podcast.feed) feedByAudio.set(episode.audio, null);
        const artwork = episode.artwork || podcast.artwork || '';
        // Imported entries can fall back to their audio URL only when it identifies a single cover.
        if (!artworkByAudio.has(episode.audio)) artworkByAudio.set(episode.audio, artwork);
        else if (artworkByAudio.get(episode.audio) !== artwork) artworkByAudio.set(episode.audio, '');
      }
      const history = new Map(JSON.parse(localStorage.getItem('podcast-listening-v1') || '[]').map(item => [item.key, item]));
      globalThis.PodcastWidgets.savePlaylists(JSON.stringify(library.playlists.map(list => ({
        id: list.id, name: list.name, entries: list.entries.map(episode => {
          const record = history.get(episode.key);
          const knownArt = byEpisodeKey.get(episode.key);
          return { id: episode.id, key: episode.key, title: episode.title, podcast: episode.podcast, audio: episode.audio,
            duration: validDuration(episode.duration) ? episode.duration : knownArt?.duration,
            speedFeed: knownArt ? undefined : feedByAudio.get(episode.audio) || undefined,
            artwork: knownArt?.episode || episode.artwork || knownArt?.podcast || artworkByAudio.get(episode.audio) || '',
            resume: record?.complete ? 0 : record?.position || 0, resumeAt: record?.updatedAt || 0 };
        }),
      }))));
    } catch { /* The library must remain usable if a launcher rejects a widget update. */ }
  }
}

export function httpUrl(value, base) {
  const url = new URL(value, base);
  if (!['http:', 'https:'].includes(url.protocol) || url.username || url.password) {
    throw new Error('Usa una dirección HTTP o HTTPS válida.');
  }
  url.hash = '';
  return url.href;
}

const text = (value, max = 300) => typeof value === 'string' ? value.trim().slice(0, max) : '';

export function artworkUrl(value, base) {
  if (typeof value !== 'string' || !value.trim() || value.length > 2048) return '';
  try {
    const url = httpUrl(value.trim(), base);
    return url.startsWith('https:') ? url : '';
  } catch { return ''; }
}

function validateEpisode(item) {
  const id = text(item.id, 2048);
  const title = text(item.title);
  if (!id || !title) throw new Error('Hay un episodio sin identificar.');
  const artwork = artworkUrl(item.artwork);
  const duration = Number.isFinite(item.duration) && item.duration >= 0 ? Math.floor(item.duration) : null;
  return { id, title, description: text(item.description, 12000), date: text(item.date, 40), audio: httpUrl(item.audio), mime: text(item.mime, 80), ...(duration !== null ? { duration } : {}), ...(artwork ? { artwork } : {}) };
}

export function validDuration(value) {
  return Number.isFinite(value) && value >= 1 && value <= 2000000;
}

export function readAudioDuration(source) {
  return new Promise(resolve => {
    const audio = new Audio();
    const finish = value => {
      clearTimeout(timer);
      audio.onloadedmetadata = audio.onerror = null;
      audio.removeAttribute('src');
      audio.load();
      resolve(validDuration(value) ? Math.floor(value) : null);
    };
    const timer = setTimeout(() => finish(null), 8000);
    audio.preload = 'metadata';
    audio.onloadedmetadata = () => finish(audio.duration);
    audio.onerror = () => finish(null);
    audio.src = source;
  });
}

function durationSeconds(value) {
  if (!value || !/^\d+(?::\d{1,2}){0,2}$/.test(value.trim())) return null;
  const parts = value.trim().split(':').map(Number);
  if (parts.slice(1).some(part => part >= 60)) return null;
  return parts.reduce((total, part) => total * 60 + part, 0);
}

function unique(items, key) {
  return [...new Map(items.map(item => [item[key], item])).values()];
}

export function validateLibrary(value) {
  if (!Array.isArray(value?.podcasts) || !Array.isArray(value?.playlists) ||
      value.podcasts.length > 150 || value.playlists.length > 150) throw new Error('El archivo no es una biblioteca válida.');
  return {
    podcasts: unique(value.podcasts.map(podcast => {
      if (!Array.isArray(podcast.episodes) || podcast.episodes.length > 250 || !text(podcast.title)) throw new Error('Hay un podcast sin identificar.');
      return { feed: httpUrl(podcast.feed), catalogueId: text(podcast.catalogueId, 30), title: text(podcast.title), author: text(podcast.author), artwork: artworkUrl(podcast.artwork), episodes: unique(podcast.episodes.map(validateEpisode), 'id') };
    }), 'feed'),
    playlists: unique(value.playlists.map(list => {
      if (!text(list.id, 100) || !text(list.name, 80) || !Array.isArray(list.entries) ||
          list.entries.length > 1000 || list.entries.filter(item => !isLocalAudio(item)).length > 500) throw new Error('Hay una playlist no válida.');
      const entries = list.entries.map(item => ({ ...validateEpisode(item), key: text(item.key, 4000), podcast: text(item.podcast) }));
      if (entries.some(item => !item.key)) throw new Error('Hay una entrada sin identificar.');
      return { id: text(list.id, 100), name: text(list.name, 80), entries: unique(entries, 'key') };
    }), 'id'),
  };
}

export function newPlaylist(library, name) {
  const trimmed = text(name, 80);
  if (!trimmed) throw new Error('Escribe un nombre para la playlist.');
  if (library.playlists.length >= 150) throw new Error('Has alcanzado el límite de listas.');
  const list = { id: crypto.randomUUID(), name: trimmed, entries: [] };
  library.playlists.push(list);
  return list;
}

export function isRunningPlaylist(list) {
  return list.name.trim().toLocaleLowerCase('es') === 'correr';
}

export function completesPlaylistSwipe(bounds, startX, endX) {
  const { width, left, right } = bounds;
  const distance = Math.abs(endX - startX);
  const reachesEdge = endX > startX ? endX >= right - 8 : endX <= left + 8;
  return distance >= width * .72 || (reachesEdge && distance >= width * .32);
}

export function applyGlobalSwipe(library, listId, key, towardCorrer) {
  const global = library.playlists.find(list => list.id === listId && list.name.trim().toLocaleLowerCase('es') === 'global');
  const entry = global?.entries.find(item => item.key === key);
  if (!entry) throw new Error('El episodio ya no está en Global.');
  if (towardCorrer) {
    const target = library.playlists.find(isRunningPlaylist) || newPlaylist(library, 'Correr');
    if (!target.entries.some(item => item.key === key || item.audio === entry.audio)) {
      if (target.entries.length >= 500) throw new Error('Correr está llena.');
      target.entries.push(entry);
    }
  }
  global.entries = global.entries.filter(item => item.key !== key);
}

export function addEpisode(list, podcast, episode) {
  const key = JSON.stringify([podcast.feed, episode.id]);
  if (list.entries.some(item => item.key === key)) return false;
  if (list.entries.length >= 500) throw new Error('La lista admite hasta 500 episodios.');
  list.entries.push({ ...episode, artwork: episode.artwork || podcast.artwork || '', key, podcast: podcast.title });
  return true;
}

export function readOpml(source) {
  const document = new DOMParser().parseFromString(source, 'application/xml');
  if (document.documentElement?.localName.toLowerCase() !== 'opml' || document.querySelector('parsererror')) {
    throw new Error('Selecciona un archivo OPML válido.');
  }
  const podcasts = [];
  let skipped = 0;
  for (const outline of document.getElementsByTagNameNS('*', 'outline')) {
    const url = outline.getAttribute('xmlUrl');
    if (!url) continue;
    try {
      const feed = httpUrl(url.trim());
      const title = text(outline.getAttribute('title') || outline.getAttribute('text')) || feed.slice(0, 300);
      if (feed.length > 3500) throw new Error('Dirección demasiado larga');
      podcasts.push({ feed, title, author: '', catalogueId: '', episodes: [] });
    } catch { skipped++; }
  }
  return { entries: unique(podcasts, 'feed'), skipped };
}

export function readM3u(source, known = new Map()) {
  if (/^\s*#EXT-X-/im.test(source)) throw new Error('Este archivo contiene una emisión HLS. Elige una playlist de episodios.');
  const entries = [];
  let skipped = 0;
  let title = '', duration = null;
  for (const line of source.replace(/^\uFEFF/, '').split(/\r?\n/).map(line => line.trim())) {
    if (!line) continue;
    if (line.startsWith('#')) {
      const match = /^#EXTINF:([^,]*),(.*)$/i.exec(line);
      if (match) { title = text(match[2]); const seconds = Number(match[1]); duration = Number.isFinite(seconds) && seconds > 0 ? Math.floor(seconds) : null; }
      continue;
    }
    try {
      const audio = httpUrl(line);
      if (audio.length > 2048) throw new Error('Dirección demasiado larga');
      const file = new URL(audio).pathname.split('/').filter(Boolean).at(-1);
      const name = title || text(file) || 'Episodio importado';
      const episode = known.get(audio) || { id: audio, key: JSON.stringify(['m3u', audio]), title: name, date: '', audio, mime: '', podcast: 'Playlist importada' };
      entries.push(duration && !validDuration(episode.duration) ? { ...episode, duration } : episode);
    } catch { skipped++; }
    title = ''; duration = null;
  }
  return { entries: unique(entries, 'key'), skipped };
}

export function transferEpisodes(library, from, to, keys, move) {
  const source = library.playlists.find(item => item.id === from);
  const target = library.playlists.find(item => item.id === to);
  if (!source || !target || source === target) throw new Error('Elige otra playlist de destino.');
  const selected = new Set(keys);
  const entries = source.entries.filter(item => selected.has(item.key));
  if (!entries.length || entries.length !== selected.size) throw new Error('La selección ha cambiado. Vuelve a elegir los episodios.');
  const known = new Set(target.entries.map(item => item.key));
  const audio = new Set(target.entries.map(item => item.audio).filter(Boolean));
  const added = entries.filter(item => {
    if (known.has(item.key) || audio.has(item.audio)) return false;
    known.add(item.key);
    if (item.audio) audio.add(item.audio);
    return true;
  });
  if (target.entries.length + added.length > 500) throw new Error('La playlist de destino está llena.');
  target.entries.push(...added);
  if (move) source.entries = source.entries.filter(item => !selected.has(item.key));
}

export function moveEpisode(list, key, offset) {
  const index = list.entries.findIndex(item => item.key === key);
  const target = index + offset;
  if (index < 0 || target < 0 || target >= list.entries.length) return;
  const [episode] = list.entries.splice(index, 1);
  list.entries.splice(target, 0, episode);
}

export async function searchPodcasts(query) {
  const url = new URL('https://itunes.apple.com/search');
  url.search = new URLSearchParams({ term: query, media: 'podcast', entity: 'podcast', country: 'es', limit: '24' });
  const response = await fetch(url, { signal: AbortSignal.timeout(12000) });
  if (!response.ok) throw new Error('El catálogo no está disponible. Prueba a añadir la URL RSS.');
  const { results } = await response.json();
  return unique((results ?? []).flatMap(item => {
    if (!item.feedUrl || !item.collectionName) return [];
    try { return [{ feed: httpUrl(item.feedUrl), catalogueId: String(item.collectionId ?? ''), title: text(item.collectionName), author: text(item.artistName), artwork: artworkUrl(item.artworkUrl100 || item.artworkUrl600) }]; }
    catch { return []; }
  }), 'feed');
}

function children(node, name) {
  return Array.from(node.children).filter(child => child.localName.toLowerCase() === name);
}

function value(node, name) { return text(children(node, name)[0]?.textContent, 2048); }

function feedArtwork(node, feed) {
  const images = children(node, 'image').map(image => image.getAttribute('href') || value(image, 'url'));
  const media = [...children(node, 'thumbnail'), ...children(node, 'group').flatMap(group => children(group, 'thumbnail'))];
  return [...images, ...media.map(item => item.getAttribute('url')), value(node, 'logo'), value(node, 'icon')]
    .map(url => artworkUrl(url, feed)).find(Boolean) || '';
}

export function parseFeed(xml, feed, catalogueId = '') {
  const doc = new DOMParser().parseFromString(xml, 'application/xml');
  if (doc.querySelector('parsererror')) throw new Error('La dirección no devuelve un RSS o Atom válido.');
  const root = doc.documentElement;
  const isAtom = root.localName === 'feed';
  const channel = isAtom ? root : children(root, 'channel')[0];
  if (!channel || !value(channel, 'title')) throw new Error('No se encontró un podcast en esa dirección.');
  const episodes = unique(children(channel, isAtom ? 'entry' : 'item').flatMap(item => {
    const media = isAtom ? children(item, 'link').find(link => link.getAttribute('rel') === 'enclosure') : children(item, 'enclosure')[0];
    const url = media?.getAttribute(isAtom ? 'href' : 'url');
    const type = media?.getAttribute('type') || '';
    const title = text(value(item, 'title'));
    if (!url || !title || type && !type.startsWith('audio/') && type !== 'application/octet-stream') return [];
    try {
      const audio = httpUrl(url, feed);
      const date = new Date(value(item, isAtom ? 'published' : 'pubdate') || value(item, 'updated'));
      const artwork = feedArtwork(item, feed);
      const duration = durationSeconds(value(item, 'duration'));
      return [{ id: value(item, isAtom ? 'id' : 'guid') || audio, title, audio, description: text(value(item, 'encoded') || value(item, 'description') || value(item, 'summary') || value(item, 'content'), 12000), ...(duration !== null ? { duration } : {}), ...(artwork ? { artwork } : {}), mime: type.split(';')[0].trim().toLowerCase(), date: Number.isNaN(date.valueOf()) ? '' : date.toISOString() }];
    } catch { return []; }
  }), 'id').sort((a, b) => b.date.localeCompare(a.date)).slice(0, 120);
  return { feed, catalogueId, title: text(value(channel, 'title')), author: text(value(channel, 'author') || value(channel, 'managingeditor')), artwork: feedArtwork(channel, feed), description: value(channel, 'description') || value(channel, 'subtitle'), episodes };
}

async function catalogEpisodes(podcast) {
  const url = new URL('https://itunes.apple.com/lookup');
  url.search = new URLSearchParams({ id: podcast.catalogueId, entity: 'podcastEpisode', country: 'es', limit: '40' });
  const response = await fetch(url, { signal: AbortSignal.timeout(12000) });
  if (!response.ok) throw new Error('No se pudieron consultar los episodios del catálogo.');
  const { results } = await response.json();
  const episodes = (results ?? []).filter(item => item.kind === 'podcast-episode' && item.episodeUrl && item.trackName).flatMap(item => {
    try { return [validateEpisode({ id: item.episodeGuid || item.episodeUrl, title: item.trackName, date: item.releaseDate, audio: item.episodeUrl, duration: Number.isFinite(item.trackTimeMillis) ? item.trackTimeMillis / 1000 : undefined, artwork: item.artworkUrl160 || item.artworkUrl100 || item.artworkUrl600 })]; }
    catch { return []; }
  });
  if (!episodes.length) throw new Error('El catálogo no devolvió episodios para este podcast.');
  const show = results.find(item => item.kind === 'podcast');
  return { ...podcast, artwork: podcast.artwork || artworkUrl(show?.artworkUrl100 || show?.artworkUrl600), episodes: unique(episodes, 'id').sort((a, b) => b.date.localeCompare(a.date)) };
}

export async function loadPodcast(podcast) {
  const feed = httpUrl(podcast.feed);
  try {
    if (!feed.startsWith('https:')) throw new Error('El feed debe estar disponible por HTTPS.');
    const endpoint = location.hostname === 'podcast.local' ? `/native-feed?url=${encodeURIComponent(feed)}` : feed;
    const response = await fetch(endpoint, { credentials: 'omit', signal: AbortSignal.timeout(16000) });
    if (!response.ok) throw new Error(`El servidor devolvió ${response.status}.`);
    const parsed = parseFeed(await response.text(), feed, podcast.catalogueId);
    if (!parsed.episodes.length) throw new Error('Este feed no tiene episodios de audio.');
    return { ...parsed, artwork: parsed.artwork || podcast.artwork || '', author: parsed.author || podcast.author || '' };
  } catch (error) {
    if (podcast.catalogueId) {
      try { return await catalogEpisodes({ ...podcast, feed }); } catch { /* show the primary failure */ }
    }
    if (error instanceof TypeError) throw new Error('El navegador no puede acceder a ese RSS. Busca el programa por nombre o añádelo desde Android y exporta tu biblioteca.');
    throw error;
  }
}


