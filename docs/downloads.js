export const downloadsAvailable = typeof window.PodcastDownloads?.list === 'function';
let entries = [];
let byEpisode = new Map();

export function refreshDownloads() {
  if (!downloadsAvailable) return [];
  const result = JSON.parse(window.PodcastDownloads.list());
  entries = Array.isArray(result) ? result : [];
  byEpisode = new Map(entries.map(entry => [entry.key, entry]));
  return entries;
}

export function allDownloads() { return entries; }
export function downloadFor(episode) { return byEpisode.get(episode.key); }

function checkResult(result) {
  const reply = JSON.parse(result);
  if (!reply.ok) throw new Error(reply.error || 'No se pudo completar la descarga.');
  refreshDownloads();
}

export function downloadEpisode(episode) {
  checkResult(window.PodcastDownloads.enqueue(JSON.stringify(episode)));
}

export function removeDownload(id) { checkResult(window.PodcastDownloads.remove(id)); }

export function offlineAudio(episode) {
  const download = downloadFor(episode);
  return download?.state === 'ready' && /^[a-f0-9]{64}$/.test(download.id) ? `/offline-audio/${download.id}` : null;
}

export function downloadStatus(entry) {
  if (entry.state === 'ready') {
    const mb = new Intl.NumberFormat('es-ES', { maximumFractionDigits: 1 }).format(entry.bytes / 1024 ** 2);
    return `Disponible sin conexión · ${mb} MB`;
  }
  if (entry.state === 'running') {
    return entry.total > 0 ? `Descargando · ${Math.min(99, Math.max(0, Math.floor(100 * entry.bytes / entry.total)))} %` : 'Descargando…';
  }
  if (entry.state === 'waiting') return 'En espera de conexión o descarga';
  return entry.error || 'Descarga fallida. Puedes reintentarlo.';
}
