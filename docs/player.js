const progressKey = 'podcast-listening-v1';
const speedKey = 'podcast-speed-v1';
const speeds = ['0.75', '1', '1.25', '1.5', '1.75', '2'];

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
  const image = document.getElementById('player-cover');
  let url;
  try { url = new URL(episode.artwork); } catch { /* No publisher artwork. */ }
  if (url?.protocol !== 'https:' || url.username || url.password) {
    image.hidden = true;
    if (image.src) image.removeAttribute('src');
    return;
  }
  if (image.src === url.href) return;
  image.onerror = () => { image.hidden = true; };
  image.hidden = false;
  image.src = url.href;
}

export function createPlayer(onListeningChange, offlineAudio = () => null, onDuration = () => {}) {
  const get = id => document.getElementById(id);
  const panel = get('player');
  const audio = get('player-audio');
  const speed = get('player-speed');
  const error = get('player-error');
  let queue = [];
  let index = 0;
  let current = null;
  let startAt = 0;
  let lastSaved = 0;
  let generation = 0;

  function showError(text = '') {
    error.textContent = text;
    error.hidden = !text;
  }

  function store(force = false) {
    if (!current || audio.readyState === 0 || !Number.isFinite(audio.currentTime) || audio.ended || startAt > 0) return;
    if (!force && Date.now() - lastSaved < 5000) return;
    if (audio.currentTime <= 0 && !listeningHistory().some(item => item.key === current.key && item.position > 0)) return;
    lastSaved = Date.now();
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
    current = episode;
    lastSaved = 0;
    const history = listeningHistory().find(item => item.key === episode.key);
    startAt = history && !history.complete && Number.isFinite(history.position) ? Math.max(history.position, 0) : 0;
    get('player-title').textContent = episode.title;
    panel.dataset.episodeKey = episode.key;
    updatePlayerCover(episode);
    get('player-show').textContent = episode.podcast;
    panel.hidden = false;
    document.body.classList.add('is-playing');
    showError();
    const offline = offlineAudio(episode);
    if (!offline && !episode.audio.startsWith('https:')) {
      audio.removeAttribute('src');
      audio.load();
      showError('Este episodio solo ofrece audio por HTTP. Para reproducirlo, el editor debe ofrecer una URL HTTPS.');
      return;
    }
    if (offline) get('player-show').textContent += ' · Sin conexión';
    audio.src = offline || episode.audio;
    audio.playbackRate = Number(speed.value);
    audio.play().catch(problem => {
      if (activeGeneration !== generation || problem.name === 'AbortError') return;
      showError(problem.name === 'NotAllowedError' ? 'Pulsa Reproducir para continuar.' : 'No se pudo reproducir el archivo de este episodio.');
    });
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
    queue = [];
    audio.pause();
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

  const savedSpeed = localStorage.getItem(speedKey);
  if (speeds.includes(savedSpeed)) speed.value = savedSpeed;
  speed.onchange = () => {
    audio.playbackRate = Number(speed.value);
    localStorage.setItem(speedKey, speed.value);
  };
  get('player-back').onclick = () => seek(-15);
  get('player-forward').onclick = () => seek(30);
  get('player-close').onclick = close;
  audio.addEventListener('loadedmetadata', () => { audio.playbackRate = Number(speed.value); applyStart(); });
  audio.addEventListener('durationchange', () => { if (current) onDuration(current, audio.duration); });
  audio.addEventListener('canplay', applyStart);
  audio.addEventListener('timeupdate', () => store());
  audio.addEventListener('pause', () => { if (!audio.ended) store(true); });
  audio.addEventListener('error', () => { if (current && audio.hasAttribute('src')) showError('No se pudo cargar el archivo de este episodio.'); });
  audio.addEventListener('ended', () => {
    if (!current) return;
    saveProgress(current, 0, true);
    onListeningChange();
    if (index + 1 < queue.length) { index += 1; activate(false); }
  });
  window.addEventListener('pagehide', () => store(true));
  document.addEventListener('visibilitychange', () => { if (document.hidden) store(true); });
  return { play, mark, closeIf: key => { if (current?.key === key) close(); } };
}

