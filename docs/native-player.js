import { listeningHistory, replaceListeningHistory, saveProgress, updatePlayerCover, playbackSpeed, episodeSpeed, syncRates, rememberSpeed, showRate } from './player.js?v=20';

const speedKey = 'podcast-speed-v1';
const downloadPrefix = '/offline-audio/';

function time(seconds) {
  const total = Math.floor(seconds || 0);
  const minutes = Math.floor(total / 60) % 60;
  const remainder = String(total % 60).padStart(2, '0');
  const hours = Math.floor(total / 3600);
  return hours ? `${hours}:${String(minutes).padStart(2, '0')}:${remainder}` : `${minutes}:${remainder}`;
}

export function createNativePlayer(bridge, onListeningChange, offlineAudio, onDuration = () => {}, onFinished = () => {}, presentEpisode = episode => episode, libraryVersion = () => null, onNext = () => {}) {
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
  let presentationKey, lastLibrary, reportedDuration, lastPlaying;
  let lastState, nextSignature;
  function showTime(position, duration) {
    clock.textContent = time(position) + ' / ' + time(duration);
    get('player-elapsed').textContent = time(position);
    get('player-remaining').textContent = duration > 0 ? '−' + time(Math.max(0, duration - position)) : '—';
    panel.style?.setProperty('--played', (duration ? Math.min(100, 100 * position / duration) : 0) + '%');
  }
  function resetView() {
    presentationKey = lastLibrary = reportedDuration = lastPlaying = lastState = undefined;
    manualSeek = false;
  }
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
    onFinished(records.filter(record => record.complete && history.get(record.key)?.updatedAt === record.updatedAt));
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
    resetView();
    current = null;
    panel.hidden = true;
    document.body.classList.remove('is-playing');
  }

  function refresh() {
    importProgress();
    if (document.hidden) return;
    const raw = bridge.state();
    const version = libraryVersion();
    if (raw === lastState && version === lastLibrary && !manualSeek) return;
    lastState = raw;
    const changed = version !== lastLibrary;
    lastLibrary = version;
    const state = JSON.parse(raw);
    if (!state.episode) {
      if (state.error && current) {
        error.textContent = state.error;
        error.hidden = false;
        toggle.disabled = true;
      } else if (!pending && current) hide();
      return;
    }
    pending = false;
    const next = JSON.stringify(state.next);
    if (next !== nextSignature || changed) {
      nextSignature = next;
      onNext(state.next);
    }
    if (state.speed && Number(speed.value) !== playbackSpeed(state.speed)) showRate(speed, state.speed);
    const { key, title, podcast, artwork, showArtwork, audio } = state.episode;
    const signature = JSON.stringify([key, title, podcast, artwork, showArtwork, audio, state.offline]);
    if (signature !== presentationKey || changed) {
      if (current?.key !== key) manualSeek = false;
      show(presentEpisode(state.episode), state.offline);
      presentationKey = signature;
      reportedDuration = undefined;
    }
    if (!state.loading && state.duration > 0 && state.duration !== reportedDuration) {
      onDuration(state.episode, state.duration);
      reportedDuration = state.duration;
    }
    if (state.playing !== lastPlaying) {
      toggle.textContent = state.playing ? 'Pausar' : 'Reproducir';
      toggle.setAttribute('data-glyph', state.playing ? 'Ⅱ' : '▶');
      toggle.setAttribute('aria-label', toggle.textContent);
      lastPlaying = state.playing;
    }
    toggle.disabled = false;
    seek.disabled = !state.duration || state.loading;
    if (!manualSeek) {
      seek.max = state.duration || 0;
      seek.value = state.position;
      seek.setAttribute('aria-valuetext', `${time(state.position)} de ${time(state.duration)}`);
      showTime(state.position, state.duration);
    }
    const message = state.error || (state.loading ? 'Cargando audio…' : '');
    if (error.textContent !== message) error.textContent = message;
    if (error.hidden !== !message) error.hidden = !message;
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
    const rate = episodeSpeed(episode);
    const accepted = bridge.load(JSON.stringify(queue), position, rate);
    if (!accepted) {
      const status = get('status');
      status.textContent = 'No se pudo preparar esta lista. Comprueba los enlaces de audio.';
      status.classList.add('error');
      status.hidden = false;
      return;
    }
    resetView();
    panel.style?.setProperty('--played', '0%');
    showRate(speed, rate);
    show(episode, Boolean(queue[position].download));
    pending = true;
    toggle.disabled = true;
    seek.disabled = true;
    seek.value = 0;
    showTime(0, 0);
    nextSignature = undefined;
    onNext(null);
    error.textContent = 'Cargando audio…';
    error.hidden = false;
  }

  function close(save = true) {
    bridge.close(save);
    pending = false;
    hide();
    onListeningChange();
  }

  speed.value = String(playbackSpeed(localStorage.getItem(speedKey)));
  syncRates();
  speed.onchange = () => {
    rememberSpeed(current, speed.value);
    bridge.speed(Number(speed.value));
  };
  toggle.onclick = () => bridge.toggle();
  seek.oninput = () => {
    manualSeek = true;
    seek.setAttribute('aria-valuetext', `${time(seek.value)} de ${time(seek.max)}`);
    showTime(Number(seek.value), Number(seek.max));
  };
  seek.onchange = () => {
    bridge.seek(Number(seek.value));
    manualSeek = false;
    lastState = undefined;
  };
  seek.onpointercancel = () => { manualSeek = false; lastState = undefined; refresh(); };
  get('player-back').setAttribute('aria-label', 'Retroceder 30 segundos');
  get('player-back').onclick = () => bridge.skip(-30);
  get('player-forward').onclick = () => bridge.skip(30);
  get('player-close').onclick = () => close();
  window.setInterval(refresh, 1000);
  document.addEventListener('visibilitychange', refresh);
  refresh();

  return {
    play,
    refresh,
    mark: (episode, complete) => {
      importProgress();
      if (current?.key === episode.key) close(false);
      saveProgress(episode, 0, complete);
      onListeningChange();
    },
    closeIf: key => { if (current?.key === key) close(); },
  };
}

