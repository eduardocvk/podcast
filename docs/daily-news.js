import { isLocalAudio } from './library-sync.js?v=10';
import { loadPodcast, readLibrary } from './library.js?v=24';

export function mergeDailyNews(podcasts, feeds) {
  const updates = new Map(feeds.map(update => [update.feed, update]));
  const added = [];
  const merged = podcasts.map(podcast => {
    const update = updates.get(podcast.feed);
    if (!update) return podcast;
    const ids = new Set(podcast.episodes.map(episode => episode.id));
    const audio = new Set(podcast.episodes.map(episode => episode.audio));
    const incoming = update.episodes.filter(episode => {
      if (ids.has(episode.id) || audio.has(episode.audio)) return false;
      ids.add(episode.id);
      audio.add(episode.audio);
      return true;
    });
    const newIds = new Set(update.newIds);
    for (const episode of incoming) if (newIds.has(episode.id)) added.push(JSON.stringify([podcast.feed, episode.id]));
    return { ...podcast, episodes: [...incoming, ...podcast.episodes].sort((a, b) => b.date.localeCompare(a.date)).slice(0, 120) };
  });
  return { podcasts: merged, added };
}

export async function collectDailyNews(podcasts, previous, load = loadPodcast) {
  const known = mergeDailyNews(podcasts, previous).podcasts;
  const pending = new Map(previous.filter(update => podcasts.some(podcast => podcast.feed === update.feed)).map(update => [update.feed, update]));
  let index = 0;
  let count = 0;
  let checked = 0;
  await Promise.all(Array.from({ length: Math.min(3, known.length) }, async () => {
    while (index < known.length) {
      const current = known[index++];
      try {
        const fresh = await load(current);
        checked++;
        const ids = new Set(current.episodes.map(episode => episode.id));
        const audio = new Set(current.episodes.map(episode => episode.audio));
        const additions = fresh.episodes.filter(episode => !ids.has(episode.id) && !audio.has(episode.audio));
        const dated = additions.filter(episode => episode.date);
        if (current.episodes.length) count += dated.length;
        const older = pending.get(current.feed);
        const episodes = [...additions, ...(older?.episodes || [])].slice(0, 120);
        const newIds = new Set([...(older?.newIds || []), ...(current.episodes.length ? dated.map(episode => episode.id) : [])]);
        pending.set(current.feed, { feed: current.feed, checkedAt: Date.now(), episodes, newIds: episodes.filter(episode => newIds.has(episode.id)).map(episode => episode.id) });
      } catch { /* Leave this feed and its pending episodes intact. */ }
    }
  }));
  return { feeds: [...pending.values()], count, checked, total: known.length };
}

export const smartKey = 'podcast-smart-v1';

export function smartSettings() {
  const saved = JSON.parse(localStorage.getItem(smartKey) || '{}');
  return { wifiOnly: saved.wifiOnly !== false, rules: saved.rules || {} };
}

// Compare both GUID and audio. Never download an initial catalogue or an old backfill.
export function smartDownloads(library, podcast, incoming, settings, history, enqueue) {
  const rule = settings.rules[podcast.feed];
  if (!rule || !podcast.episodes.length) return [];
  const destination = library.playlists.find(list => list.id === rule.list);
  const known = new Set(podcast.episodes.flatMap(e => [e.id, e.audio]));
  const completed = new Set(history.filter(e => e.complete).flatMap(e => [e.key, e.audio]));
  const results = [];
  let slots = 500 - (destination?.entries.filter(e => !isLocalAudio(e)).length || 0);
  for (const e of incoming) {
    const key = JSON.stringify([podcast.feed, e.id]);
    if (!(Date.parse(e.date) >= rule.since) || known.has(e.id) || known.has(e.audio) || completed.has(key) || completed.has(e.audio)) continue;
    known.add(e.id);
    known.add(e.audio);
    const item = { key, list: rule.list };
    results.push(item);
    const duplicate = destination?.entries.some(entry => entry.key === key || entry.audio === e.audio);
    if (!destination || (!duplicate && slots <= 0)) {
      item.error = 'Revisa la playlist de destino de ' + podcast.title;
      continue;
    }
    try {
      const { audio, title, mime, date } = e;
      const reply = JSON.parse(enqueue(JSON.stringify({ key, audio, title, mime, date, podcast: podcast.title, wifiOnly: rule.wifiOnly ?? settings.wifiOnly })));
      if (!reply.ok) item.error = reply.error || 'No se pudo descargar ' + title;
      else if (!duplicate) slots--;
    } catch { item.error = 'No se pudo descargar ' + e.title; }
  }
  return results;
}

if (typeof window !== 'undefined' && window.PodcastNewsJob) {
  const job = window.PodcastNewsJob;
  const previous = JSON.parse(job.pending() || '{}');
  const library = readLibrary();
  collectDailyNews(library.podcasts, previous.feeds || [])
    .then(({ feeds, count, checked, total }) => {
      const settings = smartSettings();
      const history = JSON.parse(localStorage.getItem('podcast-listening-v1') || '[]');
      const downloads = [...(previous.downloads || [])];
      const known = mergeDailyNews(library.podcasts, previous.feeds || []).podcasts;
      for (const podcast of known) {
        const feed = feeds.find(update => update.feed === podcast.feed);
        if (feed) downloads.push(...smartDownloads(library, podcast, feed.episodes, settings, history, data => job.enqueue(data)));
      }
      job.finished(JSON.stringify({ id: String(Date.now()), feeds, downloads }), count, checked, total);
    })
    .catch(() => job.failed());
}
