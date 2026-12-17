const progressKey = 'podcast-listening-v1';
const speedKey = 'podcast-speed-v1';
export function playbackSpeed(value) {
  const rate = Number(value || 1);
  return Number.isFinite(rate) ? Math.min(20, Math.max(5, Math.round(rate * 10))) / 10 : 1;
}

const ratesKey = 'podcast-rates-v1';

export function podcastRates() {
  try { return JSON.parse(localStorage.getItem(ratesKey) || '{}') || {}; }
  catch { return {}; }
}

export function episodeFeed(episode) {
  if (episode?.speedFeed) return episode.speedFeed;
  try { return JSON.parse(episode.key)[0]; } catch { return null; }
}

export function episodeSpeed(episode) {
  return playbackSpeed(podcastRates()[episodeFeed(episode)] ?? localStorage.getItem(speedKey));
}

export function syncRates() {
  window.PodcastPlayback?.defaults?.(playbackSpeed(localStorage.getItem(speedKey)), JSON.stringify(podcastRates()));
}

export function savePodcastRate(feed, value) {
  const rates = podcastRates();
  if (value) rates[feed] = playbackSpeed(value);
  else delete rates[feed];
  localStorage.setItem(ratesKey, JSON.stringify(rates));
  syncRates();
}

export function rememberSpeed(episode, value) {
  if (!podcastRates()[episodeFeed(episode)]) {
    localStorage.setItem(speedKey, String(playbackSpeed(value)));
    syncRates();
  }
}

export function showRate(speed, value) {
  speed.value = String(playbackSpeed(value));
  speed.dispatchEvent?.(new Event('ratechange'));
}

export function listeningHistory() {
  try {
    const data = JSON.parse(localStorage.getItem(progressKey));
    return Array.isArray(data) ? data.filter(item => item && typeof item.key === 'string') : [];
  } catch { return []; }
}

export function replaceListeningHistory(records) {
  localStorage.setItem(progressKey, JSON.stringify(records));
}

export function saveProgress(episode, position, complete, immediate = true) {
  const record = { ...episode, position, complete, updatedAt: Date.now() };
  try {
    const records = listeningHistory().filter(item => item.key !== record.key);
    replaceListeningHistory([record, ...records].slice(0, 250));
    window.dispatchEvent(new CustomEvent('podcast-listening-change', { detail: { immediate } }));
  } catch { /* Playback is available even when browser storage is full. */ }
}

export function feedEpisode(podcast, episode) {
  return { ...episode, artwork: episode.artwork || podcast.artwork || '', key: JSON.stringify([podcast.feed, episode.id]), podcast: podcast.title };
}

export function updatePlayerCover(episode) {
  document.dispatchEvent(new CustomEvent('podcast-player-episode', { detail: episode }));
  const image = document.getElementById('player-cover');
  const sources = [...new Set([episode.artwork, episode.showArtwork].flatMap(value => {
    try {
      const url = new URL(value);
      return url.protocol === 'https:' && !url.username && !url.password ? [url.href] : [];
    } catch { return []; }
  }))];
  const signature = sources.join(' ');
  if (image.dataset?.coverSources === signature) return;
  if (image.dataset) image.dataset.coverSources = signature;
  const [primary, fallback] = sources;
  image.onerror = () => {
    if (fallback && image.src !== fallback) image.src = fallback;
    else image.hidden = true;
  };
  image.hidden = !primary;
  if (primary) image.src = primary;
  else if (image.src) image.removeAttribute('src');
}

export function createPlayer(onListeningChange, offlineAudio = () => null, onDuration = () => {}, onFinished = () => {}, output) {
  const get = id => document.getElementById(id);
  const panel = get('player');
  const audio = output || get('player-audio');
  const speed = get('player-speed');
  const error = get('player-error');
  let queue = [];
  let index = 0;
  let current = null;
  let startAt = 0;
  let lastSaved = 0;
  let observedPosition = 0;
  let observedAt = 0;
  let generation = 0;
  let objectUrl;
  if (output) output.takePosition = () => {
    const position = startAt || audio.currentTime;
    startAt = 0;
    return position;
  };

  function showError(text = '') {
    error.textContent = text;
    error.hidden = !text;
  }

  function store(force = false) {
    if (!current || audio.readyState === 0 || !Number.isFinite(audio.currentTime) || audio.ended || startAt > 0) return;
    // A paused tab must not give an old position a fresh timestamp on hide/close.
    if (audio.currentTime === observedPosition) return;
    if (!force && Date.now() - lastSaved < 5000) return;
    if (audio.currentTime <= 0 && !listeningHistory().some(item => item.key === current.key && item.position > 0)) return;
    observedPosition = audio.currentTime;
    observedAt = lastSaved = Date.now();
    saveProgress(current, audio.currentTime, false, force);
  }

  function applyStart() {
    if (!current || startAt <= 0) return;
    // Keep an episode playable if the publisher has replaced it with a shorter version.
    if (Number.isFinite(audio.duration) && startAt >= audio.duration - 1) { startAt = 0; return; }
    if (audio.seekable.length && startAt >= audio.seekable.start(0) && startAt <= audio.seekable.end(audio.seekable.length - 1)) {
      audio.currentTime = startAt;
      startAt = 0;
    }
  }

  function activate(shouldStore = true) {
    if (shouldStore) store(true);
    const activeGeneration = ++generation;
    const episode = queue[index];
    audio.pause();
    if (objectUrl) { URL.revokeObjectURL(objectUrl); objectUrl = null; }
    current = episode;
    output?.select(episode);
    showRate(speed, episodeSpeed(episode));
    lastSaved = 0;
    const history = listeningHistory().find(item => item.key === episode.key);
    startAt = history && !history.complete && Number.isFinite(history.position) ? Math.max(history.position, 0) : 0;
    observedPosition = startAt;
    observedAt = history?.updatedAt || 0;
    get('player-title').textContent = episode.title;
    panel.dataset.episodeKey = episode.key;
    updatePlayerCover(episode);
    get('player-show').textContent = episode.podcast;
    panel.hidden = false;
    document.body.classList.add('is-playing');
    showError();
    function start(offline) {
      if (activeGeneration !== generation) {
        if (offline?.startsWith('blob:')) URL.revokeObjectURL(offline);
        return;
      }
      if (!offline && !episode.audio.startsWith('https:')) {
        audio.removeAttribute('src');
        audio.load();
        showError('Este episodio solo ofrece audio por HTTP. Para reproducirlo, el editor debe ofrecer una URL HTTPS.');
        return;
      }
      if (offline && !output?.session) get('player-show').textContent += ' · Sin conexión';
      if (offline?.startsWith('blob:')) objectUrl = offline;
      audio.defaultPlaybackRate = Number(speed.value);
      audio.src = offline || episode.audio;
      audio.playbackRate = Number(speed.value);
      if (output?.session) {
        const resume = startAt;
        startAt = 0;
        output.send(resume,true);
        return;
      }
      audio.play().catch(problem => {
        if (activeGeneration !== generation || problem.name === 'AbortError') return;
        showError(problem.name === 'NotAllowedError' ? 'Pulsa Reproducir para continuar.' : 'No se pudo reproducir el archivo de este episodio.');
      });
    }
    const source = offlineAudio(episode);
    if (source instanceof Promise) source.then(start, () => start(null));
    else start(source);
  }

  function play(episodes, position = 0) {
    const episode = episodes[position];
    if (!episode) return;
    queue = [...episodes];
    index = position;
    activate();
  }

  function close() {
    store(true);
    generation += 1;
    current = null;
    output?.disconnect(true);
    output?.select(null);
    queue = [];
    audio.pause();
    if (objectUrl) { URL.revokeObjectURL(objectUrl); objectUrl = null; }
    audio.removeAttribute('src');
    audio.load();
    panel.hidden = true;
    document.body.classList.remove('is-playing');
    onListeningChange();
  }

  function mark(episode, complete) {
    if (current?.key === episode.key) close();
    saveProgress(episode, 0, complete);
    onListeningChange();
  }

  function seek(offset) {
    if (!audio.seekable.length) return;
    const from = audio.seekable.start(0), to = audio.seekable.end(audio.seekable.length - 1);
    audio.currentTime = Math.min(to, Math.max(from, audio.currentTime + offset));
    startAt = 0;
    store(true);
  }

  speed.value = String(playbackSpeed(localStorage.getItem(speedKey)));
  speed.onchange = () => {
    audio.playbackRate = Number(speed.value);
    audio.defaultPlaybackRate = Number(speed.value);
    rememberSpeed(current, speed.value);
  };
  get('player-back').onclick = () => seek(-30);
  get('player-forward').onclick = () => seek(30);
  get('player-close').onclick = close;
  audio.addEventListener('loadedmetadata', () => { audio.playbackRate = Number(speed.value); applyStart(); });
  audio.addEventListener('durationchange', () => { if (current) onDuration(current, audio.duration); });
  audio.addEventListener('canplay', applyStart);
  window.addEventListener('podcast-snapshot-applied', () => {
    if (!current || output?.session || !audio.paused || audio.seeking) return;
    const record = listeningHistory().find(item => item.key === current.key);
    if (!record || record.updatedAt <= observedAt || !Number.isFinite(record.position)) return;
    observedAt = record.updatedAt;
    if (record.complete) { observedPosition = audio.currentTime; close(); return; }
    startAt = observedPosition = Math.max(0, record.position);
    if (startAt === 0) audio.currentTime = 0;
    else applyStart();
  });
  audio.addEventListener('seeked', () => { if (audio.paused) store(true); });
  audio.addEventListener('timeupdate', () => store());
  audio.addEventListener('pause', () => {
    if (!audio.ended) {
      store(true);
      window.dispatchEvent(new Event('podcast-player-paused'));
    }
  });
  audio.addEventListener('error', () => { if (current && audio.hasAttribute('src')) showError('No se pudo cargar el archivo de este episodio.'); });
  audio.addEventListener('ended', () => {
    if (!current) return;
    saveProgress(current, 0, true);
    onFinished([current]);
    onListeningChange();
    if (index + 1 < queue.length) {
      index += 1;
      activate(false);
    } else if (objectUrl) {
      URL.revokeObjectURL(objectUrl);
      objectUrl = null;
      get('player-show').textContent = current.podcast;
      audio.src = current.audio;
    }
  });
  window.addEventListener('pagehide', () => store(true));
  document.addEventListener('visibilitychange', () => { if (document.hidden) store(true); });
  return { play, mark, closeIf: key => { if (current?.key === key) close(); } };
}

