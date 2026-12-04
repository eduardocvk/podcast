import { listeningHistory, replaceListeningHistory, saveProgress, updatePlayerCover, playbackSpeed } from './player.js?v=18';

const speedKey = 'podcast-speed-v1';
const downloadPrefix = '/offline-audio/';

function time(seconds) {
  const total = Math.floor(seconds || 0);
  const minutes = Math.floor(total / 60) % 60;
  const remainder = String(total % 60).padStart(2, '0');
  const hours = Math.floor(total / 3600);
  return hours ? `${hours}:${String(minutes).padStart(2, '0')}:${remainder}` : `${minutes}:${remainder}`;
}

export function createNativePlayer(bridge, onListeningChange, offlineAudio, onDuration = () => {}, onFinished = () => {}, presentEpisode = episode => episode) {
  const get = id => document.getElementById(id);
  const panel = get('player');
  const controls = get('native-player');
  const toggle = get('native-player-toggle');
  const seek = get('native-player-position');
  const clock = get('native-player-time');
  const speed = get('player-speed');
  const error = get('player-error');
  let current = null;
  let pending = false;
  let manualSeek = false;
  get('player-audio').hidden = true;
  controls.hidden = false;

  function importProgress() {
    const records = JSON.parse(bridge.progress());
    if (!records.length) return;
    const previous = listeningHistory();
    const history = new Map(previous.map(item => [item.key, item]));
    let updated = false;
    let completed = false;
    for (const record of records) {
      if ((history.get(record.key)?.updatedAt || 0) >= record.updatedAt) continue;
      history.set(record.key, record);
      updated = true;
      completed ||= record.complete;
    }
    if (updated) {
      try {
        replaceListeningHistory([...history.values()].sort((a, b) => b.updatedAt - a.updatedAt).slice(0, 250));
      } catch { return; }
      window.dispatchEvent(new CustomEvent('podcast-listening-change', { detail: { immediate: completed || document.hidden } }));
    }
    onFinished(records.filter(record => record.complete && record.playlistId));
    if (completed) onListeningChange();
    bridge.acknowledge(JSON.stringify(Object.fromEntries(records.map(item => [item.key, item.updatedAt]))));
  }

  function show(episode, offline) {
    current = episode;
    get('player-title').textContent = episode.title;
    if (panel.dataset) panel.dataset.episodeKey = episode.key;
    updatePlayerCover(episode);
    get('player-show').textContent = episode.podcast + (offline ? ' · Sin conexión' : '');
    panel.hidden = false;
    document.body.classList.add('is-playing');
  }

  function hide() {
    current = null;
    panel.hidden = true;
    document.body.classList.remove('is-playing');
  }

  function refresh() {
    importProgress();
    const state = JSON.parse(bridge.state());
    if (!state.episode) {
      if (state.error && current) {
        error.textContent = state.error;
        error.hidden = false;
        toggle.disabled = true;
      } else if (!pending) hide();
      return;
    }
    pending = false;
    show(presentEpisode(state.episode), state.offline);
    if (!state.loading) onDuration(state.episode, state.duration);
    toggle.textContent = state.playing ? 'Pausar' : 'Reproducir';
    toggle.setAttribute('data-glyph', state.playing ? 'Ⅱ' : '▶');
    toggle.setAttribute('aria-label', toggle.textContent);
    toggle.disabled = false;
    seek.disabled = !state.duration || state.loading;
    if (!manualSeek) {
      seek.max = state.duration || 0;
      seek.value = state.position;
      seek.setAttribute('aria-valuetext', `${time(state.position)} de ${time(state.duration)}`);
      clock.textContent = `${time(state.position)} / ${time(state.duration)}`;
    }
    error.textContent = state.error || (state.loading ? 'Cargando audio…' : '');
    error.hidden = !error.textContent;
  }

  function play(episodes, position = 0) {
    const episode = episodes[position];
    if (!episode) return;
    importProgress();
    const history = new Map(listeningHistory().map(record => [record.key, record]));
    const queue = episodes.map(episode => {
      const { description, ...item } = episode;
      const previous = history.get(item.key);
      return {
        ...item,
        resume: previous?.complete ? 0 : previous?.position || 0,
        download: offlineAudio(episode)?.slice(downloadPrefix.length) || '',
      };
    });
    manualSeek = false;
    show(episode, Boolean(queue[position].download));
    const accepted = bridge.load(JSON.stringify(queue), position, Number(speed.value));
    pending = true;
    toggle.disabled = true;
    seek.disabled = true;
    seek.value = 0;
    clock.textContent = '0:00 / 0:00';
    error.textContent = accepted ? 'Cargando audio…' : 'No se pudo preparar esta lista.';
    error.hidden = false;
  }

  function close(save = true) {
    bridge.close(save);
    pending = false;
    hide();
    onListeningChange();
  }

  speed.value = String(playbackSpeed(localStorage.getItem(speedKey)));
  speed.onchange = () => {
    localStorage.setItem(speedKey, speed.value);
    bridge.speed(Number(speed.value));
  };
  toggle.onclick = () => bridge.toggle();
  seek.oninput = () => {
    manualSeek = true;
    seek.setAttribute('aria-valuetext', `${time(seek.value)} de ${time(seek.max)}`);
    clock.textContent = `${time(seek.value)} / ${time(seek.max)}`;
  };
  seek.onchange = () => {
    bridge.seek(Number(seek.value));
    manualSeek = false;
  };
  seek.onpointercancel = () => { manualSeek = false; };
  get('player-back').onclick = () => bridge.skip(-15);
  get('player-forward').onclick = () => bridge.skip(30);
  get('player-close').onclick = () => close();
  window.setInterval(refresh, 1000);
  document.addEventListener('visibilitychange', refresh);
  refresh();

  return {
    play,
    mark: (episode, complete) => {
      importProgress();
      if (current?.key === episode.key) close(false);
      saveProgress(episode, 0, complete);
      onListeningChange();
    },
    closeIf: key => { if (current?.key === key) close(); },
  };
}

