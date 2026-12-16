import assert from 'node:assert/strict';
import test from 'node:test';
import { saveLibrary } from '../docs/library.js';

test('el widget respeta la identidad del episodio y descarta portadas ambiguas', () => {
  const oldStorage = globalThis.localStorage;
  const oldWidgets = globalThis.PodcastWidgets;
  let saved;
  globalThis.localStorage = { setItem() {}, getItem: () => null };
  globalThis.PodcastWidgets = { savePlaylists: payload => { saved = JSON.parse(payload); } };
  const feedA = 'https://a.example.test/rss';
  const feedB = 'https://b.example.test/rss';
  const artA = 'https://a.example.test/cover.jpg';
  const artB = 'https://b.example.test/cover.jpg';
  const shared = 'https://cdn.example.test/shared.mp3';
  const unique = 'https://cdn.example.test/unique.mp3';
  try {
    saveLibrary({
      podcasts: [
        { feed: feedA, artwork: artA, episodes: [{ id: 'a', audio: shared, artwork: artA, duration: 123 }] },
        { feed: feedB, artwork: artB, episodes: [{ id: 'b', audio: shared }, { id: 'c', audio: unique }] },
      ],
      playlists: [{ id: 'global', name: 'Global', entries: [
        { key: JSON.stringify([feedA, 'a']), id: 'a', audio: shared, artwork: artB },
        { key: JSON.stringify([feedB, 'b']), id: 'b', audio: shared },
        { key: 'importado-compartido', audio: shared },
        { key: 'importado-unico', audio: unique },
        { key: 'sin-portada', audio: 'https://cdn.example.test/other.mp3' },
      ] }],
    });
    assert.equal(saved[0].entries[0].duration, 123);
    assert.equal(saved[0].entries[2].duration, undefined);
    assert.equal(saved[0].entries[2].speedFeed, undefined);
    assert.equal(saved[0].entries[3].speedFeed, feedB);
    assert.deepEqual(saved[0].entries.map(episode => episode.artwork), [artA, artB, '', artB, '']);
  } finally {
    globalThis.localStorage = oldStorage;
    globalThis.PodcastWidgets = oldWidgets;
  }
});
