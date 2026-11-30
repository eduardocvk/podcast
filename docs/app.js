import { readLibrary, saveLibrary, validateLibrary, newPlaylist, addEpisode, moveEpisode, httpUrl, searchPodcasts, loadPodcast } from './library.js';

const $ = id => document.getElementById(id);
const ui = { view: 'discover', selected: null, query: '', results: null, searching: false };
let library = readLibrary();
let dialogAction;
let searchVersion = 0;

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
  return node;
}

function notice(message = '', error = false) {
  $('status').textContent = message;
  $('status').hidden = !message;
  $('status').classList.toggle('error', error);
}

function message(error, fallback) {
  return error.name === 'TimeoutError' ? 'La consulta tardó demasiado. Vuelve a intentarlo.' : error.message || fallback;
}

function persist(change) {
  const next = structuredClone(library);
  const result = change(next);
  saveLibrary(next);
  library = next;
  return result;
}

function changeView(view, selected = null) {
  ui.view = view;
  ui.selected = selected;
  notice();
  render();
  $('title').focus({ preventScroll: true });
}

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
  $('close-dialog').textContent = onSave ? 'Cancelar' : 'Cerrar';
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
  const label = element('label', 'Playlist');
  label.append(select);
  const create = button('Crear una playlist', () => playlistDialog(null, podcast, episode));
  create.classList.add('back');
  openDialog('Añadir episodio', [element('p', episode.title, 'muted'), label, create], data => {
    const result = persist(next => {
      const list = next.playlists.find(item => item.id === data.get('list'));
      return { added: addEpisode(list, podcast, episode), name: list.name };
    });
    notice(result.added ? `Añadido a «${result.name}».` : `Este episodio ya está en «${result.name}».`);
  }, 'Añadir');
}

async function subscribe(summary) {
  const existing = library.podcasts.find(item => item.feed === summary.feed);
  if (existing) return changeView('podcast', existing.feed);
  const podcast = await loadPodcast(summary);
  persist(next => {
    if (next.podcasts.length >= 150) throw new Error('Has alcanzado el límite de suscripciones.');
    if (!next.podcasts.some(item => item.feed === podcast.feed)) next.podcasts.unshift(podcast);
  });
  changeView('podcast', podcast.feed);
  notice(`Sigues «${podcast.title}».`);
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

function row(title, description, actions, { onSelect, marker, episode = false } = {}) {
  const item = element('li', undefined, episode ? 'row episode' : 'row');
  if (marker) item.append(element('span', marker, 'mark'));
  const copy = element('div', undefined, 'row-copy');
  const heading = element('h3');
  if (onSelect) heading.append(button(title, onSelect));
  else heading.textContent = title;
  copy.append(heading);
  if (description) copy.append(element('p', description, 'muted'));
  const controls = element('div', undefined, 'row-actions');
  controls.append(...actions);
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

function discover() {
  const search = element('form', undefined, 'surface');
  const field = input('query', 'Nombre del podcast', { id: 'podcast-search', type: 'search', value: ui.query, placeholder: 'Por ejemplo, Radio Ambulante', required: true, minLength: 2, maxLength: 100 });
  const query = field.querySelector('input');
  const controls = element('div', undefined, 'search');
  const submit = element('button', ui.searching ? 'Buscando…' : 'Buscar');
  submit.type = 'submit';
  submit.disabled = ui.searching;
  controls.append(query, submit);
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
    submit.textContent = 'Buscando…';
    try {
      const results = await searchPodcasts(term);
      if (version === searchVersion) ui.results = results;
    } catch (error) {
      if (version === searchVersion && ui.view === 'discover') notice(message(error, 'No se pudo buscar.'), true);
    } finally {
      if (version === searchVersion) {
        ui.searching = false;
        if (ui.view === 'discover') render();
      }
    }
  });
  const tools = element('div', undefined, 'tools');
  tools.append(button('Añadir por RSS', rssDialog));
  search.append(tools);
  const content = [search];
  if (ui.results) {
    content.push(panelRows(ui.results.map(podcast => {
      const exists = library.podcasts.some(item => item.feed === podcast.feed);
      return row(podcast.title, podcast.author, [button(exists ? 'Ver episodios' : 'Seguir', run(() => subscribe(podcast)))], { marker: podcast.title[0]?.toUpperCase() });
    }), 'No hay resultados para esa búsqueda.'));
  }
  return content;
}

function playlists() {
  return panelRows(library.playlists.map(list => row(list.name, `${list.entries.length} episodios`, [button('Abrir', () => changeView('playlist', list.id))], { marker: list.name[0]?.toUpperCase(), onSelect: () => changeView('playlist', list.id) })), 'Crea una playlist para guardar y ordenar episodios.');
}

function collection() {
  return panelRows(library.podcasts.map(podcast => row(podcast.title, podcast.author || `${podcast.episodes.length} episodios`, [button('Episodios', () => changeView('podcast', podcast.feed))], { marker: podcast.title[0]?.toUpperCase(), onSelect: () => changeView('podcast', podcast.feed) })), 'Sigue un podcast desde Explorar para ver aquí sus episodios.');
}

function podcastView(podcast) {
  const controls = element('div', undefined, 'row-actions back');
  controls.append(button('Biblioteca', () => changeView('library')), button('Dejar de seguir', () => {
    openDialog('Dejar de seguir', [element('p', `¿Quitar «${podcast.title}» de tu biblioteca? Se conservarán los episodios que guardaste en playlists.`)], () => {
      persist(next => { next.podcasts = next.podcasts.filter(item => item.feed !== podcast.feed); });
      changeView('library');
    }, 'Dejar de seguir');
  }));
  const episodes = panelRows(podcast.episodes.map(episode => row(episode.title, episodeDate(episode.date), [button('Añadir a playlist', () => choosePlaylist(podcast, episode))], { episode: true })), 'Este podcast todavía no tiene episodios de audio.');
  return [controls, episodes];
}

function listView(list) {
  const controls = element('div', undefined, 'row-actions back');
  controls.append(button('Mis playlists', () => changeView('playlists')), button('Renombrar', () => playlistDialog(list)), button('Eliminar lista', () => {
    openDialog('Eliminar playlist', [element('p', `¿Eliminar «${list.name}» y su orden de escucha?`)], () => {
      persist(next => { next.playlists = next.playlists.filter(item => item.id !== list.id); });
      changeView('playlists');
    }, 'Eliminar');
  }, 'danger'));
  const items = list.entries.map((episode, index) => {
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
    for (const [control, label] of [[up, 'Subir'], [down, 'Bajar'], [remove, 'Quitar']]) control.setAttribute('aria-label', `${label} ${episode.title}`);
    return row(episode.title, [episode.podcast, episodeDate(episode.date)].filter(Boolean).join(' · '), [up, down, remove], { marker: String(index + 1), episode: true });
  });
  return [controls, panelRows(items, 'Abre un podcast desde Explorar o Biblioteca y añade sus episodios a esta playlist.')];
}

function render() {
  const list = library.playlists.find(item => item.id === ui.selected);
  const podcast = library.podcasts.find(item => item.feed === ui.selected);
  const sections = {
    discover: ['Encuentra tu próximo podcast', 'Busca por nombre o añade un feed RSS.', discover],
    library: ['Biblioteca', 'Tus podcasts y sus episodios.', () => [collection()]],
    playlists: ['Mis playlists', 'Prepara una lista para cada momento.', () => [playlists()], 'Nueva playlist', () => playlistDialog()],
    podcast: podcast && [podcast.title, podcast.author || `${podcast.episodes.length} episodios`, () => podcastView(podcast), 'Actualizar', run(async () => {
      const updated = await loadPodcast(podcast);
      persist(next => { next.podcasts = next.podcasts.map(item => item.feed === podcast.feed ? updated : item); });
      render();
      notice('Episodios actualizados.');
    })],
    playlist: list && [list.name, `${list.entries.length} episodios`, () => listView(list)],
  };
  const [title, subtitle, contents, action, callback] = sections[ui.view] || sections.discover;
  $('title').textContent = title;
  $('subtitle').textContent = subtitle;
  $('primary').hidden = !action;
  $('primary').textContent = action || '';
  $('primary').onclick = callback || null;
  $('content').className = 'stack';
  $('content').replaceChildren(...contents());
  const nav = { podcast: 'library', playlist: 'playlists' }[ui.view] || ui.view;
  document.querySelectorAll('[data-view]').forEach(control => {
    if (control.dataset.view === nav) control.setAttribute('aria-current', 'page');
    else control.removeAttribute('aria-current');
  });
}

function exportLibrary() {
  const data = JSON.stringify(library, null, 2);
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

$('connection').onclick = () => {
  const file = input('file', 'Archivo JSON', { type: 'file', accept: 'application/json,.json', required: true });
  openDialog('Biblioteca local', [element('p', 'Exporta tu biblioteca para llevar podcasts, playlists y el orden de escucha a otro dispositivo. Importar sustituye la biblioteca de este dispositivo.'), button('Exportar biblioteca', exportLibrary), file], async data => {
    const selected = data.get('file');
    if (selected.size > 8_000_000) throw new Error('Ese archivo es demasiado grande.');
    const imported = validateLibrary(JSON.parse(await selected.text()));
    saveLibrary(imported);
    library = imported;
    changeView('library');
    notice('Biblioteca importada.');
  }, 'Importar biblioteca');
};

document.querySelectorAll('[data-view]').forEach(control => control.onclick = () => changeView(control.dataset.view));
render();
