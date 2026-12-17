// The speaker fetches the publisher URL itself. Never send local file references or library data.
export function castUrl(value) {
  try {
    const url = new URL(value);
    if (url.protocol === 'https:' && !url.username && !url.password &&
        !['localhost','podcast.local'].includes(url.hostname)) return url.href;
  } catch {}
  return null;
}

function mime(episode) {
  const type = episode.mime?.split(';')[0].trim().toLowerCase();
  if (type?.startsWith('audio/')) return type;
  const extension = new URL(episode.audio).pathname.split('.').pop().toLowerCase();
  return ({ m4a:'audio/mp4', mp4:'audio/mp4', aac:'audio/aac', ogg:'audio/ogg', flac:'audio/flac' })[extension] || 'audio/mpeg';
}

// Only explicit user selections are allowed to replace a receiver's current media.
export function initializeCast(ready, unavailable) {
  const initialize = available => {
    if (!available) return unavailable();
    const sdk = window.chrome.cast;
    const request = new sdk.SessionRequest(sdk.media.DEFAULT_MEDIA_RECEIVER_APP_ID);
    const config = new sdk.ApiConfig(request, () => {}, () => {}, sdk.AutoJoinPolicy.PAGE_SCOPED);
    sdk.initialize(config, () => ready(sdk), unavailable);
  };
  if (window.chrome?.cast?.isAvailable) return initialize(true);
  window.__onGCastApiAvailable = initialize;
  const script = document.createElement('script');
  script.src = 'https://www.gstatic.com/cv/js/sender/v1/cast_sender.js';
  script.onerror = unavailable;
  document.head.append(script);
}

export class CastAudio extends EventTarget {
  constructor(local, changed, report) {
    super();
    this.local = local;
    this.changed = changed;
    this.report = report;
    this.generation = 0;
    for (const event of ['timeupdate','durationchange','play','pause','ended','emptied','loadedmetadata','error','canplay','seeked']) {
      local.addEventListener(event, () => { if (!this.session) this.emit(event); });
    }
  }
  emit(event) { this.dispatchEvent(new Event(event)); }
  get paused() { return this.session ? this.stopped : this.local.paused; }
  get ended() { return this.session ? this.finished : this.local.ended; }
  get readyState() { return this.session ? (this.remote ? 4 : 0) : this.local.readyState; }
  get seeking() { return this.session ? this.waiting : this.local.seeking; }
  get duration() { return this.session ? this.remote?.media?.duration || this.episode.duration || NaN : this.local.duration; }
  get currentTime() { return this.session ? this.at : this.local.currentTime; }
  set currentTime(seconds) {
    if (!this.session) { this.local.currentTime = seconds; return; }
    if (!this.remote || !Number.isFinite(seconds)) return;
    const request = new this.sdk.media.SeekRequest();
    request.currentTime = seconds;
    const media = this.remote;
    const id = ++this.seekId;
    this.waiting = true;
    const done = () => {
      if (media !== this.remote || id !== this.seekId) return;
      this.waiting = false;
      this.tick();
      this.emit('seeked');
      this.scheduleRate();
    };
    media.seek(request, done, done);
  }
  get seekable() {
    return this.session ? { length: this.duration > 0 ? 1 : 0, start: () => 0, end: () => this.duration } : this.local.seekable;
  }
  set playbackRate(value) {
    this.local.playbackRate = value;
    if (this.session && this.remote && !this.finished) this.scheduleRate();
  }
  scheduleRate() {
    clearTimeout(this.rateTimer);
    if (this.sentRate === (this.local.playbackRate || 1)) return;
    // The Web Sender sets playbackRate on LOAD. Combine rapid taps into one reload.
    this.rateTimer = setTimeout(() => {
      if (!this.remote || this.finished || this.waiting) return;
      this.tick();
      this.send(this.at,!this.paused);
    },450);
  }
  set defaultPlaybackRate(value) { this.local.defaultPlaybackRate = value; }
  set src(value) { this.local.src = value; }
  hasAttribute(name) { return this.local.hasAttribute(name); }
  removeAttribute(name) { this.local.removeAttribute(name); }
  load() { this.local.load(); }
  play() {
    if (!this.session) return this.local.play();
    if (this.finished) { this.send(0,true); return Promise.resolve(); }
    return new Promise((resolve,reject) => this.remote ? this.remote.play(null,resolve,reject) : reject());
  }
  pause() {
    if (!this.session) this.local.pause();
    else if (this.remote && !this.finished) this.remote.pause(null, () => {}, () => this.report('No se pudo pausar el altavoz.'));
  }
  select(episode) {
    if (this.session && this.episode !== episode) this.clearRemote();
    this.episode = episode;
    this.changed();
  }
  choose() {
    if (this.session) { this.disconnect(true); return; }
    if (!this.sdk || !castUrl(this.episode?.audio)) return;
    const episode = this.episode;
    this.sdk.requestSession(session => {
      if (this.episode !== episode || this.session) return;
      const autoplay = !this.paused;
      this.local.pause();
      const at = this.takePosition?.() ?? this.currentTime;
      this.session = session;
      session.addUpdateListener(alive => {
        if (!alive && session === this.session) this.disconnect(false);
      });
      this.send(at,autoplay);
    }, error => {
      if (error?.code !== 'cancel') this.report('No se ha podido conectar. Comprueba la red wifi y el altavoz.');
    });
  }
  clearRemote() {
    this.generation++;
    clearTimeout(this.rateTimer);
    clearInterval(this.interval);
    this.remote?.removeUpdateListener(this.update);
    this.remote = null;
    this.waiting = false;
    this.seekId = 0;
  }
  disconnect(stop) {
    if (!this.session) return;
    const session = this.session;
    const at = this.finished ? 0 : this.at;
    this.clearRemote();
    this.session = null;
    if (stop) session.stop(() => {}, () => this.report('Comprueba si el altavoz sigue reproduciendo.'));
    if (Number.isFinite(at)) this.local.currentTime = at;
    this.changed();
    this.emit('pause');
    this.emit('durationchange');
  }
  tick() {
    if (!this.remote || this.waiting || this.finished) return;
    const position = this.remote.getEstimatedTime();
    if (Number.isFinite(position)) this.at = position;
    this.emit('timeupdate');
  }
  send(position,autoplay) {
    const episode = this.episode;
    const url = castUrl(episode.audio);
    this.clearRemote();
    this.at = position;
    this.finished = false;
    this.stopped = true;
    if (!url) {
      this.disconnect(true);
      this.report('Este archivo solo se puede reproducir en el dispositivo.');
      return;
    }
    const sdk = this.sdk;
    const generation = this.generation;
    const info = new sdk.media.MediaInfo(url, mime(episode));
    info.customData = { sender: 'total-podcast-web' };
    info.metadata = new sdk.media.MusicTrackMediaMetadata();
    info.metadata.title = episode.title;
    info.metadata.artist = episode.podcast;
    const image = castUrl(episode.artwork) || castUrl(episode.showArtwork);
    if (image) info.metadata.images = [new sdk.Image(image)];
    if (episode.duration > 0) info.duration = Number(episode.duration);
    const request = new sdk.media.LoadRequest(info);
    this.sentRate = this.local.playbackRate || 1;
    request.playbackRate = this.sentRate;
    request.currentTime = position;
    request.autoplay = autoplay;
    this.changed();
    this.emit('timeupdate');
    const fail = () => {
      if (generation !== this.generation) return;
      this.disconnect(false);
      this.report('El altavoz no pudo abrir el audio. Puedes continuar en el ordenador.');
    };
    this.session.loadMedia(request, media => {
      if (generation !== this.generation) return;
      this.remote = media;
      this.update = alive => {
        if (generation !== this.generation || this.finished) return;
        if (media.idleReason === 'FINISHED') {
          this.finished = this.stopped = true;
          clearInterval(this.interval);
          this.emit('ended');
          return;
        }
        if (!alive || media.playerState === 'IDLE') {
          if (media.idleReason === 'ERROR') fail();
          else this.disconnect(false);
          return;
        }
        this.tick();
        if (media.playerState === 'BUFFERING') return;
        const paused = media.playerState === 'PAUSED';
        if (this.stopped !== paused) {
          this.stopped = paused;
          this.emit(paused ? 'pause' : 'play');
        }
      };
      media.addUpdateListener(this.update);
      this.interval = setInterval(() => this.tick(),1000);
      this.emit('durationchange');
      this.update(true);
      if (this.remote === media) this.scheduleRate();
    },fail);
  }
}

export function createCastOutput(local) {
  if (!window.isSecureContext || !window.chrome) return null;
  const panel = document.getElementById('player');
  const error = document.getElementById('player-error');
  const report = text => { error.textContent = text; error.hidden = !text; };
  const button = document.createElement('button');
  button.id = 'web-cast';
  button.type = 'button';
  button.hidden = true;
  button.innerHTML = '<svg aria-hidden="true" viewBox="0 0 24 24"><path d="M3 8V5h18v14h-7M3 11a9 9 0 0 1 9 9M3 15a5 5 0 0 1 5 5M3 19v1h1"/></svg>';
  panel.querySelector('.player-controls').prepend(button);
  const target = document.createElement('span');
  target.id = 'cast-target';
  target.setAttribute('role','status');
  document.getElementById('player-show-line').after(target);
  let initialized = false;
  const output = new CastAudio(local, () => {
    const active = Boolean(output.session);
    const name = output.session?.receiver?.friendlyName || 'Google Cast';
    if (active && output.episode) document.getElementById('player-show').textContent = output.episode.podcast;
    target.textContent = active ? 'Cast · ' + name : '';
    panel.classList.toggle('casting',active);
    button.hidden = !active && !castUrl(output.episode?.audio);
    button.title = active ? 'Detener envío a ' + name : 'Enviar a Google Cast';
    button.setAttribute('aria-label',button.title);
    button.setAttribute('aria-pressed',String(active));
    if (!initialized && !button.hidden) {
      initialized = true;
      initializeCast(sdk => { output.sdk = sdk; }, () => { initialized = false; });
    }
  },report);
  button.onclick = () => {
    if (!output.sdk) {
      report('Cast no está disponible todavía. Usa Chrome y comprueba la conexión.');
      if (!initialized) output.changed();
      return;
    }
    report('');
    output.choose();
  };
  return output;
}
