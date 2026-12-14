import assert from 'node:assert/strict';
import test from 'node:test';
import { collectDailyNews, mergeDailyNews, smartDownloads } from '../docs/daily-news.js';

const feed = 'https://example.test/rss';
const other = 'https://example.test/second';
const episode = (id, day, audio = id) => ({ id, date: `2026-12-0${day}T08:00:00Z`, audio: `https://example.test/${audio}.mp3` });
const old = episode('old', 1);
const fresh = episode('new', 2);

test('cuenta solo los nuevos, conserva el resultado pendiente y no lo vuelve a contar', async () => {
  const podcasts = [{ feed, title: 'Programa', episodes: [old] }, { feed: other, episodes: [old] }];
  const load = async podcast => {
    if (podcast.feed === other) throw Error('feed no disponible');
    return { episodes: [fresh, { ...old, id: 'mismo-audio' }] };
  };
  const first = await collectDailyNews(podcasts, [], load);
  assert.equal(first.count, 1);
  assert.equal(first.checked, 1);
  assert.equal(first.total, 2);
  const second = await collectDailyNews(podcasts, first.feeds, load);
  assert.equal(second.count, 0);
  const merged = mergeDailyNews(podcasts, second.feeds);
  assert.deepEqual(merged.podcasts[0].episodes, [fresh, old]);
  assert.deepEqual(merged.added, [JSON.stringify([feed, 'new'])]);
  assert.deepEqual(mergeDailyNews([], second.feeds).podcasts, []);
});

test('la primera consulta fija una referencia sin anunciar el catálogo antiguo', async () => {
  const podcasts = [{ feed, episodes: [] }];
  const first = await collectDailyNews(podcasts, [], async () => ({ episodes: [old] }));
  const second = await collectDailyNews(podcasts, first.feeds, async () => ({ episodes: [fresh, old] }));
  assert.equal(first.count, 0);
  assert.equal(second.count, 1);
  assert.deepEqual(mergeDailyNews(podcasts, second.feeds).added, [JSON.stringify([feed, 'new'])]);
});

const rules = { wifiOnly: true, rules: { [feed]: { list: 'run', since: Date.parse('2026-12-02T00:00:00Z') } } };
const library = { playlists: [{ id: 'run', entries: [] }] };
const show = { feed, title: 'Prueba', episodes: [old] };

test('descarga solo las novedades seleccionadas, sin catálogo antiguo ni audios repetidos o terminados', () => {
  const calls = [];
  const enqueue = raw => { calls.push(JSON.parse(raw)); return '{"ok":true}'; };
  const skipped = episode('listened', 3);
  const receipts = smartDownloads(library,show,[old, fresh, episode('other', 3, 'new'), skipped, episode('older',1)],
    rules,[{...skipped,complete:true}],enqueue);
  assert.deepEqual(receipts,[{ key: JSON.stringify([feed,'new']), list:'run' }]);
  assert.equal(calls[0].wifiOnly,true);
  assert.equal(calls[0].audio,fresh.audio);
  assert.deepEqual(smartDownloads(library,{...show,episodes:[]},[fresh],rules,[],enqueue),[]);
  assert.deepEqual(smartDownloads(library,{...show,feed:other},[fresh],rules,[],enqueue),[]);
  assert.equal(calls.length,1);
});

test('descarga inteligente respeta destino y comunica rechazos sin crear una entrada válida', () => {
  let calls = 0;
  const enqueue = () => { calls++; return '{"ok":false,"error":"Sin espacio"}'; };
  for (const playlists of [[],[{id:'run',entries:Array(500).fill(old)}]]) {
    assert.match(smartDownloads({playlists},show,[fresh],rules,[],enqueue)[0].error,/playlist/);
  }
  assert.equal(calls,0);
  assert.equal(smartDownloads(library,show,[fresh],rules,[],enqueue)[0].error,'Sin espacio');
  assert.equal(calls,1);
});

test('respeta la preferencia de red individual y hereda la anterior cuando no se ha cambiado', () => {
  for (const [wifiOnly,expected] of [[undefined,true],[false,false],[true,true]]) {
    const settings = { ...rules, rules: { [feed]: { ...rules.rules[feed], wifiOnly } } };
    const [item] = smartDownloads(library,show,[fresh],settings,[],raw => {
      assert.equal(JSON.parse(raw).wifiOnly,expected);
      return '{"ok":true}';
    });
    assert.equal(item.error,undefined);
  }
});
