import { readLibrary, saveLibrary, validateLibrary, newPlaylist, addEpisode, moveEpisode, transferEpisodes, httpUrl, searchPodcasts, loadPodcast, readOpml, readM3u, artworkUrl, validDuration, readAudioDuration, isRunningPlaylist, completesPlaylistSwipe, applyGlobalSwipe } from './library.js?v=26';
import { linkedWatch, linkWatch, watchStatus, unlinkWatch, sendToWatch } from './watch-sync.js?v=9';
import { createPlayer, feedEpisode, listeningHistory, replaceListeningHistory, playbackSpeed, podcastRates, savePodcastRate, episodeFeed } from './player.js?v=23';
import { createNativePlayer } from './native-player.js?v=23';
import { pauseDownload, allDownloads, downloadEpisode, downloadFor, downloadsAvailable, downloadStatus, offlineAudio, playbackAudio, initializeDownloads, refreshDownloads, removeDownload } from './downloads.js?v=7';
import { createLibrarySync, pruneFinished, displayCode, isLocalAudio, librarySnapshot, restoreLocalAudio } from './library-sync.js?v=12';
import { mergeDailyNews, smartKey, smartSettings, smartDownloads } from './daily-news.js?v=3';

const $ = id => document.getElementById(id);
document.documentElement.dataset.theme = localStorage.getItem('podcast-theme') || 'light';
window.PodcastWidgets?.setTheme?.(document.documentElement.dataset.theme);
document.documentElement.classList.toggle('android-app', location.hostname === 'podcast.local');
document.documentElement.classList.add('catalog');
const ui = { view: 'library', selected: null, query: '', results: null, searching: false };
let library = readLibrary();
function ensureDefaultLists(value) {
  for (const name of ['Global']) {
    if (!value.playlists.some(list => list.name.trim().toLocaleLowerCase('es') === name.toLocaleLowerCase('es'))) {
      value.playlists.push({ id: `podcast-default-${name.toLowerCase()}`, name, entries: [] });
    }
  }
  return value;
}
ensureDefaultLists(library);
repairPlaylistMetadata(library);
library.playlists = pruneFinished(library.playlists, listeningHistory());
saveLibrary(library);
let dialogAction;
let searchVersion = 0;
let refreshingNews = false;
const newEpisodesThisSession = new Set();
const lastChecked = new Map();
const inFlightFeeds = new Map();
const refreshKey = 'podcast-last-daily-refresh-v1';
const libraryOrderKey = 'podcast-library-order-v1';
const downloadPlaylistKey = 'podcast-download-playlist-v1';
const day = 24 * 60 * 60 * 1000;
let downloadPoll;
let checkingDurations = false;
const attemptedDurations = new Set();
const durationFeedRequests = new Map();
const nativePlayback = typeof window.PodcastPlayback?.load === 'function';
const onListeningChange = () => {
  if (nativePlayback && downloadsAvailable) refreshDownloads();
  if (['news', 'playlist', 'podcast', 'downloads'].includes(ui.view)) render();
};
let watchLibraryCode;
const sync = createLibrarySync({
  getSnapshot: () => librarySnapshot(library, listeningHistory()),
  applySnapshot: applySharedLibrary,
  onState: state => {
    if (watchLibraryCode !== state.code) { watchLibraryCode = state.code; ui.watch = null; }
    $('connection').dataset.connected = state.code ? 'true' : 'false';
    const text = $('library-sync-status');
    if (text) text.textContent = syncStatus(state);
  },
});

setupPlayerPages();

const webOutput = nativePlayback || location.hostname === 'podcast.local' ? null :
  await import('./cast.js?v=2').then(module => module.createCastOutput($('player-audio'))).catch(() => null);
const playerAudio = webOutput || $('player-audio');
const player = nativePlayback
  ? createNativePlayer(window.PodcastPlayback, onListeningChange, offlineAudio,
    (episode, duration) => queueMicrotask(() => rememberDuration(episode, duration)), removeFinishedEpisodes, episodePresentation, () => library, showNextEpisode)
  : createPlayer(onListeningChange, playbackAudio, rememberDuration, finishBrowserEpisodes, webOutput);

function finishBrowserEpisodes(records) {
  for (const record of records) {
    const download = downloadFor(record);
    if (download?.state === 'ready') {
      void removeDownload(download.id).catch(() => notice('No se pudo borrar el episodio terminado de Descargas.', true));
    }
  }
  removeFinishedEpisodes(records);
}

function removeFinishedEpisodes(records) {
  const lists = pruneFinished(library.playlists, listeningHistory(), records);
  if (lists.every((list, i) => list === library.playlists[i])) return;
  persist(next => { next.playlists = lists; });
  if (ui.episodeDetails && !lists.find(list => list.id === ui.selected)?.entries.some(e => e.key === ui.episodeDetails.key)) ui.episodeDetails = null;
  if (ui.view === 'playlist') render();
}

function applySharedLibrary(snapshot) {
  const cached = new Map(library.podcasts.map(podcast => [podcast.feed, podcast]));
  const history = listeningHistory();
  const art = new Map([...library.playlists.flatMap(list => list.entries), ...history]
    .filter(episode => episode.artwork).map(episode => [episode.key, episode.artwork]));
  const withArtwork = entry => art.has(entry.key) && !entry.artwork ? { ...entry, artwork: art.get(entry.key) } : entry;
  const next = ensureDefaultLists(validateLibrary({
    podcasts: snapshot.podcasts.map(podcast => ({ ...podcast, artwork: podcast.artwork || cached.get(podcast.feed)?.artwork, episodes: cached.get(podcast.feed)?.episodes || [] })),
    playlists: restoreLocalAudio(snapshot.playlists.map(list => ({ ...list, entries: list.entries.map(withArtwork) })), library.playlists),
  }));
  repairPlaylistMetadata(next);
  saveLibrary(next);
  try { replaceListeningHistory([...snapshot.history.map(withArtwork), ...history.filter(isLocalAudio)].sort((a, b) => b.updatedAt - a.updatedAt).slice(0, 250)); }
  catch (error) { saveLibrary(library); throw error; }
  if (globalThis.PodcastWidgets) saveLibrary(next);
  library = next;
  window.dispatchEvent(new Event('podcast-snapshot-applied'));
  if (ui.view === 'playlist' && !library.playlists.some(list => list.id === ui.selected)) ui.view = 'playlists';
  if (ui.view === 'podcast' && !library.podcasts.some(podcast => podcast.feed === ui.selected)) ui.view = 'library';
  if (ui.view !== 'library' || document.activeElement?.id !== 'podcast-search') render();
}

function element(tag, content, className) {
  const node = document.createElement(tag);
  if (content !== undefined) node.textContent = content;
  if (className) node.className = className;
  return node;
}

function button(label, onClick, className = 'quiet') {
  const node = element('button', label, className);
  node.type = 'button';
  node.addEventListener('click', onClick);
  const glyph = compactActions.get(label);
  if (glyph) {
    node.classList.add('compact-action');
    node.dataset.glyph = glyph;
    node.setAttribute('aria-label', label);
    node.title = label;
    addIcon(node, glyph);
  }
  return node;
}

const compactActions = new Map([
  ['Compartir episodio', 'shareEpisode'],
  ['Escuchar', '▶'], ['Retomar', '▶'], ['Añadir a playlist', '+'],
  ['Marcar escuchado', '✓'], ['Marcar pendiente', '↶'], ['Descargar', '⤓'],
  ['Descargado', '⤓✓'], ['Añadido', '✓'], ['En descarga', '…'], ['Reintentar descarga', '↻'],
  ['Subir', '↑'], ['Bajar', '↓'], ['Quitar', '×'],
  ['Episodios', '☷'], ['Dejar de seguir', 'subscription'], ['Renombrar', '✎'],
  ['Biblioteca', '▥'], ['Mis playlists', '☷'], ['Abrir', '›'],
  ['Seguir', '+'], ['Ver episodios', '☷'], ['Actualizar', '↻'],
  ['Actualizar carpeta', '↻'], ['Añadir carpeta de audio', '▱'], ['Cambiar carpeta de audio', '▱'],
  ['Añadir archivos de audio', '＋'], ['Quitar descarga', '×'], ['Ordenar', '⇅'], ['Eliminar lista', '⌫'],
  ['Añadir archivo de audio', '＋'], ['Cancelar descarga', '×'], ['Reintentar', '↻'],
  ['Crear una playlist', '+'], ['Mover a otra playlist', '⇄'],
  ['Introducir código', '⌨'], ['Actualizar estado', '↻'], ['Desvincular', '×'], ['Vaciar selección', '⌫'],
  ['Sincronizar ahora', '↻'], ['Ver código privado', '◉'], ['Copiar código', '▢'],
  ['Desvincular este dispositivo', '×'], ['Eliminar biblioteca compartida', '⌫'],
  ['Crear biblioteca compartida', '+'], ['Usar un código', '⌨'],
  ['Exportar biblioteca', '↑'], ['Importar o exportar JSON', '⇄'], ['Importar de Podcast Addict', '⤓'],
  ['Buscar', '⌕'], ['Enviar al reloj', '➤'],
  ['Cancelar selección', '×'], ['Quitar seleccionados', '⌫'], ['Mover seleccionados', '⇄'],
  ['Activar tema claro', '☀'], ['Activar tema oscuro', '☾'], ['Configuración', '⚙'],
]);

const iconPaths = {
  shareEpisode: 'M8 11l8-5M8 13l8 5M8 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0M22 5a3 3 0 1 1-6 0 3 3 0 1 1 6 0M22 19a3 3 0 1 1-6 0 3 3 0 1 1 6 0',
  downloaded: 'M3 12a9 9 0 1 1 18 0 9 9 0 1 1-18 0M12 7v10m-4-4 4 4 4-4',
  files: 'M3 19V6h7l2 3h9v10zM3 10h18',
  wave: 'M2 10v4m5-9v14m5-17v20m5-16v12m5-9v6',
  stats: 'M4 20v-7m8 7V4m8 16V9',
  widgets: 'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
  bluetooth: 'M5 6l13 11-6 5V2l6 5L5 18',
  subscription: 'M6 4h12v16l-6-4-6 4zM9 10l2 2 4-4',
  '←': 'M20 12H4m6-6-6 6 6 6',
  '⏪': 'M11 6l-7 6 7 6zm9 0-7 6 7 6z', '⏩': 'M4 6l7 6-7 6zm9 0 7 6-7 6z',
  '▶': 'M8 5l12 7-12 7z', '+': 'M12 5v14M5 12h14', '✓': 'M5 12l4 4L19 6',
  '↶': 'M8 5L4 9l4 4M4 9h9a5 5 0 010 10h-2', '↓': 'M12 4v15m-5-5 5 5 5-5',
  '↑': 'M12 20V5m-5 5 5-5 5 5', '…': 'M5 12h.01m7 0h.01m7 0h.01',
  '↻': 'M20 5v5h-5m5 0a8 8 0 10.1 4', '×': 'm6 6 12 12M18 6 6 18',
  '−': 'M5 12h14', '✎': 'm5 15 11-11 4 4L9 19l-5 1z',
  '⌕': 'M20 20l-5-5M17 10a7 7 0 11-14 0 7 7 0 0114 0z',
  '◷': 'M12 7v5l3 2m6-2a9 9 0 11-18 0 9 9 0 0118 0z',
  '▥': 'M4 5h4v14H4zm7 0h4v14h-4zm7 1 3-1 2 13-3 1z',
  '☷': 'M8 6h12M8 12h12M8 18h8M4 6h.01M4 12h.01M4 18h.01',
  '◉': 'M8 7V5h8v2m-8 10v2h8v-2M7 7h10v10H7zM10 12l1 1 3-3',
  '⌃': 'm6 15 6-6 6 6', '⌄': 'm6 9 6 6 6-6',
  '↷': 'm16 5 4 4-4 4m4-4h-9a5 5 0 000 10h2', '›': 'm9 6 6 6-6 6',
  '▱': 'M3 19V6h7l2 3h9v10zM3 10h18', '＋': 'M5 5h8l5 5v9H5zm7 7v5m-2-2h4',
  '⇅': 'M8 19V5L5 8m11-3v14l3-3',
  '⌫': 'M4 7h16M9 7V4h6v3m3 0-1 13H7L6 7m4 4v5m4-5v5',
  '⤓': 'M12 3v12m-5-5 5 5 5-5M4 20h16', '⤓✓': 'M5 11l4 4 9-9M4 20h16',
  '⇄': 'M4 8h15m-4-4 4 4-4 4M20 16H5m4-4-4 4 4 4',
  '⌨': 'M3 6h18v12H3zM6 9h.01M9 9h.01M12 9h.01M15 9h.01M18 9h.01M7 12h.01M10 12h.01M13 12h.01M16 12h.01M8 15h8',
  '▢': 'M8 8h11v12H8zM5 16H4V4h11v1',
  '➤': 'M3 4l18 8-18 8 3-8zM6 12h15',
  '☀': 'M12 8a4 4 0 100 8 4 4 0 000-8zM12 2v3m0 14v3M2 12h3m14 0h3M5 5l2 2m10 10 2 2M19 5l-2 2M7 17l-2 2',
  '☾': 'M20 15A8 8 0 019 4a8 8 0 1011 11z',
  '⚙': 'M9 3h6l.6 2.5 1.8 1 2.5-.7 2 3.5-1.8 1.8v1.8l1.8 1.8-2 3.5-2.5-.7-1.8 1L15 21H9l-.6-2.5-1.8-1-2.5.7-2-3.5L4 12.9v-1.8L2.1 9.3l2-3.5 2.5.7 1.8-1zM15 12a3 3 0 1 1-6 0 3 3 0 0 1 6 0z',
};

function addIcon(control, glyph) {
  const namespace = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(namespace, 'svg');
  svg.classList.add('control-icon');
  svg.setAttribute('viewBox', '0 0 24 24');
  svg.setAttribute('aria-hidden', 'true');
  svg.setAttribute('focusable', 'false');
  const path = document.createElementNS(namespace, 'path');
  path.setAttribute('d', iconPaths[glyph]);
  svg.append(path);
  control.prepend(svg);
}

function notice(message = '', error = false) {
  clearTimeout(ui.noticeTimer);
  $('status').textContent = message;
  $('status').hidden = !message;
  $('status').classList.toggle('error', error);
  if (message && ui.view === 'playlist' && !error) ui.noticeTimer = setTimeout(() => { $('status').hidden = true; }, 2800);
  if (message && ui.view === 'news') ui.noticeTimer = setTimeout(() => { $('status').hidden = true; }, 10000);
}

function message(error, fallback) {
  return error.name === 'TimeoutError' ? 'La consulta tardó demasiado. Vuelve a intentarlo.' : error.message || fallback;
}

function persist(change) {
  const next = structuredClone(library);
  const result = change(next);
  saveLibrary(next);
  library = next;
  sync.schedule();
  return result;
}

function changeView(view, selected = null) {
  if (view !== 'preview') ui.preview = null;
  if (view === 'playlists' && library.playlists.length) {
    view = 'playlist';
    selected = library.playlists.find(item => item.id === ui.selected)?.id || library.playlists.find(item => item.name.toLowerCase() === 'global')?.id || library.playlists[0].id;
  }
  if (ui.episodeDetails) {
    ui.episodeDetails = null;
    history.replaceState(null, '');
  }
  if (ui.view !== view || selected !== ui.selected) {
    $('main').scrollTop = 0;
    selectedEpisodes.clear();
    ui.onlyDownloaded = false;
    ui.openRow = null;
  }
  ui.view = view;
  ui.selected = selected;
  if (view === 'podcast') ui.episodeFilter = 'all';
  if (view === 'downloads') { try { refreshDownloads(); } catch { /* The action can be retried from the view. */ } }
  notice();
  render();
  $('title').focus({ preventScroll: true });
  if (view === 'watch' && (linkedWatch() || sync.status().code)) refreshWatchStatus().catch(error => {
    if (error.status !== 404) notice(message(error, 'No se pudo consultar el reloj.'), true);
  });
  if (view === 'news') refreshNews().catch(error => notice(message(error, 'No se pudieron consultar las novedades.'), true));
  if (view === 'library') refreshNews(false, true).catch(() => {});
  if (view === 'podcast') {
    const podcast = library.podcasts.find(item => item.feed === selected);
    if (podcast && !podcast.episodes.length) refreshFeed(podcast).then(() => {
      if (ui.view === 'podcast' && ui.selected === selected) render();
    }).catch(error => { if (ui.view === 'podcast' && ui.selected === selected) notice(message(error, 'No se pudieron cargar los episodios.'), true); });
  }
  if (view === 'downloads') scheduleDownloadRefresh();
  if (view === 'playlist') startPlaylistDurationCheck();
}

function openPlaylistEpisode(episode) {
  ui.episodeDetails = episode;
  history.pushState({ podcastEpisode: true }, '');
  render();
  $('title').focus();
  const current = library.podcasts.find(show => show.episodes.some(entry => entry.audio === episode.audio));
  let feed;
  try { [feed] = JSON.parse(episode.key); } catch { /* Local episode. */ }
  if (!episode.description && (current || /^https?:/.test(feed || ''))) {
    loadPodcast(current || { feed }).then(show => {
      if (ui.episodeDetails !== episode) return;
      ui.episodeDetails = { ...episode, description: show.episodes.find(entry => entry.id === episode.id || entry.audio === episode.audio)?.description };
      render();
    }).catch(() => {});
  }
}

window.podcastOpenPlaylist = (id, key) => {
  const selected = library.playlists.find(item => item.id === id);
  const list = key && !selected?.entries.some(entry => entry.key === key)
    ? library.playlists.find(item => item.entries.some(entry => entry.key === key)) : selected;
  if (playerPanel.classList.contains('expanded')) expandPlayer(false, false);
  if (!list && key && window.PodcastPlayback) {
    const current = JSON.parse(window.PodcastPlayback.state()).episode;
    if (current?.key === key) {
      changeView('news');
      openPlaylistEpisode(current);
      return;
    }
  }
  if (!list) return changeView('playlists');
  changeView('playlist', list.id);
  const episode = key && list.entries.find(item => item.key === key);
  if (episode) openPlaylistEpisode(episode);
};
window.podcastOpenNews = () => {
  importScheduledNews();
  changeView('news');
};
window.podcastImportDailyNews = importScheduledNews;
window.podcastNewsPermissionChanged = () => { if (ui.view === 'settings') render(); };
const listeningDetail = () => ui.view === 'history' || ui.view === 'stats';
window.podcastBackFromDetail = () => {
  if (listeningDetail()) return changeView('settings');
  if (!ui.episodeDetails && !['podcast', 'preview'].includes(ui.view)) return;
  if ($('dialog').open) $('dialog').close();
  else if (ui.episodeDetails) history.back();
  else changeView('library');
};
window.addEventListener('popstate', () => {
  if (!ui.episodeDetails) return;
  ui.episodeDetails = null;
  render();
});

function run(task) {
  return async event => {
    const target = event?.currentTarget;
    if (target instanceof HTMLButtonElement && target !== $('primary')) target.disabled = true;
    try { await task(event); }
    catch (error) { notice(message(error, 'No se pudo completar la acción.'), true); }
    finally { if (target instanceof HTMLButtonElement && target !== $('primary')) target.disabled = false; }
  };
}

function input(name, label, options = {}) {
  const field = element('label', label);
  const control = element('input');
  control.name = name;
  Object.assign(control, options);
  field.append(control);
  return field;
}

function openDialog(title, fields, onSave, confirm = 'Guardar') {
  $('dialog-title').textContent = title;
  $('dialog-fields').replaceChildren(...fields);
  $('dialog-message').hidden = true;
  $('confirm-dialog').textContent = confirm;
  $('confirm-dialog').hidden = !onSave;
  $('confirm-dialog').disabled = false;
  $('close-dialog').textContent = '×';
  $('close-dialog').setAttribute('aria-label', onSave ? 'Cancelar' : 'Cerrar');
  $('close-dialog').title = onSave ? 'Cancelar' : 'Cerrar';
  dialogAction = onSave;
  if (!$('dialog').open) $('dialog').showModal();
}

$('close-dialog').onclick = () => $('dialog').close();
$('dialog-form').addEventListener('submit', async event => {
  event.preventDefault();
  if (!dialogAction || $('confirm-dialog').disabled) return;
  $('dialog-message').hidden = true;
  $('confirm-dialog').disabled = true;
  $('close-dialog').disabled = true;
  try {
    await dialogAction(new FormData(event.currentTarget));
    $('dialog').close();
  } catch (error) {
    $('dialog-message').textContent = message(error, 'No se pudo guardar.');
    $('dialog-message').hidden = false;
  } finally {
    $('confirm-dialog').disabled = false;
    $('close-dialog').disabled = false;
  }
});
$('dialog').addEventListener('cancel', event => { if ($('confirm-dialog').disabled) event.preventDefault(); });

function playlistDialog(list = null, podcast = null, episode = null) {
  openDialog(list ? 'Renombrar playlist' : 'Nueva playlist', [input('name', 'Nombre', {
    required: true, maxLength: 80, placeholder: 'Por ejemplo, Correr', value: list?.name || '', autocomplete: 'off',
  })], data => {
    const name = String(data.get('name') || '').trim();
    if (!name) throw new Error('Escribe un nombre para la playlist.');
    const id = persist(next => {
      const destination = list ? next.playlists.find(item => item.id === list.id) : newPlaylist(next, name);
      if (list && isRunningPlaylist(destination)) throw new Error('Correr conserva su nombre para sincronizar con el reloj.');
      destination.name = name;
      if (episode) addEpisode(destination, podcast, episode);
      return destination.id;
    });
    if (!episode) changeView('playlist', id);
    render();
    notice(episode ? `Añadido a «${name}».` : `«${name}» guardada.`);
  });
}

function choosePlaylist(podcast, episode) {
  if (!library.playlists.length) return playlistDialog(null, podcast, episode);
  const select = element('select');
  select.name = 'list';
  for (const list of library.playlists) {
    const option = element('option', list.name);
    option.value = list.id;
    select.append(option);
  }
  select.value = library.playlists.find(list => list.name.toLocaleLowerCase('es') === 'global')?.id || select.value;
  const label = element('label', 'Playlist');
  label.append(select);
  const create = button('Crear una playlist', () => playlistDialog(null, podcast, episode));
  create.classList.add('back');
  openDialog('Añadir episodio', [element('p', episode.title, 'muted'), label, create], data => {
    const result = persist(next => {
      const list = next.playlists.find(item => item.id === data.get('list'));
      return { added: addEpisode(list, podcast, episode), name: list.name };
    });
    render();
    notice(result.added ? `Añadido a «${result.name}».` : `Este episodio ya está en «${result.name}».`);
  }, 'Añadir');
}

function preferredPlaylist(id) {
  return library.playlists.find(list => list.id === id) ||
    library.playlists.find(list => list.name.trim().toLocaleLowerCase('es') === 'global');
}

async function subscribe(summary, loaded = false) {
  const existing = library.podcasts.find(item => item.feed === summary.feed);
  if (existing) return changeView('podcast', existing.feed);
  const podcast = loaded ? summary : await loadPodcast(summary);
  persist(next => {
    if (next.podcasts.length >= 150) throw new Error('Has alcanzado el límite de suscripciones.');
    if (!next.podcasts.some(item => item.feed === podcast.feed)) next.podcasts.unshift(podcast);
  });
  changeView('podcast', podcast.feed);
  notice(`Sigues «${podcast.title}».`);
}

async function previewPodcast(summary) {
  if (library.podcasts.some(item => item.feed === summary.feed)) return changeView('podcast', summary.feed);
  const preview = { summary, loading: true };
  ui.preview = preview;
  changeView('preview');
  try { preview.podcast = await loadPodcast(summary); }
  catch (error) { preview.error = message(error, 'No se pudieron cargar los episodios.'); }
  finally {
    preview.loading = false;
    if (ui.preview === preview) render();
  }
}

function rssDialog() {
  openDialog('Añadir feed RSS', [input('feed', 'Dirección del feed', {
    type: 'url', required: true, placeholder: 'https://…', autocomplete: 'off', spellcheck: false,
  })], data => subscribe({ feed: httpUrl(String(data.get('feed'))) }), 'Añadir');
}

function episodeDate(value) {
  const date = new Date(value);
  return Number.isNaN(date.valueOf()) ? '' : new Intl.DateTimeFormat('es-ES', { dateStyle: 'medium' }).format(date);
}

function progressText(record) {
  if (!record) return '';
  if (record.complete) return 'Escuchado';
  if (record.position < 1) return '';
  const seconds = Math.floor(record.position);
  return `En curso · ${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
}

function shareable(e) {
  return !nativePlayback && e?.audio?.startsWith('https://') && !isLocalAudio(e);
}
async function shareEpisode(e) {
  const active = activePlaylistEpisode(e.key);
  const record = listeningHistory().find(item=>item.key===e.key);
  const point = Math.floor(active ? playerAudio.currentTime : record?.position || 0);
  const length = Math.ceil(active && Number.isFinite(playerAudio.duration) && playerAudio.duration>0
    ? playerAudio.duration : episodeDuration(e) || 0);
  try {
    const {shareDialog}=await import('./share.js?v=1');
    shareDialog(episodePresentation(e),point,length,openDialog,durationLabel);
  } catch { notice('No se pudo abrir Compartir. Comprueba la conexión y el almacenamiento del navegador.',true); }
}
function listeningActions(episode, queue, index, record, playlistId) {
  const actions = [
    button(record?.position > 0 && !record.complete ? 'Retomar' : 'Escuchar', () => player.play(queue.map(item => ({ ...episodePresentation(item), ...(playlistId ? { playlistId } : {}) })), index)),
    button(record?.complete ? 'Marcar pendiente' : 'Marcar escuchado', () => {
      player.mark(episode, !record?.complete);
      if (!record?.complete) removeFinishedEpisodes([{ ...episode, playlistId }]);
    }),
  ];
  if (downloadsAvailable && ui.view !== 'downloads' && !isLocalAudio(episode)) {
    const entry = downloadFor(episode);
    if (!entry || entry.state === 'error') actions.push(downloadAction(episode, entry));
    else actions.push(button(entry.state === 'ready' ? 'Descargado' : 'En descarga', () => changeView('downloads')));
  }
  if (shareable(episode)) actions.push(button('Compartir episodio',()=>shareEpisode(episode)));
  return actions;
}

function downloadAction(episode, entry) {
  const control = button(entry ? 'Reintentar descarga' : 'Descargar', run(() => startDownload(episode)));
  if (entry?.error) {
    control.title = `Reintentar descarga. ${entry.error}`;
    control.setAttribute('aria-label', control.title);
  }
  return control;
}

function scheduleDownloadRefresh() {
  if (!downloadsAvailable) return;
  clearTimeout(downloadPoll);
  if (document.hidden || !allDownloads().some(item => ['running', 'waiting'].includes(item.state))) return;
  downloadPoll = setTimeout(() => {
    try { updateDownloadStatus(); } catch { /* The user can retry in Descargas. */ }
    scheduleDownloadRefresh();
  }, 2000);
}

function updateDownloadStatus() {
  const previous = new Map(allDownloads().map(entry => [entry.id, entry.state]));
  const current = refreshDownloads();
  if (current.length !== previous.size || current.some(entry => entry.state !== previous.get(entry.id))) {
    if (['downloads', 'playlist', 'podcast', 'news'].includes(ui.view)) render();
  } else if (ui.view === 'downloads') {
    const byId = new Map(current.map(entry => [entry.id, entry]));
    for (const status of $('content').querySelectorAll('[data-download-id]')) {
      const entry = byId.get(status.dataset.downloadId);
      if (entry) downloadProgress(status, entry);
    }
  }
}

function startDownload(episode) {
  const destination = preferredPlaylist(localStorage.getItem(downloadPlaylistKey));
  if (!destination) throw new Error('No se encuentra la playlist de descargas.');
  const duplicate = destination.entries.some(item => item.key === episode.key || item.audio === episode.audio);
  if (!duplicate && destination.entries.filter(item => !isLocalAudio(item)).length >= 500) {
    throw new Error(`La playlist «${destination.name}» está llena.`);
  }
  const entry = duplicate ? null : downloadedPlaylistEntry(episode);
  downloadEpisode(episode);
  if (entry) persist(next => next.playlists.find(list => list.id === destination.id).entries.push(entry));
  render();
  scheduleDownloadRefresh();
  notice(entry ? `Descarga solicitada y episodio añadido a «${destination.name}».`
    : `Descarga solicitada. El episodio ya está en «${destination.name}».`);
}

function downloadedPlaylistEntry(episode) {
  const match = matchingEpisode(episode, library.podcasts);
  const { key, audio, title, podcast, artwork } = episodePresentation(episode);
  const details = match?.episode || episode;
  let id = details.id;
  if (episode.state) {
    // A download record uses a file identifier. Recover the episode's original ID for the playlist.
    try {
      const parts = JSON.parse(key);
      if (Array.isArray(parts) && typeof parts[1] === 'string' && parts[1]) id = parts[1];
    } catch { /* Older records can use the existing episode identifier. */ }
  }
  return { id, key, audio, title, podcast, artwork, description: details.description,
    date: details.date, mime: details.mime, duration: details.duration };
}

function removeDownloadButton(entry, running) {
  if (entry.shared) return button('Compartido por Native', () => notice('El archivo se gestiona desde Total Podcast Native.'));
  return button(running ? 'Cancelar descarga' : 'Quitar descarga', () => {
      openDialog(running ? 'Cancelar descarga' : 'Quitar descarga', [element('p', `¿Quitar la descarga de «${entry.title}»?`)], async () => {
        player.closeIf(entry.key);
        await removeDownload(entry.id);
        render();
        scheduleDownloadRefresh();
        notice(running ? 'Descarga cancelada.' : 'Archivo retirado del dispositivo.');
      }, running ? 'Sí, cancelar' : 'Quitar');
    }, 'danger');
}

function downloadProgress(node, entry) {
  node.textContent = downloadStatus(entry) + (entry.shared ? ' · Native' : '');
  if (entry.state !== 'running') return;
  const bar = element('progress');
  bar.setAttribute('aria-label', 'Progreso de descarga');
  if (entry.total > 0) bar.value = entry.bytes / entry.total;
  node.append(bar);
}

function freeSpace(files) {
  const choices = files.map(entry => {
    const label = element('label', undefined, 'file-choice');
    const check = element('input');
    check.type = 'checkbox';
    label.append(check, element('span', entry.title), element('small', downloadStatus(entry)));
    return { entry, label, check };
  });
  const selected = () => choices.filter(item => item.check.checked).map(item => item.entry);
  const update = () => {
    const items = selected();
    $('confirm-dialog').disabled = !items.length;
    $('confirm-dialog').textContent = 'Eliminar · ' + totalSize(items);
  };
  openDialog('Liberar espacio', [
    element('p', 'Solo se borrarán los archivos de este dispositivo. Los episodios seguirán en tus playlists.'),
    ...choices.map(item => item.label)
  ], async () => {
    try {
      for (const entry of selected()) {
        player.closeIf(entry.key);
        await removeDownload(entry.id);
      }
    } finally { refreshDownloads(); render(); }
  });
  choices.forEach(({ check }) => { check.onchange = update; });
  update();
}

function totalSize(files) {
  return downloadStatus({ state: 'ready', bytes: files.reduce((sum, entry) => sum + entry.bytes, 0) });
}

function downloadMenu(entry, actions) {
  const add = button('Añadir a otra playlist', () => {
    const targets = library.playlists.map(list => {
      const exists = list.entries.some(e => e.key === entry.key || e.audio === entry.audio);
      const choice = button(list.name + (exists ? ' · Ya en la lista' : ''), run(() => {
        if (list.entries.filter(e => !isLocalAudio(e)).length >= 500) throw new Error('La playlist está llena.');
        persist(next => next.playlists.find(l => l.id === list.id).entries.push(downloadedPlaylistEntry(entry)));
        notice('Añadido a ' + list.name);
      }));
      choice.disabled = exists;
      return choice;
    });
    actionSheet('Añadir a otra playlist', targets);
  });
  const pending = ['running', 'waiting', 'paused'].includes(entry.state);
  actionSheet(entry.title, [...actions, add, removeDownloadButton(entry, pending)]);
}

function downloadsView() {
  const progress = new Map(listeningHistory().map(record => [record.key, record]));
  const files = allDownloads().filter(item => item.state === 'ready' && !item.shared);
  const orders = ['Recientes', 'Mayor tamaño', 'Por podcast'];
  const order = ui.downloadOrder || 0;
  const tools = element('div', undefined, 'library-tools');
  const sort = button(orders[order], () => actionSheet('Ordenar descargas', orders.map((name, i) =>
    button(name, () => { ui.downloadOrder = i; render(); }))), 'file-sort');
  addIcon(sort, '⇅');
  sort.setAttribute('aria-label', 'Ordenar descargas · ' + orders[order]);
  tools.append(sort);
  const filters = element('div', undefined, 'news-filters');
  const filter = ui.downloadFilter || 0;
  ['Todas', 'En curso', 'Descargadas'].forEach((name, i) => {
    const choice = button(name, () => { ui.downloadFilter = i; render(); });
    choice.setAttribute('aria-pressed', String(i === filter));
    filters.append(choice);
  });
  const summary = element('div', undefined, 'disk');
  addIcon(summary, 'files');
  const totals = element('div');
  const durations = files.map(episodeDuration);
  const time = durations.length && durations.every(Boolean) ? ' · ' + durationLabel(durations.reduce((a,b) => a+b, 0)) : '';
  totals.append(element('b', totalSize(files) + ' ocupados'), element('span', files.length + (files.length === 1 ? ' episodio' : ' episodios') + time));
  summary.append(totals);
  if (files.length) summary.append(button('Liberar espacio', () => freeSpace(files)));
  const visible = allDownloads().filter(item => !filter || (filter === 2 ? item.state === 'ready' : !['ready','error'].includes(item.state)));
  visible.sort((a,b) => Number(a.state === 'ready') - Number(b.state === 'ready') ||
    (order === 1 ? b.bytes - a.bytes : order === 2 ? (a.podcast || '').localeCompare(b.podcast || '', 'es') : (b.created || 0) - (a.created || 0)));
  const rows = panelRows(visible.map(entry => {
    const episode = episodePresentation(entry);
    const ready = entry.state === 'ready';
    const actions = ready ? listeningActions(episode, [episode], 0, progress.get(entry.key)) : [];
    let primary = actions.shift();
    if (!ready && entry.state === 'error') primary = downloadAction(entry, entry);
    else if (!ready) {
      const paused = entry.state === 'paused';
      const change = () => { pauseDownload(entry.id, !paused); render(); scheduleDownloadRefresh(); };
      primary = button(paused ? '▶' : '', run(() => {
        if (!paused && window.PodcastDownloads) {
          openDialog('Pausar descarga', [element('p', 'Android descartará la parte descargada. Al reanudar, el archivo se descargará desde el principio.')], change, 'Pausar');
        } else change();
      }), 'file-pause');
      primary.classList.toggle('pause-icon', !paused);
      primary.setAttribute('aria-label', paused ? 'Reanudar descarga' : 'Pausar descarga');
    }
    const menu = button('⋮', () => downloadMenu(entry, actions), 'episode-options');
    menu.setAttribute('aria-label', 'Opciones de ' + entry.title);
    const item = row(entry.title, ' ', [primary, menu], { episode: true, inlineActions: true, marker: '♫', artwork: episode.artwork });
    const copy = item.querySelector('.row-copy');
    copy.querySelector('p').textContent = episode.podcast || '';
    const status = element('span', undefined, 'file-status ' + entry.state);
    status.dataset.downloadId = entry.id;
    downloadProgress(status, entry);
    copy.append(status);
    if (ready) {
      const label = element('span', undefined, 'on-air');
      addIcon(label, 'wave');
      label.append(element('span'));
      copy.prepend(label);
      bindPlayback(item, primary, entry.key);
    }
    return item;
  }), filter === 1 ? 'No hay descargas en curso.' : 'No hay episodios descargados.');
  if (!rows.classList.contains('empty')) rows.classList.add('download-rows');
  return [tools, filters, summary, rows];
}

function bindPlayback(item, play, key) {
  item.dataset.episodeKey = key;
  play.classList.add('playlist-play');
  play.addEventListener('click', event => {
    if (!activePlaylistEpisode(key)) return;
    event.stopImmediatePropagation();
    if (window.PodcastPlayback) $('native-player-toggle').click();
    else toggleAudio();
  }, true);
}

function toggleAudio() {
  const audio = playerAudio;
  if (audio.paused) void audio.play().catch(() => notice('No se pudo reanudar el audio.', true));
  else audio.pause();
}

function addSmartEntries(next, receipts) {
  for (const item of receipts) {
    if (item.error) continue;
    const [feed, id] = JSON.parse(item.key);
    const podcast = next.podcasts.find(p => p.feed === feed);
    const episode = podcast?.episodes.find(e => e.id === id);
    const list = next.playlists.find(l => l.id === item.list);
    if (!episode || !list) { item.error = 'Revisa el episodio y la playlist de destino.'; continue; }
    if (list.entries.some(e => e.key === item.key || e.audio === episode.audio)) continue;
    if (list.entries.filter(e => !isLocalAudio(e)).length >= 500) { item.error = 'La playlist está llena.'; continue; }
    list.entries.push(feedEpisode(podcast, episode));
  }
}

function reportDownloads(receipts) {
  if (!receipts.length) return;
  refreshDownloads();
  scheduleDownloadRefresh();
  const issue = receipts.find(item => item.error);
  if (issue) { ui.smartError = issue.error; notice(issue.error, true); }
}

function refreshFeed(podcast) {
  const pending = inFlightFeeds.get(podcast.feed);
  if (pending) return pending;
  const request = loadPodcast(podcast).then(updated => {
    const current = library.podcasts.find(p => p.feed === podcast.feed);
    const receipts = current && window.PodcastDownloads?.enqueue
      ? smartDownloads(library, current, updated.episodes, smartSettings(), listeningHistory(), data => window.PodcastDownloads.enqueue(data)) : [];
    persist(next => {
      next.podcasts = next.podcasts.map(item => item.feed === podcast.feed ? updated : item);
      addSmartEntries(next, receipts);
      for (const list of next.playlists) for (const entry of list.entries) {
        const match = matchingEpisode(entry, next.podcasts);
        if (!match) continue;
        if (!entry.artwork && (match.episode.artwork || match.podcast.artwork)) entry.artwork = match.episode.artwork || match.podcast.artwork;
        if (!validDuration(entry.duration) && validDuration(match.episode.duration)) entry.duration = match.episode.duration;
        if (entry.podcast === 'Playlist importada') entry.podcast = match.podcast.title;
      }
    });
    reportDownloads(receipts);
    lastChecked.set(podcast.feed, Date.now());
    return updated;
  }).finally(() => inFlightFeeds.delete(podcast.feed));
  inFlightFeeds.set(podcast.feed, request);
  return request;
}

let lastImportedNews;
function importScheduledNews() {
  const bridge = window.PodcastNews;
  if (!bridge) return;
  try {
    const update = JSON.parse(bridge.pending() || '{}');
    if (!update.id || update.id === lastImportedNews || !Array.isArray(update.feeds)) return;
    const feeds = update.feeds.filter(feed => library.podcasts.some(podcast => podcast.feed === feed.feed));
    if (feeds.some(feed => feed.episodes.length)) {
      const { podcasts, added } = mergeDailyNews(library.podcasts, feeds);
      persist(next => { next.podcasts = podcasts; addSmartEntries(next, update.downloads || []); });
      reportDownloads(update.downloads || []);
      for (const key of added) newEpisodesThisSession.add(key);
    }
    const saved = JSON.parse(localStorage.getItem(refreshKey) || '{}') || {};
    for (const feed of feeds) {
      lastChecked.set(feed.feed, Math.max(lastChecked.get(feed.feed) || 0, feed.checkedAt));
      saved[feed.feed] = Math.max(saved[feed.feed] || 0, feed.checkedAt);
    }
    localStorage.setItem(refreshKey, JSON.stringify(saved));
    if (feeds.length) localStorage.setItem('podcast-news-updated', String(Math.max(...feeds.map(item => item.checkedAt))));
    lastImportedNews = update.id;
    bridge.acknowledge(update.id);
    if (['library', 'podcast', 'news', 'playlist', 'downloads'].includes(ui.view)) render();
  } catch (error) { notice(message(error, 'No se pudieron cargar las novedades de la actualización automática.'), true); }
}

async function refreshNews(manual = false, fromLibrary = false) {
  if (refreshingNews || !library.podcasts.length) return;
  let saved = {};
  try { saved = JSON.parse(localStorage.getItem(refreshKey)) || {}; } catch { /* Refresh the available subscriptions. */ }
  const now = Date.now();
  const subscribed = [...library.podcasts];
  const due = subscribed.filter(podcast => {
    const checked = Math.max(saved[podcast.feed] || 0, lastChecked.get(podcast.feed) || 0);
    return manual || now - checked >= day || (!fromLibrary && !podcast.episodes.length) ||
      (fromLibrary && !podcast.artwork && !lastChecked.has(podcast.feed));
  });
  if (!due.length) return;
  refreshingNews = true;
  ui.smartError = null;
  if (ui.view === 'news') { render(); notice('Buscando episodios nuevos…'); }
  let failed = 0;
  let index = 0;
  async function nextFeed() {
    while (index < due.length) {
      const podcast = due[index++];
      try {
        const updated = await refreshFeed(podcast);
        if (podcast.episodes.length) {
          const knownIds = new Set(podcast.episodes.map(episode => episode.id));
          const knownAudio = new Set(podcast.episodes.map(episode => episode.audio));
          for (const episode of updated.episodes) {
            if (!knownIds.has(episode.id) && !knownAudio.has(episode.audio)) {
              newEpisodesThisSession.add(feedEpisode(updated, episode).key);
            }
          }
        }
      } catch { failed++; }
      if (fromLibrary) lastChecked.set(podcast.feed, Date.now());
      // Avoid repeatedly requesting a broken feed on every visit to Novedades.
      saved[podcast.feed] = Date.now();
    }
  }
  try {
    await Promise.all(Array.from({ length: Math.min(3, due.length) }, nextFeed));
    if (failed < due.length) localStorage.setItem('podcast-news-updated', String(Date.now()));
    const active = new Set(library.podcasts.map(podcast => podcast.feed));
    localStorage.setItem(refreshKey, JSON.stringify(Object.fromEntries(Object.entries(saved).filter(([feed]) => active.has(feed)))));
  } finally {
    refreshingNews = false;
    if (ui.view === 'news') {
      render();
      if (ui.smartError) notice(ui.smartError, true);
      else notice(failed ? `${failed} ${failed === 1 ? 'feed no respondió' : 'feeds no respondieron'}. Se conservan los episodios disponibles.` : 'Novedades actualizadas.', failed > 0);
    }
    if (ui.view === 'library') {
      const focused = document.activeElement?.id;
      render();
      if (['library-order', 'podcast-search', 'library-search-toggle'].includes(focused) && !$('dialog').open) $(focused)?.focus();
    }
  }
}

function openNewsEpisode(episode) {
  ui.episodeDetails = episode;
  history.pushState({ podcastEpisode: true }, '');
  render();
  $('title').focus();
}

function episodeDetailView(detail, queue, playlistId) {
  const panel = element('article', undefined, 'surface episode-detail');
  const art = artworkUrl(episodeArtwork(detail));
  if (art) { const image = element('img'); image.src = art; image.alt = ''; panel.append(image); }
  const description = new DOMParser().parseFromString(detail.description || '', 'text/html');
  panel.append(element('p', episodeDate(detail.date), 'muted'),
    element('p', description.body.textContent.trim() || 'Este episodio no tiene descripción disponible.'));
  const actions = element('div', undefined, 'tools');
  actions.append(...listeningActions(detail, queue, queue.findIndex(item => item.key === detail.key), listeningHistory().find(item => item.key === detail.key), playlistId));
  panel.append(actions);
  return [panel];
}

function localDay(date) {
  return [date.getFullYear(), String(date.getMonth()+1).padStart(2,'0'), String(date.getDate()).padStart(2,'0')].join('-');
}

function listeningView() {
  const sections = [];
  const rows = JSON.parse(window.PodcastPlayback.statistics());
  if (!rows) sections.push(element('p','No se han podido leer las estadísticas del móvil.', 'notice error'));
  const day = new Date();
  const today = localDay(day);
  day.setDate(day.getDate()-1);
  const yesterday = localDay(day);
  const format = ms => {
    const minutes = Math.floor(ms/60000);
    return minutes >= 60 ? Math.floor(minutes/60) + ' h ' + minutes%60 + ' min' :
      minutes ? minutes + ' min' : Math.floor(ms/1000) + ' s';
  };
  if (ui.view === 'history') {
    const date = input('history-day','Fecha de escucha',{type:'date', max:today, value:ui.historyDay || ''});
    date.querySelector('input').onchange = event => { ui.historyDay = event.target.value; render(); };
    const tools = element('div',undefined,'history-filter');
    tools.append(date,button('Todas',()=>{ ui.historyDay = ''; render(); }));
    sections.push(tools);
    const previous = listeningHistory();
    const records = new Map();
    const identity = item => JSON.stringify([item.day,item.key]);
    for (const entry of previous) {
      const item = { ...entry, day: localDay(new Date(entry.updatedAt)) };
      records.set(identity(item), item);
    }
    for (const entry of rows || []) {
      const key = identity(entry);
      const old = records.get(key);
      records.set(key, { ...old, ...entry, complete: entry.finished > 0 || old?.complete });
    }
    const groups = new Map();
    for (const entry of [...records.values()].sort((a,b)=>b.updatedAt-a.updatedAt)) {
      if (ui.historyDay && entry.day !== ui.historyDay) continue;
      if (!groups.has(entry.day)) groups.set(entry.day, []);
      groups.get(entry.day).push(entry);
    }
    for (const [date,items] of groups) {
      sections.push(element('h2', date === today ? 'Hoy' : date === yesterday ? 'Ayer' : new Date(date+'T12:00').toLocaleDateString('es-ES',{dateStyle:'long'})));
      const list = panelRows(items.map(item => {
        const source = item.audio ? item : previous.find(e => e.key === item.key);
        const episode = source && episodePresentation(source);
        const info = [item.podcast, new Date(item.updatedAt).toLocaleTimeString('es-ES',{hour:'2-digit',minute:'2-digit'}),
          item.played ? format(item.played) : '', item.complete ? 'Terminado' : ''].filter(Boolean).join(' · ');
        return row(item.title, info, episode ? [button('Escuchar',()=>player.play([episode]))] : [],
          { episode:true, inlineActions:true, marker:'♪', artwork:episode?.artwork });
      }), '');
      list.classList.add('history-rows');
      sections.push(list);
    }
    if (!groups.size) sections.push(element('p','Sin escuchas para este periodo.', 'muted'));
    return sections;
  }
  const period = element('select');
  period.setAttribute('aria-label','Periodo de estadísticas');
  for (const [days,label] of [[1,'Hoy'],[7,'Últimos 7 días'],[30,'Últimos 30 días'],[0,'Todo el historial']]) period.add(new Option(label,String(days)));
  period.value = ui.statsPeriod ?? '7';
  period.onchange = () => { ui.statsPeriod = period.value; render(); };
  const start = new Date();
  start.setDate(start.getDate() - Number(period.value) + 1);
  const from = Number(period.value) ? localDay(start) : '';
  const shows = new Map();
  let time = 0, saved = 0, finished = 0;
  for (const item of rows || []) {
    if (item.day < from) continue;
    time += item.played;
    saved += Math.max(0, item.audio - item.played);
    finished += item.finished;
    shows.set(item.podcast, (shows.get(item.podcast) || 0) + item.played);
  }
  const stats = element('section',undefined,'surface listen-stats');
  for (const [label,value] of [['Escucha',format(time)],['Terminados',finished],['Ahorro',format(saved)]]) {
    const cell = element('div');
    cell.append(element('strong',String(value)),element('span',label,'muted'));
    stats.append(cell);
  }
  sections.push(period,stats,element('p','Tiempo reproducido en este móvil desde la versión 0.32. El ahorro mide el tiempo ganado al subir la velocidad.', 'muted'),element('h2','Más escuchados'));
  const ranking = element('section',undefined,'surface stack');
  for (const [name,ms] of [...shows].sort((a,b)=>b[1]-a[1]).slice(0,10)) {
    const label = element('label',name + ' · ' + format(ms));
    const bar = element('progress');
    bar.max = time || 1;
    bar.value = ms;
    label.append(bar);
    ranking.append(label);
  }
  if (!shows.size) ranking.append(element('p','Sin escuchas para este periodo.', 'muted'));
  sections.push(ranking);
  return sections;
}

function shortDay(value) {
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) return '';
  const today = new Date();
  const dayKey = localDay(date);
  if (dayKey === localDay(today)) return 'Hoy';
  today.setDate(today.getDate() - 1);
  if (dayKey === localDay(today)) return 'Ayer';
  return date.toLocaleDateString('es-ES', {day:'numeric', month:'short', ...(date.getFullYear() !== new Date().getFullYear() ? {year:'numeric'} : {})});
}

function shelf(podcasts) {
  const done = new Set(listeningHistory().filter(item => item.complete).map(item => item.key));
  let pending = 0;
  const title = element('h2', 'Mis podcasts', 'catalog-heading');
  const grid = element('div', undefined, 'shelf');
  for (const {podcast, latest} of podcasts) {
    const count = podcast.episodes.reduce((n, ep) => n + Number(!done.has(JSON.stringify([podcast.feed, ep.id]))), 0);
    pending += count;
    const tile = button('', () => changeView('podcast', podcast.feed), 'shelf-tile');
    const art = element('span', podcast.title[0]?.toUpperCase(), 'mark');
    const url = artworkUrl(podcast.artwork) || artworkUrl(podcast.episodes[0]?.artwork);
    if (url) {
      const image = element('img', undefined, 'cover');
      image.alt = '';
      image.referrerPolicy = 'no-referrer';
      image.loading = 'lazy';
      image.onerror = () => image.remove();
      image.src = url;
      art.append(image);
    }
    const meta = element('small', shortDay(latest) || '—');
    if (count) meta.append(element('span', String(count)));
    tile.setAttribute('aria-label', podcast.title + ', ' + count + ' pendientes');
    tile.append(art, element('b', podcast.title), meta);
    grid.append(tile);
  }
  title.append(element('small', podcasts.length + (podcasts.length === 1 ? ' podcast' : ' podcasts') + ' · ' + pending + ' pendientes'));
  return [title, grid];
}

function groupedNews(headlines, rows) {
  const filters = element('div', undefined, 'news-filters');
  const filter = ui.newsFilter || 'all';
  const fresh = headlines.filter(({play}) => newEpisodesThisSession.has(play.key)).length;
  for (const [id, label] of [['all','Todas'], ['new','Nuevas · ' + fresh], ['offline','Descargadas']]) {
    if (id === 'offline' && !downloadsAvailable) continue;
    const choice = button(label, () => { ui.newsFilter = id; render(); });
    choice.setAttribute('aria-pressed', String(id === filter));
    filters.append(choice);
  }
  const sections = [filters];
  let previous, list;
  for (const [i, {play}] of headlines.entries()) {
    const isNew = newEpisodesThisSession.has(play.key);
    if ((filter === 'new' && !isNew) || (filter === 'offline' && downloadFor(play)?.state !== 'ready')) continue;
    const key = localDay(new Date(play.date));
    if (previous !== key) {
      const title = element('h2', shortDay(play.date), 'catalog-heading');
      if (!previous) {
        const updated = localStorage.getItem('podcast-news-updated');
        if (refreshingNews) title.append(element('small','Actualizando…'));
        else if (updated && localDay(new Date(Number(updated))) === localDay(new Date())) {
          title.append(element('small','Actualizado a las ' + new Date(Number(updated)).toLocaleTimeString('es-ES',{hour:'2-digit',minute:'2-digit'})));
        }
      }
      list = element('ul', undefined, 'list dense-news stories');
      sections.push(title, list);
      previous = key;
    }
    list.append(rows[i]);
  }
  if (!list) sections.push(element('p', !library.podcasts.length ? 'Busca podcasts en Biblioteca para ver aquí sus episodios.' : 'No hay episodios con este filtro.', 'muted'));
  return sections;
}

function episodeStory(podcast, episode, play, record, open) {

  const item = row(play.title, [play.podcast, episodeDate(play.date), progressText(record)].filter(Boolean).join(' · '), [], {
    episode: true, artwork: play.artwork, onSelect: open, coverLabel: `Abrir ficha de ${play.title}`,
  });
  if (newEpisodesThisSession.has(play.key)) {
    item.classList.add('news-episode-new');
    item.querySelector('.row-copy h3 button').setAttribute('aria-label', `${play.title}. Nuevo en esta sesión`);
  }
  const controls = item.querySelector('.row-actions');
  const current = downloadFor(play);
  const memberships = library.playlists.filter(list => list.entries.some(item => item.key === play.key || item.audio === play.audio));
  if (downloadsAvailable) {
    const ready = current?.state === 'ready';
    const downloading = current && ['waiting', 'running', 'paused'].includes(current.state);
    const download = ready || downloading
      ? button(ready ? 'Descargado' : 'En descarga', () => current.state === 'paused' ? changeView('downloads') : removeDownloadButton(current, downloading).click())
      : downloadAction(play, current);
    if (ready) download.querySelector('path').setAttribute('d', iconPaths.downloaded);
    download.classList.toggle('episode-state-download', ready);
    controls.append(download);
  }
  const choose = button(memberships.length ? 'Añadido' : 'Añadir a playlist', () => choosePlaylist(podcast, episode));
  if (memberships.length) {
    const label = 'Añadido a ' + memberships.map(list => list.name).join(', ') + '. Añadir a otra playlist';
    choose.setAttribute('aria-label', label);
    choose.title = label;
    choose.classList.add('episode-state-added');
  }
  controls.prepend(choose);
  const copy = item.querySelector('.row-copy');
  copy.prepend(element('span', play.podcast, 'story-show'));
  const meta = copy.querySelector('p') || element('p');
  meta.textContent = validDuration(play.duration) ? durationLabel(play.duration) : 'Duración desconocida';
  if (newEpisodesThisSession.has(play.key)) meta.append(element('strong', '• Nuevo'));
  else if (record?.complete) meta.append(element('strong', '✓ Escuchado'));
  else if (record?.position) meta.append(element('strong', 'En curso'));
  copy.append(meta);
  copy.onclick = event => { if (!event.target.closest('button')) open(); };
  return item;
}

function newsView() {
  const history = listeningHistory();
  const records = new Map(history.map(record => [record.key, record]));
  const headlines = library.podcasts.flatMap(podcast => podcast.episodes.map(episode => ({ podcast, episode, play: feedEpisode(podcast, episode) })))
    .filter(item => item.play.date && !records.get(item.play.key)?.complete)
    .sort((a, b) => b.play.date.localeCompare(a.play.date)).slice(0, 50);
  const rows = headlines.map(({ podcast, episode, play }) =>
    episodeStory(podcast, episode, play, records.get(play.key), () => openNewsEpisode(play)));
  return groupedNews(headlines, rows);
}

function episodePresentation(episode, podcasts = library.podcasts) {
  if (isLocalAudio(episode)) return episode;
  const match = matchingEpisode(episode, podcasts);
  const show = match?.podcast || durationFeed(episode, podcasts);
  const title = episode.podcast === 'Playlist importada' ? episode.title.split(' - ', 1)[0].trim() : '';
  const importedShow = title && podcasts.some(podcast => podcast.title === title) ? title : '';
  return { ...episode, ...(show ? { speedFeed: show.feed } : {}), podcast: show?.title || importedShow || episode.podcast,
    artwork: artworkUrl(episode.artwork) || match?.episode.artwork || show?.artwork || '',
    showArtwork: show?.artwork || '' };
}

function episodeArtwork(episode) { return episodePresentation(episode).artwork; }

function repairPlaylistMetadata(value) {
  for (const list of value.playlists) for (const entry of list.entries) {
    const presentation = episodePresentation(entry, value.podcasts);
    if (presentation.podcast) entry.podcast = presentation.podcast;
    if (presentation.artwork) entry.artwork = presentation.artwork;
  }
}

function matchingEpisode(entry, podcasts) {
  const identity = podcasts.find(podcast => entry.key === JSON.stringify([podcast.feed, entry.id]));
  const identified = identity?.episodes.find(episode => episode.id === entry.id);
  if (identified) return { podcast: identity, episode: identified };
  let exact = null;
  for (const podcast of podcasts) for (const episode of podcast.episodes) {
    if (episode.audio !== entry.audio) continue;
    if (exact) return null;
    exact = { podcast, episode };
  }
  if (exact || entry.podcast !== 'Playlist importada') return exact;
  const title = entry.title.trim().toLocaleLowerCase('es');
  let match = null;
  for (const podcast of podcasts) {
    const prefix = podcast.title.trim().toLocaleLowerCase('es') + ' - ';
    for (const episode of podcast.episodes) {
      const name = episode.title.trim().toLocaleLowerCase('es');
      if (title !== name && title !== prefix + name) continue;
      if (match) return null;
      match = { podcast, episode };
    }
  }
  return match;
}

function episodeDuration(entry) {
  if (validDuration(entry.duration)) return entry.duration;
  const duration = matchingEpisode(entry, library.podcasts)?.episode.duration;
  return validDuration(duration) ? duration : null;
}
function rememberDurations(durations) {
  const hasChanges = library.playlists.some(list => list.entries.some(entry =>
    !validDuration(entry.duration) && durations.has(entry.audio)));
  if (!hasChanges) return false;
  persist(next => {
    for (const list of next.playlists) for (const entry of list.entries) {
      if (!validDuration(entry.duration) && durations.has(entry.audio)) entry.duration = durations.get(entry.audio);
    }
  });
  return true;
}

function rememberDuration(episode, value) {
  if (!validDuration(value)) return;
  if (rememberDurations(new Map([[episode.audio, Math.floor(value)]]))) updatePlaylistDurations();
}

function updatePlaylistDurations() {
  if (ui.view !== 'playlist' || ui.episodeDetails) return;
  const list = library.playlists.find(item => item.id === ui.selected);
  if (!list) return;
  $('subtitle').textContent = playlistSummary(list);
  const durations = new Map(list.entries.map(entry => [entry.key, episodeDuration(entry)]));
  for (const row of document.querySelectorAll('.playlist-rows [data-episode-key]')) {
    const duration = durations.get(row.dataset.episodeKey);
    const label = row.querySelector('.episode-duration');
    if (label && validDuration(duration)) label.textContent = durationLabel(duration);
  }
  const check = $('check-playlist-durations');
  if (check) {
    check.hidden = ![...durations.values()].includes(null);
    check.disabled = checkingDurations;
    check.textContent = checkingDurations ? 'Consultando duraciones…' : 'Consultar duraciones';
  }
}

function startPlaylistDurationCheck() {
  if (document.hidden || ui.view !== 'playlist' || ui.episodeDetails) return;
  const list = library.playlists.find(item => item.id === ui.selected);
  if (list) checkPlaylistDurations(list, true).catch(error => notice(message(error, 'No se pudieron consultar las duraciones.'), true));
}
document.addEventListener('visibilitychange', startPlaylistDurationCheck);

function durationFeed(entry, podcasts = library.podcasts) {
  const identity = podcasts.find(podcast => entry.key === JSON.stringify([podcast.feed, entry.id]));
  if (identity) return identity;
  const matches = podcasts.filter(podcast => entry.podcast === 'Playlist importada'
    ? entry.title.startsWith(podcast.title + ' - ')
    : entry.podcast === podcast.title);
  return matches.length === 1 ? matches[0] : null;
}

function readFeedDuration(entry, podcast) {
  let request = durationFeedRequests.get(podcast.feed);
  if (!request) {
    request = loadPodcast(podcast).catch(() => null).then(updated => {
      if (!updated?.artwork || podcast.artwork === updated.artwork) return updated;
      // Keep the existing episode cache and recover the programme's published cover.
      if (library.podcasts.some(item => item.feed === podcast.feed)) {
        persist(next => {
          const show = next.podcasts.find(item => item.feed === podcast.feed);
          show.artwork = updated.artwork;
          repairPlaylistMetadata(next);
        });
      }
      return updated;
    });
    durationFeedRequests.set(podcast.feed, request);
  }
  return request.then(updated => {
    if (!updated) return null;
    const title = entry.title.replace(podcast.title + ' - ', '').trim().toLocaleLowerCase('es');
    const titles = updated.episodes.filter(episode => episode.title.trim().toLocaleLowerCase('es') === title);
    const match = matchingEpisode(entry, [updated])?.episode || (titles.length === 1 ? titles[0] : null);
    return validDuration(match?.duration) ? match.duration : null;
  });
}

async function checkPlaylistDurations(list, automatic = false) {
  if (checkingDurations) return;
  const missing = [...new Map(list.entries.filter(entry =>
    (episodeDuration(entry) === null || (!episodeArtwork(entry) && durationFeed(entry))) &&
    (!automatic || !attemptedDurations.has(entry.audio))).map(entry => [entry.audio, entry])).values()];
  if (!missing.length) return;
  if (!automatic) durationFeedRequests.clear();
  checkingDurations = true;
  updatePlaylistDurations();
  let next = 0;
  let checked = 0;
  const active = () => ui.view === 'playlist' && ui.selected === list.id && !ui.episodeDetails;
  async function worker() {
    while (active() && next < missing.length) {
      const entry = missing[next++];
      attemptedDurations.add(entry.audio);
      const podcast = durationFeed(entry);
      let duration = episodeDuration(entry);
      if (podcast && (duration === null || !episodeArtwork(entry))) duration = await readFeedDuration(entry, podcast) ?? duration;
      if (!validDuration(duration) && active() && isLocalAudio(entry) && location.hostname === 'podcast.local') {
        try {
          const response = await fetch(`/local-duration?url=${encodeURIComponent(entry.audio)}`, { signal: AbortSignal.timeout(8000) });
          if (response.ok) duration = Number(await response.text());
        } catch { /* The file may have been moved or access revoked. */ }
      } else if (!validDuration(duration) && active()) {
        const source = offlineAudio(entry) || (entry.audio.startsWith('https:') && entry.audio);
        if (source) duration = await readAudioDuration(source);
      }
      rememberDuration(entry, duration);
      checked++;
      if (active() && !automatic) notice(`Consultando duraciones · ${checked} de ${missing.length}`);
    }
  }
  try {
    await Promise.allSettled(Array.from({ length: Math.min(4, missing.length) }, worker)).then(results => {
      const failure = results.find(result => result.status === 'rejected');
      if (failure) throw failure.reason;
    });
  } finally {
    checkingDurations = false;
    if (active()) render();
    else {
      updatePlaylistDurations();
      startPlaylistDurationCheck();
    }
  }
  if (active() && !automatic) {
    const current = library.playlists.find(item => item.id === list.id);
    const remaining = current?.entries.filter(entry => episodeDuration(entry) === null).length || 0;
    notice(remaining ? `Episodios cuya duración no se pudo consultar: ${remaining}.` : 'Duración de la playlist actualizada.');
  }
}

function durationLabel(value) {
  const seconds = Math.floor(value);
  const minutes = Math.floor(seconds / 60) % 60;
  const hours = Math.floor(seconds / 3600);
  return hours ? `${hours}:${String(minutes).padStart(2, '0')}:${String(seconds % 60).padStart(2, '0')}` : `${minutes}:${String(seconds % 60).padStart(2, '0')}`;
}

function row(title, description, actions, { onSelect, marker, artwork, episode = false, inlineActions = false, coverLabel } = {}) {
  const item = element('li', undefined, episode ? 'row episode' : 'row');
  if (inlineActions) item.classList.add('episode-inline-actions');
  const source = artworkUrl(artwork);
  if (source || marker || coverLabel) {
    const cover = coverLabel ? button(coverLabel, onSelect, 'mark podcast-cover-button') : element('span', undefined, 'mark');
    cover.textContent = marker || title[0]?.toUpperCase();
    if (coverLabel) cover.setAttribute('aria-label', coverLabel);
    else cover.setAttribute('aria-hidden', 'true');
    if (source) {
      const image = element('img', undefined, 'cover');
      image.alt = '';
      image.loading = 'lazy';
      image.decoding = 'async';
      image.referrerPolicy = 'no-referrer';
      image.addEventListener('error', () => image.remove(), { once: true });
      image.src = source;
      cover.append(image);
    }
    item.append(cover);
  }
  const copy = element('div', undefined, 'row-copy');
  const heading = element('h3');
  if (onSelect) heading.append(button(title, onSelect));
  else heading.textContent = title;
  copy.append(heading);
  if (description) copy.append(element('p', description, 'muted'));
  const controls = element('div', undefined, 'row-actions');
  if (episode && !inlineActions && actions.length > 1) {
    controls.append(actions[0]);
    const menu = element('details', undefined, 'episode-menu');
    const summary = element('summary', '⋮');
    summary.setAttribute('aria-label', `Opciones de ${title}`);
    const options = element('div', undefined, 'episode-menu-options');
    for (const action of actions.slice(1)) {
      action.addEventListener('click', () => { menu.open = false; });
      options.append(action);
    }
    menu.append(summary, options);
    controls.append(menu);
  } else controls.append(...actions);
  item.append(copy, controls);
  return item;
}

function panelRows(rows, emptyMessage) {
  const surface = element('section', undefined, 'surface');
  if (!rows.length) {
    surface.classList.add('empty');
    surface.append(element('p', emptyMessage, 'muted'));
    return surface;
  }
  const list = element('ul', undefined, 'list');
  list.append(...rows);
  surface.append(list);
  return surface;
}

function podcastSearch() {
  const search = element('form', undefined, 'surface');
  const field = input('query', 'Buscar', { id: 'podcast-search', type: 'search', value: ui.query, placeholder: 'Buscar', required: true, minLength: 2, maxLength: 100 });
  const query = field.querySelector('input');
  query.addEventListener('input', () => { ui.query = query.value; });
  const controls = element('div', undefined, 'search');
  const submit = button('Buscar', () => {});
  submit.type = 'submit';
  submit.disabled = ui.searching;
  const rss = button('RSS', rssDialog, 'quiet rss-action');
  rss.setAttribute('aria-label', 'Añadir por RSS');
  rss.title = 'Añadir por RSS';
  controls.append(query, submit, rss);
  field.htmlFor = query.id;
  search.append(field, controls);
  search.addEventListener('submit', async event => {
    event.preventDefault();
    const term = query.value.trim();
    if (term.length < 2) return;
    const version = ++searchVersion;
    ui.query = term;
    ui.searching = true;
    notice();
    submit.disabled = true;
    submit.setAttribute('aria-label', 'Buscando…');
    try {
      const results = await searchPodcasts(term);
      if (version === searchVersion) ui.results = results;
    } catch (error) {
      if (version === searchVersion && ui.view === 'library' && ui.librarySearch) notice(message(error, 'No se pudo buscar.'), true);
    } finally {
      if (version === searchVersion) {
        ui.searching = false;
        if (ui.view === 'library' && ui.librarySearch) {
          const focused = search.contains(document.activeElement);
          render();
          if (focused) $('podcast-search').focus();
        }
      }
    }
  });
  const content = [search];
  if (ui.results) {
    content.push(panelRows(ui.results.map(podcast => {
      const exists = library.podcasts.some(item => item.feed === podcast.feed);
      const open = () => previewPodcast(podcast);
      const result = row(podcast.title, podcast.author, [button(exists ? 'Ver episodios' : 'Seguir', exists ? open : run(() => subscribe(podcast)))], {
        marker: podcast.title[0]?.toUpperCase(), artwork: podcast.artwork, onSelect: open, coverLabel: `Abrir ficha de ${podcast.title}`,
      });
      result.classList.add('podcast-search-result');
      result.addEventListener('click', event => { if (!event.target.closest('button')) open(); });
      return result;
    }), 'No hay resultados para esa búsqueda.'));
  }
  return content;
}

function playlists() {
  return panelRows(library.playlists.map(list => row(list.name, `${list.entries.length} episodios`, [button('Abrir', () => changeView('playlist', list.id))], { marker: list.name[0]?.toUpperCase(), onSelect: () => changeView('playlist', list.id) })), 'Crea una playlist para guardar y ordenar episodios.');
}

function collection() {
  const order = localStorage.getItem(libraryOrderKey) || 'recent';
  const label = element('label', undefined, 'library-sort');
  label.append(element('span', 'Ordenar'));
  const select = element('select');
  select.id = 'library-order';
  select.setAttribute('aria-label', 'Ordenar biblioteca');
  for (const [value, title] of [['title', 'Nombre (A–Z)'], ['recent', 'Más reciente']]) {
    const option = element('option', title);
    option.value = value;
    select.append(option);
  }
  select.options[0].textContent = 'A–Z';
  select.options[1].textContent = 'Recientes';
  addIcon(label, '⇅');
  select.value = order;
  select.onchange = () => {
    localStorage.setItem(libraryOrderKey, select.value);
    render();
    $('library-order')?.focus();
  };
  label.append(select);
  const tools = element('div', undefined, 'library-tools');
  const searchToggle = button('Buscar', () => {
    ui.librarySearch = !ui.librarySearch;
    render();
    $(ui.librarySearch ? 'podcast-search' : 'library-search-toggle').focus();
  });
  searchToggle.id = 'library-search-toggle';
  searchToggle.setAttribute('aria-label', 'Buscar podcasts');
  searchToggle.title = 'Buscar podcasts';
  searchToggle.setAttribute('aria-expanded', String(Boolean(ui.librarySearch)));
  searchToggle.setAttribute('aria-controls', 'library-search');
  if (library.podcasts.length) tools.append(label);
  tools.append(searchToggle);
  const searchPanel = element('section', undefined, 'stack');
  searchPanel.id = 'library-search';
  searchPanel.hidden = !ui.librarySearch;
  if (ui.librarySearch) searchPanel.append(...podcastSearch());
  const collator = new Intl.Collator('es', { sensitivity: 'base', numeric: true });
  const podcasts = library.podcasts.map(podcast => ({
    podcast,
    latest: podcast.episodes.reduce((latest, episode) => {
      const date = Date.parse(episode.date);
      return Number.isFinite(date) ? Math.max(latest, date) : latest;
    }, -Infinity),
  }));
  podcasts.sort((a, b) => (order === 'recent' ? b.latest - a.latest : 0) ||
    collator.compare(a.podcast.title, b.podcast.title) || a.podcast.feed.localeCompare(b.podcast.feed));
  if (podcasts.length) {
    const [title, grid] = shelf(podcasts);
    const query = searchPanel.querySelector('#podcast-search');
    if (query) {
      const match = () => {
        const term = query.value.trim().toLocaleLowerCase('es');
        let matches = 0;
        for (const tile of grid.children) {
          tile.hidden = !tile.querySelector('b').textContent.toLocaleLowerCase('es').includes(term);
          if (!tile.hidden) matches++;
        }
        title.hidden = !matches;
        if (term) title.querySelector('small').textContent = matches + (matches === 1 ? ' podcast' : ' podcasts');
        else title.querySelector('small').textContent = total;
      };
      const total = title.querySelector('small').textContent;
      query.addEventListener('input', match);
      match();
    }
    return [tools, searchPanel, title, grid];
  }
  return [tools, searchPanel, panelRows([], 'Usa la lupa para buscar podcasts y añadirlos a tu biblioteca.')];
}

function unfollowButton(podcast) {
  const control = button('Dejar de seguir', () => {
    openDialog('Dejar de seguir', [element('p', `¿Quitar «${podcast.title}» de tu biblioteca? Se conservarán los episodios que guardaste en playlists.`)], () => {
      persist(next => { next.podcasts = next.podcasts.filter(item => item.feed !== podcast.feed); });
      changeView('library');
    }, 'Dejar de seguir');
  });
  control.setAttribute('aria-label', `Dejar de seguir ${podcast.title}`);
  control.title = 'Suscrito · Dejar de seguir';
  return control;
}

function podcastSpeedSetting(podcast) {
  const field = element('label', 'Velocidad por defecto', 'surface podcast-speed');
  const select = element('select');
  select.add(new Option('General', ''));
  for (let step = 5; step <= 20; step++) {
    select.add(new Option((step / 10).toFixed(1).replace('.', ',') + '×', String(step / 10)));
  }
  select.value = String(podcastRates()[podcast.feed] || '');
  select.onchange = run(() => {
    try { savePodcastRate(podcast.feed, select.value); }
    finally { select.value = String(podcastRates()[podcast.feed] || ''); }
  });
  field.append(select);
  return field;
}

function podcastView(podcast, preview = false) {
  const controls = element('div', undefined, 'row-actions back podcast-episode-tools');
  if (preview) controls.append(button('Seguir', run(() => subscribe(podcast, true))));
  else controls.append(button('Actualizar', run(async () => {
    await refreshFeed(podcast);
    render();
    notice('Episodios actualizados.');
  })), unfollowButton(podcast));
  const progress = new Map(listeningHistory().map(record => [record.key, record]));
  const filter = element('label', 'Mostrar', 'episode-filter');
  const choices = element('select');
  const filters = [['all', 'Todos'], ['pending', 'Por escuchar'], ['started', 'En curso'], ['complete', 'Escuchados']];
  if (downloadsAvailable) filters.push(['downloaded', 'Descargados']);
  for (const [value, label] of filters) {
    const option = element('option', label);
    option.value = value;
    choices.append(option);
  }
  choices.value = ui.episodeFilter ?? 'all';
  choices.onchange = () => { ui.episodeFilter = choices.value; render(); $('episode-filter').focus(); };
  choices.id = 'episode-filter';
  filter.append(choices);
  controls.append(filter);
  const visible = podcast.episodes.filter(episode => {
    const state = progress.get(feedEpisode(podcast, episode).key);
    if (choices.value === 'pending') return !state?.complete && !state?.position;
    if (choices.value === 'started') return !state?.complete && state?.position > 0;
    if (choices.value === 'complete') return state?.complete;
    if (choices.value === 'downloaded') return downloadFor(feedEpisode(podcast, episode))?.state === 'ready';
    return true;
  });
  if (!preview) {
    const queue = visible.map(episode => feedEpisode(podcast, episode));
    const list = element('ul', undefined, 'list dense-news stories');
    visible.forEach((episode, index) => {
      const entry = queue[index];
      list.append(episodeStory(podcast, episode, entry, progress.get(entry.key), () => {
        const fields = episodeDetailView(entry, queue);
        for (const action of fields[0].querySelectorAll('button')) {
          action.addEventListener('click', () => $('dialog').close(), true);
        }
        openDialog(entry.title, fields);
      }));
    });
    if (!visible.length) list.append(element('li', 'No hay episodios con este filtro.', 'muted'));
    const auto = button('Auto', () => {
      const fields = [podcastSpeedSetting(podcast)];
      if (window.PodcastDownloads?.enqueue) {
        const smart = smartPanel(podcast);
        smart.open = true;
        fields.unshift(smart);
      }
      openDialog('Ajustes del podcast', fields);
    }, 'auto-podcast');
    addIcon(auto, '⤓');
    auto.setAttribute('aria-label', 'Descarga automática y velocidad');
    controls.append(auto);
    return [controls, list];
  }
  const episodes = panelRows(visible.map(episode => {
    const entry = feedEpisode(podcast, episode);
    const record = progress.get(entry.key);
    return row(episode.title, [episodeDate(episode.date), progressText(record)].filter(Boolean).join(' · '),
      [...listeningActions(entry, [entry], 0, record), button('Añadir a playlist', () => choosePlaylist(podcast, episode))],
      { episode: true, inlineActions: true, artwork: entry.artwork });
  }), choices.value === 'all' ? 'Este podcast todavía no tiene episodios de audio.' : 'No hay episodios con ese estado.');
  const description = preview && podcast.description
    ? new DOMParser().parseFromString(podcast.description, 'text/html').body.textContent.trim() : '';
  const automatic = !preview && window.PodcastDownloads?.enqueue ? [smartPanel(podcast)] : [];
  if (!preview) automatic.push(podcastSpeedSetting(podcast));
  return [...(description ? [element('p', description, 'surface')] : []), ...automatic, controls, episodes];
}

function searchPreviewView(preview) {
  if (preview.podcast) return podcastView(preview.podcast, true);
  return [element('p', preview.loading ? 'Cargando episodios…' : preview.error, 'surface')];
}

const selectedEpisodes = new Set();
function activePlaylistEpisode(key) {
  const panel = $('player');
  return !panel.hidden && panel.dataset.episodeKey === key;
}
function visibleEntries(list) {
  return ui.onlyDownloaded
    ? list.entries.filter(entry => isLocalAudio(entry) || downloadFor(entry)?.state === 'ready')
    : list.entries;
}
function playlistSummary(list) {
  const entries = visibleEntries(list);
  let total = 0, missing = 0;
  for (const entry of entries) {
    const duration = episodeDuration(entry);
    if (duration !== null) total += duration;
    else missing++;
  }
  const seconds = Math.floor(total);
  const time = [Math.floor(seconds / 3600), Math.floor(seconds / 60) % 60, seconds % 60]
    .map(value => String(value).padStart(2, '0')).join(':');
  const count = `${entries.length} ${entries.length === 1 ? 'episodio' : 'episodios'}`;
  if (!missing) return count + ' · ' + durationLabel(seconds);
  if (!entries.length) return count + ', 00:00:00';
  if (missing === entries.length) return `${count}, duración desconocida`;
  return missing ? `${count}, ${time} · duración incompleta` : `${count}, ${time}`;
}
function updatePlaylistPlayback() {
  const playing = window.PodcastPlayback ? $('native-player-toggle').dataset.glyph === 'Ⅱ' : !playerAudio.paused;
  for (const row of document.querySelectorAll('.playlist-rows [data-episode-key], .download-rows [data-episode-key]')) {
    const active = activePlaylistEpisode(row.dataset.episodeKey);
    row.classList.toggle('active-episode', active);
    const control = row.querySelector('.playlist-play');
    const pause = active && playing;
    control.classList.toggle('show-pause', pause);
    control.setAttribute('aria-label', pause ? 'Pausar' : 'Reproducir');
    const status = row.querySelector('.on-air span');
    if (active && status) status.textContent = pause ? 'En reproducción' : 'En pausa';
    control.title = pause ? 'Pausar' : 'Reproducir';
  }
  updateLiveRow();
}
new MutationObserver(updatePlaylistPlayback).observe($('player'), { attributes: true, subtree: true, attributeFilter: ['hidden', 'data-episode-key', 'data-glyph'] });
for (const event of ['play', 'pause', 'ended']) playerAudio.addEventListener(event, updatePlaylistPlayback);

function showDescription(text) {
  const doc = new DOMParser().parseFromString(text || '', 'text/html');
  for (const node of doc.querySelectorAll('script,style')) node.remove();
  for (const node of doc.querySelectorAll('br,p,li,div')) node.after('\n');
  return doc.body.textContent.trim().replace(/\n{3,}/g, '\n\n');
}

// Ignore the click sent after touch release, even if a re-render replaced the row.
let ignorePlaylistRelease = false;
document.addEventListener('pointerdown', () => { ignorePlaylistRelease = false; }, true);
document.addEventListener('click', event => {
  if (ignorePlaylistRelease && event.detail) {
    event.preventDefault();
    event.stopImmediatePropagation();
  }
  ignorePlaylistRelease = false;
}, true);

function actionSheet(title, actions) {
  const panel = element('div', undefined, 'sheet-options');
  for (const action of actions) {
    if (action.hidden) continue;
    const choice = button(action.textContent, () => {
      $('dialog').close();
      action.click();
    }, action.classList.contains('danger') ? 'danger' : 'quiet');
    choice.disabled = action.disabled;
    panel.append(choice);
  }
  openDialog(title, [panel]);
}

function sendEpisode(list, episode, move) {
  const destinations = library.playlists.filter(other => other.id !== list.id);
  if (!destinations.length) return notice('Crea otra playlist para este episodio.', true);
  const same = entry => entry.key === episode.key || (episode.audio && entry.audio === episode.audio);
  const actions = destinations.map(other => {
    const exists = other.entries.some(same);
    const option = button(other.name + (exists ? ' · Ya en la lista' : ''), run(() => {
      persist(next => transferEpisodes(next, list.id, other.id, [episode.key], move));
      render();
      notice((move ? 'Movido a ' : 'Añadido a ') + other.name);
    }));
    option.disabled = !move && exists;
    return option;
  });
  actionSheet(move ? 'Mover a otra playlist' : 'Añadir a otra playlist', actions);
}

function playlistTools(controls, list) {
  const syncButton = controls.querySelector('#send-running-list');
  const more = [...controls.children].filter(item => item !== syncButton);
  const add = button('Crear una playlist', () => actionSheet(list.name, more));
  add.setAttribute('aria-label', 'Añadir y gestionar playlist');
  const sort = button('Ordenar', () => sortPlaylistDialog(list.id));
  sort.disabled = list.entries.length < 2;
  const filter = button('Solo descargados', () => {
    ui.onlyDownloaded = !ui.onlyDownloaded;
    render();
  }, 'compact-action');
  filter.setAttribute('aria-label', 'Solo descargados');
  filter.setAttribute('aria-pressed', String(Boolean(ui.onlyDownloaded)));
  filter.title = filter.getAttribute('aria-label');
  addIcon(filter, 'downloaded');
  controls.replaceChildren(add, sort);
  if (downloadsAvailable) controls.append(filter);
  if (syncButton) addIcon(syncButton, '◉');
  return syncButton;
}

function updateLiveRow() {
  if (ui.view !== 'playlist') return;
  const active = document.querySelector('.playlist-rows .active-episode .live-progress');
  if (!active) return;
  if (!nativePlayback) {
    const audio = playerAudio;
    active.hidden = !Number.isFinite(audio.duration) || !audio.duration;
    if (!active.hidden) {
      active.firstElementChild.value = audio.currentTime / audio.duration;
      active.lastElementChild.textContent = '−' + durationLabel(Math.max(0, audio.duration - audio.currentTime));
    }
    return;
  }
  const seek = $('native-player-position');
  const duration = Number(seek.max);
  active.hidden = !duration;
  if (!duration) return;
  active.firstElementChild.value = Number(seek.value) / duration;
  active.lastElementChild.textContent = $('player-remaining').textContent;
}
new MutationObserver(updateLiveRow).observe($('player-remaining'), {childList:true});

function decorateEpisode(item, episode, actions, selectionKey) {
  const copy = item.querySelector('.row-copy');
  const label = element('span', undefined, 'on-air');
  addIcon(label, 'wave');
  label.append(element('span'));
  copy.prepend(label);
  const live = element('div', undefined, 'live-progress');
  live.append(element('progress'), element('small'));
  copy.append(live);
  const menu = button('⋮', () => actionSheet(episode.title, actions), 'episode-options');
  menu.setAttribute('aria-label', 'Opciones de ' + episode.title);
  item.querySelector('.episode-menu').replaceWith(menu);
  if (selectedEpisodes.size) {
    const chosen = selectedEpisodes.has(selectionKey);
    const mark = button(chosen ? '✓' : '○', () => {}, 'select-mark');
    mark.setAttribute('aria-label', chosen ? 'Deseleccionar' : 'Seleccionar');
    mark.setAttribute('aria-pressed', String(chosen));
    item.querySelector('.row-actions').append(mark);
  }
  const cover = item.querySelector('.episode-cover');
  const expanded = ui.openRow === selectionKey;
  function expand() {
    ui.openRow = ui.openRow === selectionKey ? null : selectionKey;
    render();
  }
  cover.onclick = expand;
  cover.setAttribute('aria-expanded', String(expanded));
  cover.setAttribute('aria-label', 'Descripción de ' + episode.title);
  copy.tabIndex = 0;
  copy.setAttribute('role','button');
  copy.setAttribute('aria-expanded', String(expanded));
  copy.onclick = expand;
  copy.onkeydown = event => {
    if (event.key === 'Enter' || event.key === ' ') { event.preventDefault(); copy.click(); }
  };
  if (expanded) {
    const description = element('div', undefined, 'inline-description');
    const match = matchingEpisode(episode, library.podcasts);
    const text = showDescription(episode.description || match?.episode.description);
    const paragraph = element('p', text || 'Sin descripción disponible.');
    description.append(paragraph);
    if (!text && !isLocalAudio(episode)) {
      const show = match?.podcast || durationFeed(episode);
      const feed = show?.feed || episodeFeed(episode);
      if (feed?.startsWith('https:')) {
        paragraph.textContent = 'Buscando la descripción…';
        loadPodcast(show || {feed}).then(updated => {
          const entry = updated.episodes.find(item => item.id === episode.id || item.audio === episode.audio);
          paragraph.textContent = showDescription(entry?.description) || 'Sin descripción disponible.';
        }).catch(() => { paragraph.textContent = 'No se pudo consultar la descripción.'; });
      }
    }
    item.append(description);
  }
}

function enablePlaylistDrag(handle, item, onDrop) {
  handle.style.touchAction = 'none';
  let drag;
  function stop() {
    if (!drag) return;
    cancelAnimationFrame(drag.frame);
    window.removeEventListener('blur', stop);
    drag.target?.classList.remove('drop-target');
    item.classList.remove('dragging');
    item.style.translate = '';
    drag = null;
  }

  function update() {
    const { rows, scroller, startScroll, startY, top, bottom, height, grab } = drag;
    const y = Math.max(top, Math.min(bottom, drag.y));
    const delta = scroller.scrollTop - startScroll;
    const minTop = Math.max(top, drag.first - delta);
    const maxTop = Math.min(bottom, drag.end - delta) - height;
    const cardTop = Math.max(minTop, Math.min(maxTop, y - grab));
    const offset = cardTop - startY + grab + delta;
    item.style.translate = '0 ' + offset + 'px';
    // Compare with the original row centres, including the spaces between cards.
    const center = cardTop + height / 2 + delta;
    let low = 0, high = rows.length - 1;
    while (low < high) {
      const mid = (low + high) >> 1;
      if (center > (rows[mid].center + rows[mid+1].center) / 2) low = mid + 1;
      else high = mid;
    }
    const target = rows[low].node;
    if (target !== drag.target) {
      drag.target?.classList.remove('drop-target');
      drag.target = target;
      if (target !== item) target.classList.add('drop-target');
    }
  }

  function frame(time) {
    if (!drag || !item.isConnected || document.hidden) { stop(); return; }
    const { top, bottom, y, scroller } = drag;
    const edge = Math.min(76, (bottom - top) / 4);
    const depth = Math.max(0, Math.min(1, 1 - Math.min(y - top, bottom - y) / edge));
    const elapsed = Math.max(0, Math.min(50, time - drag.last));
    drag.last = time;
    if (depth > 0) {
      // Accumulate fractional pixels independently of browser scroll rounding.
      const speed = y < (top + bottom) / 2 ? -180 : 180;
      drag.remainder += speed * depth * elapsed / 1000;
      const pixels = Math.trunc(drag.remainder);
      drag.remainder -= pixels;
      if (pixels) scroller.scrollTop = Math.min(drag.maxScroll, scroller.scrollTop + pixels);
    }
    update();
    drag.frame = requestAnimationFrame(frame);
  }

  handle.addEventListener('pointerdown', event => {
    if (event.button !== 0 || drag || event.isPrimary === false) return;
    event.preventDefault();
    handle.setPointerCapture(event.pointerId);
    const main = $('main');
    const nested = /auto|scroll/.test(getComputedStyle(main).overflowY);
    const scroller = nested ? main : document.scrollingElement;
    const top = nested ? Math.max(0, main.getBoundingClientRect().top) : 0;
    let bottom = nested ? Math.min(window.innerHeight, main.getBoundingClientRect().bottom) : window.innerHeight;
    if (!nested) {
      for (const bar of document.querySelectorAll('.shell nav, #player:not([hidden])')) {
        const rect = bar.getBoundingClientRect();
        if (getComputedStyle(bar).position === 'fixed' && rect.top > top) bottom = Math.min(bottom, rect.top);
      }
    }
    const rows = Array.from(item.parentElement.children, node => {
      const rect = node.getBoundingClientRect();
      return { node, center: rect.top + rect.height / 2 };
    });
    const rect = item.getBoundingClientRect();
    drag = { id: event.pointerId, rows, scroller, top, bottom, height: rect.height,
      first: rows[0].node.getBoundingClientRect().top, end: rows.at(-1).node.getBoundingClientRect().bottom,
      maxScroll: scroller.scrollHeight - scroller.clientHeight,
      grab: event.clientY - rect.top, startScroll: scroller.scrollTop, startY: event.clientY,
      y: event.clientY, remainder: 0 };
    window.addEventListener('blur', stop);
  });
  handle.addEventListener('pointermove', event => {
    if (!drag || drag.id !== event.pointerId) return;
    drag.y = event.clientY;
    if (drag.last === undefined) {
      if (Math.abs(drag.y - drag.startY) < 4) return;
      item.classList.add('dragging');
      drag.last = performance.now();
      drag.frame = requestAnimationFrame(frame);
    }
    update();
  });
  handle.addEventListener('pointerup', event => {
    if (!drag || drag.id !== event.pointerId) return;
    if (drag.last !== undefined) { drag.y = event.clientY; update(); }
    const target = drag.target;
    stop();
    if (target && target !== item) onDrop(target.dataset.episodeKey);
  });
  handle.addEventListener('pointercancel', stop);
  handle.addEventListener('lostpointercapture', stop);
}

function enableGlobalSwipe(row, listId, key) {
  const contents = element('div', undefined, 'playlist-swipe-contents');
  contents.append(...row.childNodes);
  const cue = element('div', undefined, 'playlist-swipe-cue');
  cue.setAttribute('aria-hidden', 'true');
  row.append(cue, contents);
  row.classList.add('playlist-swipeable');
  let gesture;
  let suppressClickUntil = 0;

  row.addEventListener('pointerdown', event => {
    if (!event.isPrimary || event.button !== 0 || selectedEpisodes.size ||
        event.target.closest('.drag-handle, .row-actions')) return;
    gesture = { id: event.pointerId, x: event.clientX, y: event.clientY, bounds: row.getBoundingClientRect() };
  });
  row.addEventListener('pointermove', event => {
    if (!gesture || event.pointerId !== gesture.id) return;
    const dx = event.clientX - gesture.x;
    const dy = event.clientY - gesture.y;
    if (!gesture.active) {
      if (Math.abs(dy) > 10 && Math.abs(dy) >= Math.abs(dx)) { gesture = null; return; }
      if (Math.abs(dx) < 10 || Math.abs(dx) < Math.abs(dy) * 1.25) return;
      gesture.active = true;
      // Touch already captures on the element pressed and bubbles to the row.
      if (event.pointerType !== 'touch') row.setPointerCapture(event.pointerId);
    }
    const { width } = gesture.bounds;
    const towardCorrer = dx > 0;
    gesture.ready = completesPlaylistSwipe(gesture.bounds, gesture.x, event.clientX);
    gesture.towardCorrer = towardCorrer;
    row.dataset.swipe = towardCorrer ? 'move' : 'remove';
    row.classList.toggle('swipe-ready', gesture.ready);
    cue.textContent = towardCorrer ? '→  Mover a Correr' : 'Quitar de Global  ×';
    contents.style.transform = `translateX(${Math.min(width, Math.max(-width, dx))}px)`;
  });
  function finish(event, cancelled) {
    if (!gesture || event.pointerId !== gesture.id) return;
    const { active, ready, towardCorrer } = gesture;
    gesture = null;
    if (!active) return;
    ignorePlaylistRelease = true;
    suppressClickUntil = performance.now() + 300;
    delete row.dataset.swipe;
    row.classList.remove('swipe-ready');
    contents.style.transform = '';
    if (cancelled || !ready) return;
    try {
      persist(next => applyGlobalSwipe(next, listId, key, towardCorrer));
      render();
      notice(towardCorrer ? 'Episodio movido a Correr.' : 'Episodio quitado de Global.');
    } catch (error) {
      notice(message(error, 'No se pudo actualizar Global.'), true);
    }
  }
  row.addEventListener('pointerup', event => finish(event, false));
  row.addEventListener('pointercancel', event => finish(event, true));
  row.addEventListener('lostpointercapture', event => {
    if (event.target === row) finish(event, true);
  });
  row.addEventListener('click', event => {
    if (performance.now() >= suppressClickUntil) return;
    event.preventDefault();
    event.stopImmediatePropagation();
  }, true);
}

function listView(list) {
  const isGlobal = list.name.trim().toLocaleLowerCase('es') === 'global';
  const tabs = element('div', undefined, 'playlist-tabs');
  tabs.setAttribute('aria-label', 'Playlists');
  for (const target of library.playlists) {
    const tab = button(target.name, () => { selectedEpisodes.clear(); changeView('playlist', target.id); });
    tab.setAttribute('aria-current', target.id === list.id ? 'true' : 'false');
    tabs.append(tab);
  }
  const controls = element('div', undefined, 'row-actions back');
  controls.classList.add('playlist-controls');
  const isRunning = isRunningPlaylist(list);
  if (isRunning) {
    const send = button('Sincronizar con el reloj', async () => {
      if (ui.sendingWatch) return;
      ui.sendingWatch = true;
      send.disabled = true;
      try {
        if (sync.status().code) await sync.sync();
        const current = library.playlists.find(item => item.id === list.id);
        if (!current) throw new Error('La playlist ya no existe.');
        if (!current.entries.length) throw new Error('Añade episodios a Correr antes de enviarla al reloj.');
        if (current.entries.some(isLocalAudio)) throw new Error('Correr contiene archivos locales que no se pueden enviar al reloj.');
        const episodes = current.entries.map(entry => ({ ...entry, artwork: episodeArtwork(entry) }));
        const result = await sendToWatch([{ name: current.name, episodes }], sync.status().code);
        ui.watch = { lists: [{ name: current.name }], total: result.total, lastSyncAt: null, progressLinked: result.progressLinked };
        notice(`${result.total} episodios enviados. Ahora sincroniza por Wi-Fi en el reloj.`);
      } catch (error) {
        notice(error.status === 404 || error.status === 401 ? 'Vincula primero el reloj en Configuración → Garmin. Si ya está vinculado en otro equipo, usa allí la misma biblioteca compartida.' : message(error, 'No se pudo enviar Correr.'), true);
      } finally {
        ui.sendingWatch = false;
        send.disabled = false;
        const currentButton = $('send-running-list');
        if (currentButton) currentButton.disabled = false;
      }
    }, 'watch-sync-action');
    send.id = 'send-running-list';
    send.disabled = Boolean(ui.sendingWatch);
    controls.append(send);
  }
  controls.append(button('Crear una playlist', () => playlistDialog()));
  if (!isRunning) {
    controls.append(button('Renombrar', () => playlistDialog(list)), button('Eliminar lista', () => {
      openDialog('Eliminar playlist', [element('p', `¿Eliminar «${list.name}» y su orden de escucha?`)], () => {
        persist(next => {
          next.playlists = next.playlists.filter(item => item.id !== list.id || isRunningPlaylist(item));
        });
        changeView('playlists');
      }, 'Eliminar');
    }, 'danger'));
  }
  if (typeof window.PodcastFiles?.pickAudio === 'function') {
    controls.append(button(typeof window.PodcastFiles.pickAudioFolder === 'function' ? 'Añadir archivos de audio' : 'Añadir archivo de audio',
      () => window.PodcastFiles.pickAudio(list.id)));
  }
  if (typeof window.PodcastFiles?.pickAudioFolder === 'function') {
    const linked = window.PodcastFiles.hasAudioFolder?.(list.id);
    controls.append(button(linked ? 'Cambiar carpeta de audio' : 'Añadir carpeta de audio', () => window.PodcastFiles.pickAudioFolder(list.id)));
    if (linked) controls.append(button('Actualizar carpeta', () => window.PodcastFiles.refreshAudioFolder(list.id)));
  }
  if (isGlobal && list.entries.some(entry => episodeDuration(entry) === null)) {
    const check = button(checkingDurations ? 'Consultando duraciones…' : 'Consultar duraciones', run(() => checkPlaylistDurations(list)));
    check.id = 'check-playlist-durations';
    check.disabled = checkingDurations;
    controls.append(check);
  }
  const watch = playlistTools(controls, list);
  const progress = new Map(listeningHistory().map(record => [record.key, record]));
  const progressByAudio = new Map([...listeningHistory()].reverse().filter(record => record.audio).map(record => [record.audio, record]));
  const visible = visibleEntries(list);
  const items = visible.map((episode, position) => {
    const index = visible === list.entries ? position : list.entries.indexOf(episode);
    function move(offset) {
      persist(next => moveEpisode(next.playlists.find(item => item.id === list.id), episode.key, offset));
      render();
      const label = `${offset < 0 ? 'Subir' : 'Bajar'} ${episode.title}`;
      Array.from($('content').querySelectorAll('button')).find(control => !control.disabled && control.getAttribute('aria-label') === label)?.focus();
    }
    const up = button('Subir', run(() => move(-1)));
    const down = button('Bajar', run(() => move(1)));
    up.disabled = index === 0;
    down.disabled = index === list.entries.length - 1;
    const remove = button('Quitar', run(() => {
      persist(next => {
        const target = next.playlists.find(item => item.id === list.id);
        target.entries = target.entries.filter(item => item.key !== episode.key);
      });
      render();
    }));
    const transfer = button('Mover a otra playlist', () => {
      sendEpisode(list, episode, true);
    });
    for (const [control, label] of [[up, 'Subir'], [down, 'Bajar'], [remove, 'Quitar']]) control.setAttribute('aria-label', `${label} ${episode.title}`);
    const direct = progress.get(episode.key);
    const sameAudio = progressByAudio.get(episode.audio);
    const record = (sameAudio?.updatedAt || 0) > (direct?.updatedAt || 0) ? sameAudio : direct;
    const selectionKey = JSON.stringify([list.id, episode.key]);
    const selectEpisode = button(selectedEpisodes.has(selectionKey) ? 'Deseleccionar' : 'Seleccionar', () => {
      ui.openRow = null;
      if (!selectedEpisodes.delete(selectionKey)) selectedEpisodes.add(selectionKey);
      render();
    });
    const actions = [...listeningActions(episode, visible, position, record, list.id), transfer, up, down, remove];
    const podcastName = episodePresentation(episode).podcast;
    const length = episodeDuration(episode);
    const item = row(episode.title, ' ', actions, { marker: '♫', episode: true, artwork: episodeArtwork(episode) });
    const metadata = item.querySelector('.row-copy > p');
    const date = episodeDate(episode.date);
    const progressLabel = record?.complete ? '' : progressText(record);
    const chapter = item.querySelector('.row-copy h3');
    chapter.replaceChildren(element('span', episode.title));
    chapter.title = episode.title;
    metadata.classList.add('playlist-metadata');
    const programme = element('span', undefined, 'playlist-marquee');
    programme.append(element('span', podcastName));
    programme.title = podcastName;
    metadata.replaceChildren(programme,
      ...(date ? [element('span', date, 'playlist-date')] : []),
      element('span', length === null ? 'Duración desconocida' : durationLabel(length), 'episode-duration'),
      ...(progressLabel ? [element('span', progressLabel, 'playlist-position')] : []));
    if (record?.complete) {
      item.classList.add('episode-listened');
      metadata.append(' ', element('span', '✓ Escuchado', 'episode-listened-badge'));
    }
    item.classList.toggle('selected-episode', selectedEpisodes.has(selectionKey));
    bindPlayback(item, actions[0], episode.key);
    const cover = item.querySelector('.mark');
    const details = button('Ver detalles del episodio', () => {}, 'episode-cover');
    details.setAttribute('aria-label', 'Ver detalles del episodio');
    details.replaceChildren(cover);
    if (downloadFor(episode)?.state === 'ready') {
      const indicator = element('span', undefined, 'playlist-download-indicator');
      indicator.title = 'Descargado';
      indicator.setAttribute('aria-hidden', 'true');
      addIcon(indicator, '⤓✓');
      indicator.querySelector('path').setAttribute('d', iconPaths.downloaded);
      metadata.append(indicator);
      details.setAttribute('aria-label', 'Ver detalles del episodio. Descargado');
    }
    item.prepend(details);
    {
      const copyAction = button('Añadir a otra playlist', () => sendEpisode(list, episode, false));
      const info = button('Ver ficha completa', () => openPlaylistEpisode(episode));
      const options = actions.slice(1, actions.indexOf(transfer));
      const download = downloadFor(episode);
      if (download && options.length > 1 && download.state !== 'error') {
        options[1] = removeDownloadButton(download, download.state !== 'ready');
      }
      decorateEpisode(item, episode, [transfer, copyAction, ...options, info, selectEpisode, up, down, remove], selectionKey);
    }
    let press, origin;
    const cancelPress = () => clearTimeout(press);
    let longPressed = false;
    item.addEventListener('contextmenu', event => { event.preventDefault(); cancelPress(); if (!longPressed && !ignorePlaylistRelease) selectEpisode.click(); });
    item.addEventListener('pointerdown', event => {
      if (event.button !== 0 || event.target.closest('.drag-handle, .row-actions')) return;
      origin = [event.clientX, event.clientY];
      longPressed = false;
      press = setTimeout(() => { longPressed = true; ignorePlaylistRelease = true; selectEpisode.click(); }, 480);
    });
    item.addEventListener('click', event => {
      if (!selectedEpisodes.size || event.target.closest('.drag-handle')) return;
      event.preventDefault(); event.stopPropagation(); selectEpisode.click();
    }, true);
    item.addEventListener('pointermove', event => {
      if (origin && Math.hypot(event.clientX - origin[0], event.clientY - origin[1]) > 8) cancelPress();
    });
    for (const name of ['pointerup', 'pointercancel', 'pointerleave']) item.addEventListener(name, cancelPress);
    const handle = button('Arrastrar para ordenar', () => {}, 'drag-handle');
    handle.textContent = '⠿';
    handle.setAttribute('aria-label', `Arrastrar ${episode.title} para ordenar`);
    enablePlaylistDrag(handle, item, destination => {
      persist(next => {
        const entries = next.playlists.find(value => value.id === list.id).entries;
        const from = entries.findIndex(value => value.key === episode.key);
        const to = entries.findIndex(value => value.key === destination);
        if (from >= 0 && to >= 0) entries.splice(to, 0, entries.splice(from, 1)[0]);
      });
      render();
    });
    item.dataset.episodeKey = episode.key;
    item.prepend(handle);
    if (isGlobal) enableGlobalSwipe(item, list.id, episode.key);
    return item;
  });
  const rows = panelRows(items, ui.onlyDownloaded ? 'No hay episodios descargados en esta lista.' : 'Abre un podcast desde Biblioteca y añade sus episodios a esta playlist.');
  rows.classList.add('playlist-rows');
  const selected = list.entries.filter(entry => selectedEpisodes.has(JSON.stringify([list.id, entry.key])));
  const selection = element('div', undefined, 'selection-bar');
  if (selected.length) {
    selection.append(element('strong', `${selected.length} seleccionados`),
      button('Cancelar selección', () => { selectedEpisodes.clear(); render(); }),
      button('Quitar seleccionados', () => openDialog('Quitar episodios', [element('p', `¿Quitar ${selected.length} episodios de esta playlist?`)], () => {
        const keys = new Set(selected.map(entry => entry.key));
        persist(next => { const target = next.playlists.find(item => item.id === list.id); target.entries = target.entries.filter(entry => !keys.has(entry.key)); });
        selectedEpisodes.clear(); render();
      }, 'Quitar')),
      button('Mover seleccionados', () => {
        const field = element('label', 'Playlist de destino');
        const select = element('select'); select.name = 'target';
        for (const target of library.playlists.filter(item => item.id !== list.id)) { const option = element('option', target.name); option.value = target.id; select.append(option); }
        if (!select.options.length) return notice('Crea otra playlist para mover episodios.', true);
        field.append(select);
        openDialog('Mover episodios', [field], data => {
          persist(next => transferEpisodes(next, list.id, data.get('target'), selected.map(entry => entry.key), true));
          selectedEpisodes.clear(); render();
        }, 'Mover');
      }));
  }
  rows.classList.toggle('selecting', Boolean(selected.length));
  if (selected.length) {
    const [count, cancel, remove, move] = selection.children;
    count.textContent = selected.length + (selected.length === 1 ? ' elegido' : ' elegidos');
    move.textContent = 'Mover';
    remove.textContent = 'Quitar';
    cancel.textContent = '×';
    selection.replaceChildren(count, move, remove, cancel);
  }
  return [controls, tabs, ...(watch && !selected.length ? [watch] : []), selection, rows];
}

function sortPlaylistDialog(listId) {
  const collator = new Intl.Collator('es', { numeric: true, sensitivity: 'base' });
  const time = entry => entry.date ? Date.parse(entry.date) : NaN;
  const dateOrder = (entry, fallback) => Number.isFinite(time(entry)) ? time(entry) : fallback;
  const byTitle = (a, b) => collator.compare(a.title, b.title);
  const listening = new Map(listeningHistory().map(record => [record.key, record]));
  const listeningOrder = entry => {
    const record = listening.get(entry.key);
    return record?.complete ? 2 : record?.position > 0 ? 1 : 0;
  };
  const orders = new Map([
    ['title', ['Título (A–Z)', byTitle]],
    ['recent', ['Fecha (más recientes primero)', (a, b) => dateOrder(b, -Infinity) - dateOrder(a, -Infinity)]],
    ['old', ['Fecha (más antiguos primero)', (a, b) => dateOrder(a, Infinity) - dateOrder(b, Infinity)]],
    ['show', ['Programa (A–Z)', (a, b) => collator.compare(a.podcast, b.podcast) || byTitle(a, b)]],
    ['listening', ['Estado (pendientes primero)', (a, b) => listeningOrder(a) - listeningOrder(b)]],
  ]);
  const choices = [...orders.values()].map(([title, compare]) => button(title, run(() => {
    persist(next => next.playlists.find(item => item.id === listId).entries.sort(compare));
    render();
  })));
  choices.push(button('Invertir orden', run(() => {
    persist(next => next.playlists.find(item => item.id === listId).entries.reverse());
    render();
  })));
  return actionSheet('Ordenar episodios', choices);
}

async function refreshWatchStatus() {
  try {
    ui.watch = await watchStatus(sync.status().code);
  } catch (error) {
    ui.watch = null;
    throw error;
  } finally {
    if (ui.view === 'watch') render();
  }
}

function watchStatusText() {
  const status = ui.watch;
  if (!status || !status.total) return 'Todavía no hay episodios enviados.';
  const names = status.lists.map(list => list.name).join(', ');
  const date = status.lastSyncAt && new Intl.DateTimeFormat('es-ES', { dateStyle: 'short', timeStyle: 'short' }).format(new Date(status.lastSyncAt));
  return `${status.total} episodios · ${names}. ${date ? `Descarga confirmada el ${date}.` : 'Pendiente de sincronizar en el reloj.'}`;
}

function watchView() {
  const card = element('section', undefined, 'surface stack');
  if (!ui.watch && !linkedWatch()) {
    card.append(element('p', sync.status().code
      ? 'Usa la misma biblioteca compartida en todos tus dispositivos. Si el reloj ya está vinculado a esa biblioteca, actualiza el estado. Si no, genera un código en el reloj e introdúcelo aquí.'
      : 'Para usar el mismo reloj desde varios dispositivos, vincula primero la misma biblioteca compartida en Configuración. Después genera un código en el reloj e introdúcelo aquí.', 'muted'));
    if (sync.status().code) card.append(button('Actualizar estado', run(refreshWatchStatus)));
    card.append(button('Introducir código', () => openDialog('Vincular Garmin', [input('code', 'Código del reloj', {
      required: true, maxLength: 16, spellcheck: false, autocomplete: 'off', placeholder: 'ABCDE FGHIJ',
    })], async data => {
      await linkWatch(String(data.get('code')), sync.status().code);
      await refreshWatchStatus();
      notice('Reloj vinculado. Abre Correr para enviarla al reloj.');
    }, 'Vincular')));
    return [card];
  }
  const status = element('p', watchStatusText(), 'muted');
  const controls = element('div', undefined, 'tools');
  controls.append(button('Actualizar estado', run(refreshWatchStatus)), button('Desvincular', () => {
    openDialog('Desvincular Garmin', [element('p', 'El reloj dejará de estar vinculado a esta biblioteca y a todos sus dispositivos.')], async () => {
      await unlinkWatch(sync.status().code);
      ui.watch = null;
      render();
      notice('Reloj desvinculado.');
    }, 'Desvincular');
  }, 'danger'));
  card.append(element('h2', 'Reloj vinculado'), status, element('p', 'Para enviar episodios, abre la playlist Correr y pulsa Sincronizar con el reloj.', 'muted'), controls);
  return [card];
}

const playlistMarquee = new ResizeObserver(items => {
  for (const { target } of items) {
    const overflow = Math.ceil(target.firstElementChild.getBoundingClientRect().width - target.clientWidth);
    target.classList.toggle('has-overflow', overflow > 1);
    if (overflow > 1) {
      target.style.setProperty('--marquee-shift', `${-overflow}px`);
      target.style.setProperty('--marquee-time', `${Math.max(4, overflow / 18 + 3)}s`);
    }
  }
});

function render() {
  const list = library.playlists.find(item => item.id === ui.selected);
  const preview = ui.preview;
  const podcast = preview?.podcast || preview?.summary || library.podcasts.find(item => item.feed === ui.selected);
  const detail = ui.episodeDetails;
  const sections = {
    news: detail ? [detail.title, episodePresentation(detail).podcast, () => episodeDetailView(detail, [detail])]
      : ['Novedades', '', newsView, 'Actualizar', run(() => refreshNews(true))],
    library: ['Biblioteca', '', collection],
    playlists: ['Mis playlists', '', () => [playlists()], 'Nueva playlist', () => playlistDialog()],
    podcast: podcast && [podcast.title, podcast.author || `${podcast.episodes?.length || 0} episodios`, () => podcastView(podcast)],
    preview: preview && [podcast.title, podcast.author || '', () => searchPreviewView(preview)],
    playlist: list && (detail ? [detail.title, episodePresentation(detail).podcast, () => episodeDetailView(detail, list.entries, list.id)]
      : [list.name, playlistSummary(list), () => listView(list)]),
    watch: ['Garmin', 'Prepara lo que vas a escuchar sin el móvil.', watchView],
    downloads: ['Descargas', '', downloadsView],
    history: ['Historial', '', listeningView],
    stats: ['Estadísticas', '', listeningView],
    settings: ['Configuración', '', settingsView],
  };
  const [title, subtitle, contents, action, callback] = sections[ui.view] || sections.library;
  const cover = $('heading-cover');
  cover.hidden = !['podcast', 'preview'].includes(ui.view) || !podcast;
  const sectionBack = $('section-back');
  const backLabel = ui.view === 'watch' || listeningDetail() ? 'Volver a Configuración' : 'Volver a Biblioteca';
  sectionBack.hidden = cover.hidden && ui.view !== 'watch' && !listeningDetail();
  sectionBack.setAttribute('aria-label', backLabel);
  sectionBack.title = backLabel;
  cover.replaceChildren();
  if (!cover.hidden) {
    const url = artworkUrl(podcast.artwork);
    cover.textContent = podcast.title[0]?.toUpperCase() || '';
    cover.setAttribute('aria-hidden', 'true');
    if (url) {
      const image = element('img');
      image.alt = '';
      image.referrerPolicy = 'no-referrer';
      image.onerror = () => image.remove();
      image.src = url;
      cover.append(image);
    }
  }
  $('title').textContent = title;
  $('subtitle').textContent = subtitle;
  $('subtitle').hidden = !subtitle;
  $('primary').hidden = !action;
  $('primary').textContent = action || '';
  $('primary').classList.toggle('refresh-icon', ui.view === 'news');
  $('primary').classList.toggle('is-refreshing', ui.view === 'news' && refreshingNews);
  $('primary').setAttribute('aria-busy', String(ui.view === 'news' && refreshingNews));
  $('primary').setAttribute('aria-label', action || '');
  $('primary').title = action || '';
  if (action) {
    const glyph = ui.view === 'playlists' ? '+' : '↻';
    $('primary').dataset.glyph = glyph;
    $('primary').classList.add('compact-action');
    addIcon($('primary'), glyph);
  }
  $('primary').disabled = ui.view === 'news' && (refreshingNews || !library.podcasts.length);
  $('primary').onclick = callback || null;
  if (detail && document.body.dataset.screen !== 'detail') $('main').scrollTop = 0;
  document.body.dataset.screen = detail ? 'detail' : ui.view;
  $('content').className = ui.view === 'settings' ? 'stack settings-view' : 'stack';
  playlistMarquee.disconnect();
  $('content').replaceChildren(...contents());
  for (const text of $('content').querySelectorAll('.playlist-marquee')) playlistMarquee.observe(text);
  const heading = document.querySelector('.heading');
  $('episode-back').hidden = !detail;
  $('episode-back').setAttribute('aria-label', ui.view === 'news' ? 'Volver a Novedades' : 'Volver a la playlist');
  heading.classList.toggle('detail-heading', Boolean(detail));
  heading.classList.toggle('playlist-heading', ui.view === 'playlist' && !detail);
  const headingControls = '.playlist-controls, .library-tools';
  heading.querySelector(headingControls)?.remove();
  heading.querySelector('.playlist-tabs')?.remove();
  const controls = $('content').querySelector(headingControls);
  if (controls) heading.append(controls);
  const tabs = $('content').querySelector('.playlist-tabs');
  if (tabs) {
    heading.prepend(tabs);
    const active = tabs.querySelector('[aria-current=true]');
    tabs.scrollLeft = Math.max(0, active.getBoundingClientRect().right - tabs.getBoundingClientRect().right);
  }
  updatePlaylistPlayback();
  window.PodcastNavigation?.setDetailOpen(Boolean(detail || !cover.hidden || listeningDetail()));
  const nav = { podcast: 'library', preview: 'library', playlist: 'playlists', watch: 'settings', history: 'settings', stats: 'settings' }[ui.view] || ui.view;
  document.querySelectorAll('[data-view]').forEach(control => {
    if (control.dataset.view === nav) control.setAttribute('aria-current', 'page');
    else control.removeAttribute('aria-current');
  });
}

function exportLibrary() {
  const snapshot = librarySnapshot(library, listeningHistory());
  const data = JSON.stringify({ ...snapshot, podcasts: library.podcasts }, null, 2);
  if (window.PodcastFiles) {
    window.PodcastFiles.exportLibrary(data);
    return;
  }
  const url = URL.createObjectURL(new Blob([data], { type: 'application/json' }));
  const link = element('a');
  link.href = url;
  link.download = 'biblioteca-podcast.json';
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

const receiveLocalAudio = run(() => {
  const raw = window.PodcastFiles?.pendingAudio?.();
  if (!raw) return;
  const { listId, entries, skipped = 0, ...legacyEntry } = JSON.parse(raw);
  try {
    const list = library.playlists.find(item => item.id === listId);
    if (!list) throw new Error('La playlist ya no está disponible.');
    const incoming = (entries || [legacyEntry]).filter(isLocalAudio);
    if (!incoming.length) {
      render();
      return notice(skipped ? 'No se pudo acceder al audio seleccionado.' : 'La carpeta no contiene archivos de audio.', Boolean(skipped));
    }
    const known = new Set(list.entries.map(item => item.key));
    const unique = [...new Map(incoming.filter(item => !known.has(item.key)).map(item => [item.key, item])).values()];
    if (!unique.length) {
      render();
      return notice('Los archivos seleccionados ya están en esta playlist.');
    }
    const available = Math.max(0, 500 - list.entries.length);
    if (!available) throw new Error('La lista admite hasta 500 episodios.');
    const added = unique.slice(0, available);
    persist(next => next.playlists.find(item => item.id === listId).entries.push(...added));
    render();
    const notAdded = skipped + unique.length - added.length;
    notice(`${added.length === 1 ? '1 archivo añadido' : `${added.length} archivos añadidos`} a la playlist.${notAdded ? ` No se pudieron añadir ${notAdded} archivos por falta de acceso o espacio en la lista.` : ''}`);
  } finally { window.PodcastFiles.acknowledgeAudio(raw); }
});
window.addEventListener('podcast-local-audio', receiveLocalAudio);

function syncStatus(state) {
  if (state.running) return 'Sincronizando…';
  if (state.message) return state.message;
  if (!state.at) return 'Todavía no se ha sincronizado.';
  return `Última sincronización: ${new Intl.DateTimeFormat('es-ES', { dateStyle: 'short', timeStyle: 'short' }).format(new Date(state.at))}.`;
}

function libraryBackup() {
  const file = input('file', 'Archivo JSON', { type: 'file', accept: 'application/json,.json', required: true });
  const effect = sync.status().code ? ' La próxima sincronización enviará esos cambios a la biblioteca compartida.' : '';
  openDialog('Importar o exportar JSON', [element('p', `El JSON incluye suscripciones, playlists e historial. Importar sustituye las suscripciones y playlists de este dispositivo.${effect}`), button('Exportar biblioteca', exportLibrary), file], async data => {
    const selected = data.get('file');
    if (selected.size > 8_000_000) throw new Error('Ese archivo es demasiado grande.');
    const backup = JSON.parse(await selected.text());
    const imported = validateLibrary(backup);
    const records = Array.isArray(backup.history) ? backup.history.slice(0, 250).flatMap(item => {
      if (typeof item?.id !== 'string' || typeof item.key !== 'string' || typeof item.title !== 'string' ||
          !Number.isSafeInteger(item.updatedAt) || !Number.isFinite(item.position) || item.position < 0 || typeof item.complete !== 'boolean') return [];
      try { return [{ ...item, audio: httpUrl(item.audio) }]; } catch { return []; }
    }) : null;
    imported.playlists = pruneFinished(imported.playlists, records ?? listeningHistory());
    saveLibrary(imported);
    try { if (records) replaceListeningHistory(records); }
    catch (error) { saveLibrary(library); throw error; }
    library = imported;
    changeView('library');
    notice('Biblioteca importada.');
    sync.schedule();
  }, 'Importar biblioteca');
}

function importPodcastAddict() {
  const file = input('file', 'Archivo OPML o M3U', { type: 'file', accept: '.opml,.xml,.m3u,.m3u8', required: true });
  openDialog('Importar de Podcast Addict', [
    element('p', 'El OPML añade suscripciones. Un M3U crea una playlist con los episodios que incluyen una dirección de audio. Puedes importar varias listas una por una.'),
    file,
    input('name', 'Nombre de la playlist (opcional)', { maxLength: 80 }),
  ], async data => {
    const selected = data.get('file');
    if (selected.size > 4_000_000) throw new Error('Ese archivo es demasiado grande.');
    const source = await selected.text();
    if (/\.m3u8?$/i.test(selected.name) || /^\s*#EXTM3U/i.test(source)) {
      const episodes = library.podcasts.flatMap(podcast => podcast.episodes.map(episode => feedEpisode(podcast, episode)));
      const known = new Map([...library.playlists.flatMap(list => list.entries), ...episodes].map(episode => [episode.audio, episode]));
      const { entries, skipped } = readM3u(source, known);
      if (!entries.length) throw new Error('La playlist no incluye direcciones de audio HTTP o HTTPS. Si contiene archivos locales, usa el selector de audio de Android.');
      const list = persist(next => {
        const item = newPlaylist(next, String(data.get('name')).trim() || selected.name.replace(/\.m3u8?$/i, '').slice(0, 80) || 'Podcast Addict');
        item.entries = entries.slice(0, 500);
        return item;
      });
      changeView('playlist', list.id);
      const omitted = skipped + entries.length - list.entries.length;
      notice(`${list.entries.length} episodios importados.${omitted ? ` Entradas omitidas: ${omitted}.` : ''}`);
      return;
    }
    const { entries, skipped } = readOpml(source);
    if (!entries.length) throw new Error('El OPML no contiene suscripciones válidas.');
    const followed = new Set(library.podcasts.map(item => item.feed));
    const fresh = entries.filter(item => !followed.has(item.feed));
    const added = fresh.slice(0, Math.max(0, 150 - library.podcasts.length));
    if (added.length) persist(next => next.podcasts.push(...added));
    changeView('library');
    const omitted = skipped + fresh.length - added.length;
    notice(`${added.length} suscripciones añadidas. ${entries.length - fresh.length} ya estaban en tu biblioteca.${omitted ? ` Entradas omitidas: ${omitted}.` : ''}`);
  }, 'Importar');
}

function playlistSetting(label, id, onChange) {
  const field = element('label', label);
  const select = element('select');
  for (const list of library.playlists) {
    const option = element('option', list.name);
    option.value = list.id;
    select.append(option);
  }
  select.value = preferredPlaylist(id)?.id || '';
  select.addEventListener('change', run(() => {
    const previous = preferredPlaylist(id)?.id || '';
    try {
      onChange(select.value);
      id = select.value;
    } catch (error) {
      select.value = previous;
      throw error;
    }
  }));
  field.append(select);
  return field;
}

function smartPanel(podcast) {
  const panel = element('details', undefined, 'surface smart-panel');
  const summary = element('summary');
  const destination = element('label', 'Playlist de destino');
  const select = element('select');
  select.add(new Option('No descargar', ''));
  for (const list of library.playlists) select.add(new Option(list.name, list.id));
  const wifi = element('input');
  wifi.type = 'checkbox';
  const network = element('label', undefined, 'news-schedule-toggle');
  network.append(wifi, 'Solo por Wi-Fi');
  function refresh() {
    const settings = smartSettings();
    const rule = settings.rules[podcast.feed];
    if (rule && !Array.from(select.options).some(option => option.value === rule.list)) {
      select.add(new Option('Playlist eliminada', rule.list));
    }
    select.value = rule?.list || '';
    wifi.checked = rule?.wifiOnly ?? settings.wifiOnly;
    network.hidden = !rule;
    summary.textContent = 'Descarga automática · ' + (rule ? select.selectedOptions[0].textContent : 'No');
  }
  select.onchange = wifi.onchange = run(() => {
    const settings = smartSettings();
    const since = settings.rules[podcast.feed]?.since ?? Date.now();
    if (select.value) settings.rules[podcast.feed] = { list: select.value, since, wifiOnly: wifi.checked };
    else delete settings.rules[podcast.feed];
    try { localStorage.setItem(smartKey, JSON.stringify(settings)); }
    finally { refresh(); }
  });
  destination.append(select);
  panel.append(summary, destination, network, element('p', 'Se descargarán los próximos episodios al actualizar Novedades. Para hacerlo con la app cerrada, activa Actualizar a diario en Configuración.', 'muted'));
  refresh();
  return panel;
}

function playbackLab(bridge) {
  const panel = element('section', undefined, 'surface stack');
  const label = element('label', 'Motor para el próximo episodio');
  const select = element('select');
  select.add(new Option('Media3 · ExoPlayer', 'exo'));
  select.add(new Option('Android · MediaPlayer', 'platform'));
  select.value = bridge.useExo() ? 'exo' : 'platform';
  select.onchange = () => bridge.chooseExo(select.value === 'exo');
  label.append(select);
  const results = element('div', undefined, 'stack');
  const modes = { stream: 'En línea', preload: 'Con precarga', local: 'Local' };
  const engine = exo => exo ? 'ExoPlayer' : 'MediaPlayer';
  function refresh() {
    const trials = JSON.parse(bridge.trials());
    const last = trials[trials.length - 1];
    results.replaceChildren();
    if (!last) {
      results.append(element('p', 'Aún no hay mediciones. Abre un episodio para empezar.', 'muted'));
      return;
    }
    results.append(element('strong', 'Último arranque · ' + engine(last.exo) + ' · ' + modes[last.mode] + ' · ' + (last.ms < 0 ? 'Fallo' : last.ms + ' ms') + (last.retry ? ' (reintento)' : '')));
    for (const [mode, title] of Object.entries(modes)) {
      const group = trials.filter(t => t.mode === mode);
      if (!group.length) continue;
      const lines = element('div');
      lines.append(element('strong', title + ' · Mediana'));
      for (const exo of [true, false]) {
        const attempts = group.filter(t => t.exo === exo);
        const samples = attempts.filter(t => t.ms >= 0).sort((a, b) => a.ms - b.ms);
        const n = samples.length;
        const mid = Math.floor(n / 2);
        const value = n && Math.round((samples[mid].ms + samples[n - 1 - mid].ms) / 2);
        const retries = attempts.filter(t => t.retry).length;
        const failures = attempts.length - n;
        lines.append(element('p', engine(exo) + ' · ' + (n ? value + ' ms (' + n + ')' : 'Sin datos')
          + (failures ? ' · Fallos: ' + failures : '')
          + (retries ? ' · Reintentos: ' + retries : ''), 'muted'));
      }
      results.append(lines);
    }
  }
  const actions = element('div', undefined, 'tools');
  actions.append(button('Actualizar resultados', refresh), button('Borrar mediciones', () => {
    bridge.clearTrials();
    refresh();
  }));
  panel.append(element('h2', 'Total Podcast Lab'), label,
    element('p', 'El episodio actual conserva su motor. Alterna los dos motores con los mismos capítulos y la misma conexión.', 'muted'),
    results, element('p', 'Tiempo hasta que avanza el contador de audio. Menos es mejor. Entre paréntesis se indica el número de arranques. Los fallos se cuentan aparte. Se guardan los últimos 60 resultados solo en este dispositivo.', 'muted'), actions);
  refresh();
  return panel;
}

function settingsTheme() {
  const panel = element('div', undefined, 'theme-picker');
  panel.append(element('strong', 'Tema'));
  const options = element('div');
  options.setAttribute('role', 'group');
  options.setAttribute('aria-label', 'Tema de la aplicación');
  for (const [theme, label, glyph] of [['light', 'Claro', '☀'], ['dark', 'Oscuro', '☾']]) {
    const choice = button(label, () => {
      if (theme === document.documentElement.dataset.theme) return;
      localStorage.setItem('podcast-theme', theme);
      document.documentElement.dataset.theme = theme;
      window.PodcastWidgets?.setTheme?.(theme);
      for (const item of options.children) item.setAttribute('aria-pressed', String(item === choice));
    }, 'theme-choice');
    choice.setAttribute('aria-pressed', String(theme === document.documentElement.dataset.theme));
    addIcon(choice, glyph);
    options.append(choice);
  }
  panel.append(options);
  return panel;
}

function preferencesGroup(title, ...rows) {
  const group = element('section', undefined, 'preferences-group');
  const content = element('div', undefined, 'preferences-list');
  content.append(...rows);
  group.append(element('h2', title), content);
  return group;
}

function preferencesLink(title, glyph, action) {
  const link = button(title, action, 'preference');
  addIcon(link, glyph);
  return link;
}

function preferencesDetail(title, glyph, ...children) {
  const detail = element('details');
  const summary = element('summary', title, 'preference');
  addIcon(summary, glyph);
  const fields = element('div', undefined, 'preference-fields stack');
  fields.append(...children);
  detail.append(summary, fields);
  return detail;
}

function settingsView() {
  const state = sync.status();
  const controls = element('div', undefined, 'tools');
  const intro = element('p', state.code ? 'Las suscripciones, las playlists y el progreso se sincronizan con los dispositivos vinculados. Las descargas se quedan en cada móvil.' : 'Vincula Android y la web para compartir las suscripciones, las playlists y el progreso de escucha.');
  const status = element('p', state.code ? syncStatus(state) : '', 'muted');
  status.id = 'library-sync-status';
  if (state.code) {
    controls.append(button('Sincronizar ahora', async () => { try { await sync.sync(); } catch { /* The status already describes the issue. */ } }));
    controls.append(button('Ver código privado', () => {
      const code = input('libraryCode', 'Código privado', { readOnly: true, value: displayCode(state.code), spellcheck: false });
      const explanation = element('p', 'En el otro dispositivo, abre Biblioteca local y elige Usar un código. Quien tenga este código puede acceder y editar esta biblioteca.');
      const feedback = element('p', '', 'muted');
      const copy = button('Copiar código', async () => {
        try { await navigator.clipboard.writeText(state.code); feedback.textContent = 'Código copiado.'; }
        catch { const control = code.querySelector('input'); control.focus(); control.select(); feedback.textContent = 'Copia el código del campo seleccionado.'; }
      });
      openDialog('Vincular otro dispositivo', [explanation, code, copy, feedback]);
    }));
    controls.append(button('Desvincular este dispositivo', () => openDialog('Desvincular este dispositivo', [element('p', 'Conservarás la biblioteca local y los archivos descargados.')], async () => {
      await sync.unlink();
      notice('Dispositivo desvinculado.');
    }, 'Desvincular')));
    controls.append(button('Eliminar biblioteca compartida', () => openDialog('Eliminar biblioteca compartida', [element('p', 'Se borrará la copia compartida y el código dejará de funcionar. Los dispositivos conservarán sus bibliotecas locales.')], async () => {
      await sync.unlink(true);
      notice('Biblioteca compartida eliminada.');
    }, 'Eliminar copia compartida'), 'danger'));
  } else {
    controls.append(button('Crear biblioteca compartida', () => openDialog('Crear biblioteca compartida', [element('p', 'Se enviarán al servicio de sincronización tus suscripciones, playlists e historial de este dispositivo. Podrás vincular otro dispositivo con un código privado.')], async () => {
      await sync.create();
      notice('Biblioteca compartida creada. Vuelve a abrir el menú para ver tu código privado.');
    }, 'Crear')));
    controls.append(button('Usar un código', () => openDialog('Usar un código privado', [element('p', 'Las suscripciones y playlists de los dos dispositivos se combinarán.'), input('code', 'Código privado', { required: true, maxLength: 40, spellcheck: false, autocomplete: 'off' })], async data => {
      await sync.join(String(data.get('code')));
      notice('Dispositivo vinculado.');
    }, 'Vincular')));
  }
  const importControls = element('div', undefined, 'tools');
  importControls.append(button('Importar o exportar JSON', libraryBackup), button('Importar de Podcast Addict', importPodcastAddict));
  const sections = [settingsTheme()];
  if (typeof window.PodcastPlayback?.statistics === 'function') {
    const activity = element('div', undefined, 'activity-links');
    activity.append(preferencesLink('Historial', '◷', () => changeView('history')),
      preferencesLink('Estadísticas', 'stats', () => changeView('stats')));
    sections.push(activity);
  }
  const preferences = [];
  if (typeof window.PodcastNews?.save === 'function') {
    const bridge = window.PodcastNews;
    const timeLabel = label => String(label).padStart(2, '0');
    const minutes = bridge.minutes();
    const enabled = element('input');
    enabled.type = 'checkbox';
    enabled.checked = bridge.enabled();
    const toggle = element('label', undefined, 'news-schedule-toggle');
    toggle.append(enabled, 'Actualizar a diario');
    const time = input('news-time', 'Hora', { type: 'time', required: true, value: `${timeLabel(Math.floor(minutes / 60))}:${timeLabel(minutes % 60)}` });
    const hour = time.querySelector('input');

    const save = button('Guardar', run(() => {
      if (!hour.reportValidity()) return;
      const [hours, mins] = hour.value.split(':').map(Number);
      if (!bridge.save(enabled.checked, hours * 60 + mins)) throw new Error('Android no pudo programar las novedades.');
      render();
      notice(enabled.checked ? 'Actualización automática guardada.' : 'Actualización automática desactivada.');
    }));
    const settings = preferencesDetail('Novedades', '↻', toggle, time, save);
    const schedule = element('small', enabled.checked ? hour.value : 'Manual');
    settings.querySelector('summary').append(schedule);
    if (enabled.checked && !bridge.notificationsAllowed()) settings.append(element('p', 'Permite las notificaciones de Total Podcast en Android para recibir el aviso.', 'muted'));
    preferences.push(settings);
  }
  if (typeof window.PodcastWidgets?.selectPlaylist === 'function') {
    const widget = playlistSetting('Playlist del widget', window.PodcastWidgets.selectedPlaylist(), id => {
      if (!window.PodcastWidgets.selectPlaylist(id)) throw new Error('No se pudo actualizar la playlist del widget.');
    });
    addIcon(widget, 'widgets');
    preferences.push(widget);
  }
  if (downloadsAvailable) {
    const downloads = playlistSetting('Añadir descargas a', localStorage.getItem(downloadPlaylistKey),
      id => localStorage.setItem(downloadPlaylistKey, id));
    addIcon(downloads, '⤓');
    preferences.push(downloads);
  }
  if (preferences.length) sections.push(preferencesGroup('Preferencias', ...preferences));
  const devices = [];
  if (typeof window.PodcastBluetooth?.open === 'function') {
    devices.push(preferencesLink('Reproducción por Bluetooth', 'bluetooth', () => window.PodcastBluetooth.open()));
  }
  devices.push(preferencesLink('Reloj Garmin', '◉', () => changeView('watch')));
  sections.push(preferencesGroup('Dispositivos', ...devices));
  sections.push(preferencesGroup('Biblioteca',
    preferencesDetail('Sincronización', '⇄', intro, status, controls),
    preferencesDetail('Importar y exportar', '▱', importControls)));
  if (typeof window.PodcastPlayback?.trials === 'function') sections.push(playbackLab(window.PodcastPlayback));
  return sections;
}

$('connection').onclick = () => changeView('settings');
let newsTouch = null;
window.addEventListener('touchstart', event => {
  if (ui.view === 'news' && window.scrollY === 0 && $('main').scrollTop === 0 && event.touches.length === 1) newsTouch = event.touches[0].clientY;
}, { passive: true });
window.addEventListener('touchend', event => {
  if (newsTouch !== null && ui.view === 'news' && window.scrollY === 0 && $('main').scrollTop === 0 &&
      event.changedTouches[0].clientY - newsTouch > 90) {
    void refreshNews(true).catch(error => notice(message(error, 'No se pudieron consultar las novedades.'), true));
  }
  newsTouch = null;
}, { passive: true });
document.querySelectorAll('nav [data-glyph], #player [data-glyph]:not(#native-player-toggle)').forEach(control => {
  if (!control.hasAttribute('aria-label')) control.setAttribute('aria-label', control.textContent.trim());
  control.title = control.getAttribute('aria-label');
  addIcon(control, control.dataset.glyph);
});
$('episode-back').onclick = () => history.back();
addIcon($('episode-back'), '←');
$('section-back').onclick = () => changeView(ui.view === 'watch' || listeningDetail() ? 'settings' : 'library');
addIcon($('section-back'), '←');
if (window.PodcastPlayback?.load) {
  $('native-transport').prepend($('player-back'));
  const transport = $('native-transport');
  transport.prepend($('player-speed-open'));
  transport.append($('player-forward'), $('player-queue'));
  $('player-brand').append($('player-floating'));
  $('player-queue').onclick = () => window.PodcastNavigation.showQueue();
  $('player-queue').hidden = !window.PodcastNavigation?.showQueue;
  for (const id of ['player-back', 'player-forward']) {
    $(id).innerHTML = '<svg class="control-icon" aria-hidden="true" viewBox="0 0 24 24"><path d="M3.5 11.5A8.5 8.5 0 1 1 6 18M3.5 5.5v6h6"/></svg>';
  }
  document.querySelector('.player-track').append($('player-clock'));
}
function showNextEpisode(episode) {
  const button = $('player-next');
  button.hidden = !episode || !window.PodcastPlayback.playNext;
  if (button.hidden) return;
  const next = episodePresentation(episode);
  const duration = episodeDuration(next);
  button.querySelector('small').textContent = 'A continuación' + (duration ? ' · ' + durationLabel(duration) : '');
  button.querySelector('b').textContent = next.title;
  const image = button.querySelector('img');
  const src = artworkUrl(next.artwork) || artworkUrl(next.showArtwork);
  image.hidden = !src;
  image.onerror = () => { image.hidden = true; };
  if (src) image.src = src;
  else image.removeAttribute('src');
  button.onclick = () => window.PodcastPlayback.playNext(next.key);
}

function setupPlayerPages() {
  const desktop = matchMedia('(min-width:960px)');
  desktop.addEventListener('change', () => { if (!nativePlayback && desktop.matches) void populate(); });
  const slides = $('player-slides');
  const description = $('player-description');
  const dots = [...$('player-dots').children];
  let episode, page = 0, loading, drag;

  async function populate() {
    if (!episode || loading === episode) return;
    const target = episode;
    loading = target;
    const match = matchingEpisode(target, library.podcasts);
    const cached = library.playlists.find(l => l.entries.some(e => e.key === target.key && e.description))
      ?.entries.find(e => e.key === target.key && e.description);
    let show = match?.podcast || durationFeed(target);
    const feed = show?.feed || episodeFeed(target);
    let text = showDescription(target.description || match?.episode.description || cached?.description);
    if (!text && /^https?:/.test(feed || '')) {
      description.textContent = 'Buscando la descripción…';
      try {
        show = await loadPodcast(show || { feed });
        if (episode !== target) return;
        const entry = show.episodes.find(e => e.id === target.id || e.audio === target.audio);
        text = showDescription(entry?.description);
      } catch {
        if (episode !== target) return;
        loading = null;
        if (!show?.description) {
          description.textContent = 'No se pudo consultar la descripción. Vuelve a tocar el segundo punto para reintentar.';
          return;
        }
      }
    }
    description.textContent = text || showDescription(show?.description) || 'No hay descripción disponible.';
  }

  function indicate(index) {
    page = index;
    dots.forEach((dot,i) => dot.setAttribute('aria-pressed',String(i === page)));
    if (page) void populate();
  }
  function go(index, instant = false) {
    slides.scrollTo({ left: index * slides.clientWidth, behavior: instant || matchMedia('(prefers-reduced-motion: reduce)').matches ? 'instant' : 'smooth' });
    indicate(index);
  }
  dots.forEach((dot,i) => { dot.onclick = () => go(i); });
  slides.addEventListener('scroll', () => {
    if (!slides.clientWidth) return;
    const index = Number(slides.scrollLeft >= slides.clientWidth / 2);
    if (index !== page) indicate(index);
  }, { passive: true });
  $('player-pages').addEventListener('keydown', event => {
    if (!['ArrowLeft','ArrowRight'].includes(event.key)) return;
    event.preventDefault();
    go(Number(event.key === 'ArrowRight'));
  });
  // Touch uses native horizontal snapping. Mouse dragging keeps the same direction.
  slides.addEventListener('pointerdown', event => {
    if (event.pointerType !== 'mouse' || event.button || !$('player').classList.contains('expanded')) return;
    drag = { x:event.clientX, y:event.clientY, id:event.pointerId };
    slides.setPointerCapture(event.pointerId);
  });
  slides.addEventListener('pointerup', event => {
    if (drag?.id !== event.pointerId) return;
    const dx = event.clientX - drag.x;
    if (Math.abs(dx) > Math.max(30, Math.abs(event.clientY - drag.y))) go(Number(dx < 0));
    drag = null;
  });
  slides.addEventListener('pointercancel', () => { drag = null; });
  new MutationObserver(() => {
    if (!$('player').classList.contains('expanded')) indicate(0);
    else go(0, true);
  }).observe($('player'), { attributes: true, attributeFilter: ['class'] });
  document.addEventListener('podcast-player-episode', event => {
    const changed = episode?.key !== event.detail.key;
    episode = event.detail;
    if (changed) {
      description.textContent = '';
      description.scrollTop = 0;
      loading = null;
      go(0, true);
    }
    if (page || (!nativePlayback && desktop.matches)) void populate();
  });
}

const speedInput = $('player-speed');
speedInput.addEventListener('ratechange', displaySpeed);
const speedDialog = $('player-speed-dialog');
{
  const close = speedDialog.querySelector('form button');
  close.setAttribute('aria-label', 'Cerrar');
  close.textContent = '×';
}
function displaySpeed() {
  const rate = playbackSpeed(speedInput.value);
  const text = rate.toFixed(1).replace('.', ',') + '×';
  $('player-speed-open').textContent = text;
  $('player-speed-open').setAttribute('aria-label', 'Velocidad de reproducción: ' + text);
  $('player-speed-value').textContent = text;
  $('player-speed-down').disabled = rate <= 0.5;
  $('player-speed-up').disabled = rate >= 2;
}
function stepSpeed(step) {
  speedInput.value = String(playbackSpeed(Number(speedInput.value) + step / 10));
  speedInput.dispatchEvent(new Event('change'));
  displaySpeed();
}
$('player-speed-open').onclick = () => { displaySpeed(); speedDialog.showModal(); };
$('player-speed-down').onclick = () => stepSpeed(-1);
$('player-speed-up').onclick = () => stepSpeed(1);
displaySpeed();
const playerPanel = $('player');
const playerHandle = $('player-handle');
window.podcastOpenPlayer = () => {
  if (document.hidden) {
    document.addEventListener('visibilitychange', window.podcastOpenPlayer, { once: true });
    return;
  }
  player.refresh?.();
  if (playerPanel.hidden) return;
  for (const dialog of document.querySelectorAll('dialog[open]')) dialog.close();
  expandPlayer(true);
};
if (typeof window.PodcastNavigation?.miniPlayer === 'function') {
  $('player-floating').hidden = false;
  $('player-floating').onclick = () => window.PodcastNavigation.miniPlayer();
}
const reducePlayerMotion = matchMedia('(prefers-reduced-motion: reduce)');
let playerAnimation;
let playerGesture;
let suppressHandleClickUntil = 0;
const playerOffset = offset => `translateY(${offset}px)`;

function showPlayerLayout(expanded, focus) {
  playerPanel.classList.toggle('expanded', expanded);
  document.body.classList.toggle('player-expanded', expanded);
  document.querySelectorAll('body > .top, body > .shell').forEach(region => { region.inert = expanded; });
  $('player-expand').hidden = expanded;
  $('player-expand').setAttribute('aria-expanded', String(expanded));
  const label = expanded ? 'Minimizar reproductor' : 'Ampliar reproductor';
  playerHandle.setAttribute('aria-label', label);
  playerHandle.setAttribute('aria-expanded', String(expanded));
  playerHandle.title = label;
  if (focus && !playerPanel.hidden) {
    const target = !expanded && $('dock-open').getClientRects().length ? $('dock-open') : playerHandle;
    target.focus({ preventScroll: true });
  }
}

function expandPlayer(expanded, focus = true, offset = 0) {
  if (expanded && playerPanel.hidden) return;
  playerAnimation?.cancel();
  if (!focus || reducePlayerMotion.matches || typeof playerPanel.animate !== 'function') {
    showPlayerLayout(expanded, focus);
    return;
  }
  if (expanded === playerPanel.classList.contains('expanded')) return;
  const origin = expanded && $('dock-open').getClientRects().length ? $('dock-open') : playerPanel;
  const startingTop = origin.getBoundingClientRect().top;
  if (expanded) {
    showPlayerLayout(true, focus);
    const distance = startingTop - playerPanel.getBoundingClientRect().top;
    playerAnimation = playerPanel.animate(
      [{ transform: playerOffset(Math.max(0, distance + offset)) }, { transform: 'none' }],
      { duration: 280, easing: 'cubic-bezier(.22,.7,.25,1)' });
    return;
  }
  // Measure the compact layout without painting a frame or changing focus.
  playerPanel.classList.remove('expanded');
  const distance = playerPanel.getBoundingClientRect().top - startingTop;
  playerPanel.classList.add('expanded');
  const animation = playerPanel.animate(
    [{ transform: playerOffset(offset) }, { transform: playerOffset(distance) }],
    { duration: 240, easing: 'cubic-bezier(.4,0,.25,1)', fill: 'forwards' });
  playerAnimation = animation;
  animation.onfinish = () => {
    showPlayerLayout(false, focus);
    animation.cancel();
  };
}

$('player-expand').onclick = () => expandPlayer(true);
playerHandle.addEventListener('click', () => {
  if (performance.now() >= suppressHandleClickUntil) expandPlayer(!playerPanel.classList.contains('expanded'));
});

function startPlayerGesture(target, x, y, id, type) {
  if (!nativePlayback && matchMedia('(min-width:960px)').matches) return;
  if (!(target instanceof Element) || target.closest('#player-description')) return;
  const control = target.closest('button,input,select,textarea,a,audio');
  if (control && control !== playerHandle) return;
  const expanded = playerPanel.classList.contains('expanded');
  if (expanded && control !== playerHandle) {
    const bounds = playerPanel.getBoundingClientRect();
    const topZone = Math.min(380, bounds.height * .48);
    if (playerPanel.scrollTop > 0 || y > bounds.top + topZone) return;
  }
  playerGesture = { x, y, id, type, expanded, active: false, distance: 0, offset: 0 };
}

function movePlayerGesture(x, y) {
  const gesture = playerGesture;
  if (!gesture) return false;
  if (!gesture.active && Math.abs(x - gesture.x) > Math.max(6, Math.abs(y - gesture.y))) { playerGesture = null; return false; }
  const delta = (y - gesture.y) * (gesture.expanded ? 1 : -1);
  if (!gesture.active && (delta < 6 || delta < Math.abs(x - gesture.x))) return false;
  gesture.active = true;
  gesture.distance = Math.max(0, delta);
  gesture.offset = Math.min(120, gesture.distance * .62) * (gesture.expanded ? 1 : -1);
  if (!reducePlayerMotion.matches) playerPanel.style.transform = playerOffset(gesture.offset);
  return true;
}

function finishPlayerGesture(cancelled) {
  const gesture = playerGesture;
  playerGesture = null;
  if (!gesture?.active) return false;
  suppressHandleClickUntil = performance.now() + 300;
  playerPanel.style.transform = '';
  if (!cancelled && gesture.distance >= 40) expandPlayer(!gesture.expanded, true, gesture.offset);
  else if (!reducePlayerMotion.matches && typeof playerPanel.animate === 'function') {
    playerPanel.animate([{ transform: playerOffset(gesture.offset) }, { transform: 'none' }], { duration: 150, easing: 'ease-out' });
  }
  return true;
}

playerPanel.addEventListener('pointerdown', event => {
  if (event.pointerType !== 'touch' && event.button === 0) {
    startPlayerGesture(event.target, event.clientX, event.clientY, event.pointerId, 'pointer');
  }
});
playerPanel.addEventListener('pointermove', event => {
  if (playerGesture?.type === 'pointer' && playerGesture.id === event.pointerId && movePlayerGesture(event.clientX, event.clientY)) {
    playerPanel.setPointerCapture(event.pointerId);
  }
});
window.addEventListener('pointerup', event => {
  if (playerGesture?.type === 'pointer' && playerGesture.id === event.pointerId) finishPlayerGesture(false);
});
playerPanel.addEventListener('pointercancel', () => {
  if (playerGesture?.type === 'pointer') finishPlayerGesture(true);
});
playerPanel.addEventListener('touchstart', event => {
  if (event.touches.length !== 1) { finishPlayerGesture(true); return; }
  const touch = event.changedTouches[0];
  startPlayerGesture(event.target, touch.clientX, touch.clientY, touch.identifier, 'touch');
}, { passive: true });
playerPanel.addEventListener('touchmove', event => {
  const touch = event.touches[0];
  if (event.touches.length === 1 && playerGesture?.type === 'touch' && playerGesture.id === touch.identifier && event.cancelable &&
      movePlayerGesture(touch.clientX, touch.clientY)) event.preventDefault();
}, { passive: false });
playerPanel.addEventListener('touchend', event => {
  if (playerGesture?.type === 'touch' && finishPlayerGesture(false) && event.cancelable) event.preventDefault();
}, { passive: false });
playerPanel.addEventListener('touchcancel', () => {
  if (playerGesture?.type === 'touch') finishPlayerGesture(true);
});
playerPanel.addEventListener('keydown', event => {
  if (event.key === 'Escape' && playerPanel.classList.contains('expanded')) {
    event.preventDefault();
    expandPlayer(false);
  }
});
new MutationObserver(() => {
  if (playerPanel.hidden && playerPanel.classList.contains('expanded')) {
    expandPlayer(false, false);
    $('title').focus({ preventScroll: true });
  }
}).observe(playerPanel, { attributes: true, attributeFilter: ['hidden'] });
window.addEventListener('podcast-listening-change', event => sync.schedule(event.detail.immediate ? 0 : 10000));
$('connection').dataset.connected = sync.status().code ? 'true' : 'false';

document.querySelectorAll('[data-view]').forEach(control => control.onclick = () => changeView(control.dataset.view));
function setupPlayerDock() {
  if (!window.PodcastPlayback || !document.documentElement.classList.contains('android-app')) return;
  const dock = $('dock-player');
  const open = $('dock-open');
  const image = open.querySelector('img');
  const cover = $('player-cover');
  const toggle = $('native-player-toggle');
  const transport = $('dock-toggle');
  // The full player's controls remain the source of truth, including remote commands.
  function refreshDock() {
    dock.hidden = playerPanel.hidden;
    if (dock.hidden) return;
    open.setAttribute('aria-label', 'Ampliar reproductor · ' + $('player-title').textContent);
    if (!cover.hidden && cover.src && image.src !== cover.src) image.src = cover.src;
    image.hidden = cover.hidden || !cover.src || (image.complete && !image.naturalWidth);
    const playing = toggle.dataset.glyph === 'Ⅱ';
    transport.classList.toggle('playing', playing);
    transport.setAttribute('aria-label', playing ? 'Pausar' : 'Reproducir');
    transport.disabled = toggle.disabled;
  }
  image.onload = () => { image.hidden = cover.hidden; };
  image.onerror = () => { image.hidden = true; };
  const observer = new MutationObserver(refreshDock);
  observer.observe(playerPanel, { attributes: true, attributeFilter: ['hidden'] });
  observer.observe(cover, { attributes: true, attributeFilter: ['src', 'hidden'] });
  observer.observe(toggle, { attributes: true, attributeFilter: ['data-glyph', 'disabled'] });
  observer.observe($('player-title'), { childList: true });
  transport.onclick = () => toggle.click();
  open.onclick = () => expandPlayer(true);
  let start;
  dock.addEventListener('touchstart', event => {
    start = event.touches.length === 1 ? event.touches[0] : null;
  }, { passive: true });
  dock.addEventListener('touchend', event => {
    const end = event.changedTouches[0];
    if (start && start.clientY - end.clientY > Math.max(40, Math.abs(start.clientX - end.clientX))) {
      if (event.cancelable) event.preventDefault();
      expandPlayer(true);
    }
    start = null;
  }, { passive: false });
  refreshDock();
}
setupPlayerDock();

const navigation = document.querySelector('nav');
function measureNavigation() {
  document.body.style.setProperty('--actual-nav-height', `${navigation.getBoundingClientRect().height}px`);
}
new ResizeObserver(measureNavigation).observe(navigation);
measureNavigation();
document.addEventListener('pointerdown', event => {
  for (const menu of document.querySelectorAll('.episode-menu[open], .list-options[open]')) {
    if (!menu.contains(event.target)) menu.open = false;
  }
});
document.addEventListener('toggle', event => {
  if (!event.target.matches?.('.episode-menu, .list-options') || !event.target.open) return;
  for (const menu of document.querySelectorAll('.episode-menu[open], .list-options[open]')) {
    if (menu !== event.target) menu.open = false;
  }
}, true);
function setupFloatingPlayer(panel, audio) {
  const pip = window.documentPictureInPicture;
  if (!pip?.requestWindow || window.top !== window || location.hostname === 'podcast.local') return;
  const launch = $('player-floating');
  panel.querySelector('.player-toolbar').prepend(launch);
  launch.hidden = false;
  launch.setAttribute('aria-pressed', 'false');
  launch.onclick = run(async () => {
    if (pip.window) {
      pip.window.close();
      return;
    }
    let mini;
    try {
      mini = await pip.requestWindow({ width: 184, height: 48, disallowReturnToOpener: true });
    } catch {
      throw new Error('El navegador no ha podido abrir el minirreproductor flotante.');
    }
    if (panel.hidden) { mini.close(); return; }
    const doc = mini.document;
    try {
      const response = await fetch(new URL('./floating.css?v=2', import.meta.url));
      if (!response.ok) throw new Error();
      const css = await response.text();
      if (mini.closed || panel.hidden) { mini.close(); return; }
      const style = new mini.CSSStyleSheet();
      style.replaceSync(css);
      doc.adoptedStyleSheets = [style];
    } catch {
      mini.close();
      throw new Error('No se pudo cargar el diseño del minirreproductor.');
    }
    // Keep the only audio element in the main document and mirror its controls.
    doc.body.innerHTML = `
      <main>
        <button id="return" aria-label="Volver a Total Podcast">♫<img alt="" referrerpolicy="no-referrer" hidden></button>
        <button id="previous" aria-label="Retroceder 30 segundos"><svg viewBox="0 0 24 24"><path d="M12 5 3 12l9 7zM22 5l-9 7 9 7z"/></svg></button>
        <button id="toggle"><svg viewBox="0 0 24 24"><path/></svg></button>
        <button id="next" aria-label="Avanzar 30 segundos"></button>
      </main>`;
    const get = id => doc.getElementById(id);
    get('next').append(get('previous').firstElementChild.cloneNode(true));
    get('previous').onclick = () => $('player-back').click();
    get('next').onclick = () => $('player-forward').click();
    get('toggle').onclick = toggleAudio;
    get('return').onclick = () => window.focus();
    const art = doc.querySelector('img');
    const cover = $('player-cover');
    function details() {
      if (panel.hidden) { mini.close(); return; }
      doc.documentElement.dataset.theme = document.documentElement.dataset.theme;
      doc.title = $('player-title').textContent + ' · Total Podcast';
      get('return').title = doc.title;
      art.hidden = cover.hidden || !cover.src;
      if (!art.hidden && art.src !== cover.src) art.src = cover.src;
    }
    function sync() {
      get('toggle').setAttribute('aria-label', audio.paused ? 'Reproducir' : 'Pausar');
      get('toggle').querySelector('path').setAttribute('d', audio.paused ? 'M6 3v18l15-9z' : 'M6 4h3v16H6zM15 4h3v16h-3z');
    }
    const observer = new MutationObserver(details);
    observer.observe(panel, { attributes:true, attributeFilter:['hidden','data-episode-key'] });
    observer.observe(cover, { attributes:true, attributeFilter:['src','hidden'] });
    observer.observe(document.documentElement, { attributes:true, attributeFilter:['data-theme'] });
    const events = ['play','pause','emptied'];
    for (const event of events) audio.addEventListener(event, sync);
    mini.addEventListener('pagehide', () => {
      observer.disconnect();
      for (const event of events) audio.removeEventListener(event, sync);
      launch.setAttribute('aria-pressed', 'false');
    }, { once:true });
    launch.setAttribute('aria-pressed', 'true');
    details();
    sync();
  });
}

function setupDescriptionPreview(sheet, wide) {
  const description = $('player-description');
  const more = button('Leer más', () => {
    const expanded = !sheet.classList.contains('reading');
    sheet.classList.toggle('reading', expanded);
    more.textContent = expanded ? 'Leer menos' : 'Leer más';
    more.setAttribute('aria-expanded', String(expanded));
    description.scrollTop = 0;
    measure();
  }, 'read-description');
  more.setAttribute('aria-controls', description.id);
  more.setAttribute('aria-expanded', 'false');
  sheet.append(more);
  function measure() {
    more.hidden = !wide.matches || (!sheet.classList.contains('reading') &&
      description.scrollHeight <= description.clientHeight + 1);
    description.tabIndex = wide.matches && !sheet.classList.contains('reading') ? -1 : 0;
  }
  new MutationObserver(() => {
    sheet.classList.remove('reading');
    more.textContent = 'Leer más';
    more.setAttribute('aria-expanded', 'false');
    description.scrollTop = 0;
    measure();
  }).observe(description, { childList: true });
  new ResizeObserver(measure).observe(description);
  wide.addEventListener('change', measure);
  measure();
}

function setupWebPlayer() {
  const panel = $('player');
  const audio = playerAudio;
  let sharing;
  const share = button('Compartir episodio',()=>shareEpisode(sharing));
  share.id='share-playing';
  panel.querySelector('.player-controls').append(share);
  document.addEventListener('podcast-player-episode',event=>{
    sharing=event.detail;
    share.hidden=!shareable(sharing);
  });
  setupFloatingPlayer(panel, audio);
  const wide = matchMedia('(min-width:960px)');
  const toggle = button('▶', toggleAudio, 'web-toggle');
  const seek = element('input');
  seek.type = 'range';
  seek.min = 0;
  seek.setAttribute('aria-label', 'Posición de reproducción');
  const clock = element('div', undefined, 'web-clock');
  const elapsed = element('span'), remaining = element('span');
  clock.append(elapsed, remaining);
  const label = element('div', undefined, 'web-label');
  addIcon(label, 'wave');
  const state = element('span');
  label.append(state);
  const sheet = panel.querySelector('.player-content');
  sheet.prepend(label);
  setupDescriptionPreview(sheet, wide);
  $('player-forward').before(toggle);
  const timeline = element('div', undefined, 'web-timeline');
  timeline.append(seek, clock);
  sheet.append(timeline);
  const placeholder = element('aside', undefined, 'web-resume');
  placeholder.setAttribute('aria-label', 'Reproductor');
  panel.after(placeholder);
  function resume() {
    const last = listeningHistory().find(item => !item.complete && item.position > 0 && !isLocalAudio(item));
    placeholder.replaceChildren();
    const title = element('strong', last ? 'Seguir escuchando' : 'Reproductor');
    addIcon(title, 'wave');
    placeholder.append(title);
    if (!last) {
      placeholder.append(element('p', 'Elige un episodio para empezar a escuchar.'));
      return;
    }
    const episode = episodePresentation(last);
    const cover = artworkUrl(episode.artwork);
    if (cover) {
      const image = element('img');
      image.alt = '';
      image.referrerPolicy = 'no-referrer';
      image.onerror = () => image.remove();
      image.src = cover;
      placeholder.append(image);
    }
    placeholder.append(element('h2', episode.title), element('p', episode.podcast),
      button('Retomar en ' + durationLabel(last.position), () => player.play([episode])));
  }
  function update() {
    seek.disabled = !Number.isFinite(audio.duration) || !audio.duration;
    seek.max = seek.disabled ? 0 : audio.duration;
    seek.value = audio.currentTime;
    elapsed.textContent = durationLabel(audio.currentTime);
    remaining.textContent = seek.disabled ? '—' : '−' + durationLabel(Math.max(0, audio.duration - audio.currentTime));
    state.textContent = audio.paused ? 'En pausa' : 'En reproducción';
    toggle.textContent = audio.paused ? '▶' : '';
    toggle.classList.toggle('pause-icon', !audio.paused);
    toggle.setAttribute('aria-label', audio.paused ? 'Reproducir' : 'Pausar');
    updateLiveRow();
  }
  seek.oninput = () => { audio.currentTime = Number(seek.value); };
  for (const event of ['timeupdate','durationchange','play','pause','emptied']) audio.addEventListener(event, update);
  const resize = () => {
    if (wide.matches && panel.classList.contains('expanded')) expandPlayer(false, false);
    if (wide.matches && panel.hidden) resume();
  };
  new MutationObserver(resize).observe(panel, {attributes:true, attributeFilter:['hidden']});
  wide.addEventListener('change', resize);
  window.addEventListener('podcast-listening-change', resize);
  window.addEventListener('podcast-snapshot-applied', resize);
  resize();
  update();
}

if (!nativePlayback) setupWebPlayer();
$('downloads-nav').hidden = !downloadsAvailable;
if (downloadsAvailable) {
  window.addEventListener('podcast-downloads-change', updateDownloadStatus);
  initializeDownloads()?.catch(error => notice(message(error, 'No se pudieron leer las descargas.'), true));
  try { refreshDownloads(); } catch { /* Keep the library available. */ }
  scheduleDownloadRefresh();
  document.addEventListener('visibilitychange', () => {
    if (!document.hidden) { try { updateDownloadStatus(); } catch { /* The user can retry in Descargas. */ } }
    scheduleDownloadRefresh();
  });
}
render();
importScheduledNews();
void receiveLocalAudio();
sync.start();

