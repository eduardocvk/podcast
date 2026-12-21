import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import { runInNewContext } from 'node:vm';
import { applyGlobalSwipe, completesPlaylistSwipe, transferEpisodes } from '../docs/library.js';

test('exige un deslizamiento completo hacia cualquiera de los lados', () => {
  const row = { left: 10, right: 310, width: 300 };
  assert.equal(completesPlaylistSwipe(row, 160, 185), false);
  assert.equal(completesPlaylistSwipe(row, 160, 305), true);
  assert.equal(completesPlaylistSwipe(row, 160, 15), true);
  assert.equal(completesPlaylistSwipe(row, 47, 265), true);
  assert.equal(completesPlaylistSwipe(row, 296, 310), false);
});

test('mueve a Correr sin duplicar y quita de Global sin tocar otras listas', () => {
  const entry = { key: 'uno', audio: 'https://example.test/uno.mp3' };
  const duplicate = { ...entry, key: 'mismo-audio' };
  const second = { key: 'dos', audio: 'https://example.test/dos.mp3' };
  const global = { id: 'a', name: 'Global', entries: [entry, second] };
  const correr = { id: 'b', name: 'Correr', entries: [duplicate] };
  const other = { id: 'c', name: 'Otra', entries: [second] };
  const library = { playlists: [global, correr, other] };
  applyGlobalSwipe(library, 'a', 'uno', true);
  assert.deepEqual(global.entries, [second]);
  assert.deepEqual(correr.entries, [duplicate]);
  applyGlobalSwipe(library, 'a', 'dos', false);
  assert.deepEqual(global.entries, []);
  assert.deepEqual(other.entries, [second]);
  assert.throws(() => applyGlobalSwipe(library, 'c', 'dos', false), /Global/);
});

test('el gesto táctil continúa cuando un elemento de la tarjeta pierde la captura', () => {
  const source = readFileSync(new URL('../docs/app.js', import.meta.url), 'utf8');
  const gestureCode = source.slice(source.indexOf('function enableGlobalSwipe('), source.indexOf('function listView('));
  const listeners = new Map();
  const row = {
    childNodes: [],
    dataset: {},
    classList: { add() {}, toggle() {}, remove() {} },
    append() {},
    addEventListener(name, handler) { listeners.set(name, handler); },
    getBoundingClientRect: () => ({ left: 10, right: 310, width: 300 }),
    setPointerCapture() { assert.fail('El toque debe conservar la captura implícita'); },
  };
  const commits = [];
  runInNewContext(gestureCode + '\nenableGlobalSwipe(row, "global", "episodio");', {
    row, performance, completesPlaylistSwipe, selectedEpisodes: new Set(),
    element: () => ({ style: {}, append() {}, setAttribute() {} }),
    persist: task => task({}), render() {}, notice() {},
    applyGlobalSwipe: (_, listId, key, right) => commits.push([listId, key, right]),
  });
  const target = { closest: () => null };
  const event = { pointerId: 7, pointerType: 'touch', isPrimary: true, button: 0, target, clientX: 160, clientY: 100 };
  const send = (name, changes = {}) => listeners.get(name)({ ...event, ...changes });
  send('pointerdown');
  send('pointermove', { clientX: 305 });
  send('lostpointercapture');
  assert.equal(row.dataset.swipe, 'move');
  send('pointerup', { clientX: 305 });
  assert.deepEqual(commits, [['global', 'episodio', true]]);

  send('pointerdown');
  send('pointermove', { clientX: 15 });
  assert.equal(row.dataset.swipe, 'remove');
  send('pointerup', { clientX: 15 });
  assert.deepEqual(commits[1], ['global', 'episodio', false]);

  send('pointerdown');
  send('pointermove', { clientX: 15 });
  send('pointercancel');
  send('pointerup', { clientX: 15 });
  assert.equal(commits.length, 2);
});

test('añadir conserva el origen y mover no duplica el mismo audio', () => {
  const first = { key: 'a', audio: 'uno' }, second = { key: 'b', audio: 'dos' };
  const equivalent = { key: 'otra', audio: 'uno' };
  const from = { id: 'a', entries: [first, second] }, to = { id: 'b', entries: [equivalent] };
  const library = { playlists: [from, to] };
  transferEpisodes(library, 'a', 'b', ['b'], false);
  assert.deepEqual(from.entries, [first, second]);
  assert.deepEqual(to.entries, [equivalent, second]);
  transferEpisodes(library, 'a', 'b', ['a', 'b'], true);
  assert.deepEqual(from.entries, []);
  assert.deepEqual(to.entries, [equivalent, second]);
});

test('una lista llena o una selección obsoleta no quitan episodios de origen', () => {
  const from = { id: 'a', entries: [{key:'uno'}] }, to = { id: 'b', entries: Array.from({length:500}, (_, key) => ({key})) };
  const library = { playlists: [from, to] };
  assert.throws(() => transferEpisodes(library, 'a', 'b', ['uno'], true), /llena/);
  assert.throws(() => transferEpisodes(library, 'a', 'b', ['uno','dos'], true), /selección/);
  assert.equal(from.entries.length, 1);
  assert.equal(to.entries.length, 500);
});

for (const nested of [true, false]) test('arrastre continuo en ' + (nested ? 'panel' : 'página') + ' y cancelación', () => {
  const source = readFileSync(new URL('../docs/app.js', import.meta.url), 'utf8');
  const code = source.slice(source.indexOf('function enablePlaylistDrag('), source.indexOf('function enableGlobalSwipe('));
  const events = {}, drops = [];
  const handle = { style: {}, addEventListener(name, fn) { events[name] = fn; }, setPointerCapture() {} };
  const main = { scrollTop:0, scrollHeight:2100, clientHeight:600, getBoundingClientRect:()=>({top:0,bottom:600}) };
  const page = { ...main };
  const scroller = nested ? main : page;
  const parentElement = {};
  const rows = parentElement.children = Array.from({length:21}, (_,i) => ({
    parentElement, isConnected:true, style:{}, dataset:{episodeKey:String(i)},
    classList:{add(){},remove(){}},
    getBoundingClientRect:()=>({top:i*100-scroller.scrollTop, height:100, bottom:(i+1)*100-scroller.scrollTop}),
  }));
  const item = rows[0];
  let next, time = 0;
  runInNewContext(code + '\nenablePlaylistDrag(handle,item,key=>drops.push(key));', {
    handle,item,drops,$:()=>main,getComputedStyle:()=>({overflowY:nested?'auto':'visible'}),
    document:{scrollingElement:page,querySelectorAll:()=>[]},
    window:{innerHeight:600,addEventListener(){},removeEventListener(){}},
    requestAnimationFrame(fn){next=fn;return 1;},cancelAnimationFrame(){next=null;},
    performance:{now:()=>time},
  });
  const point = y=>({button:0,pointerId:1,clientY:y,preventDefault(){}});
  function second() { for(let i=0;i<50;i++) next(time+=20); }
  events.pointerdown(point(50));
  events.pointermove(point(600));
  second();
  assert.equal(scroller.scrollTop,180);
  assert.equal((nested?page:main).scrollTop,0);
  assert.equal(item.style.translate,'0 680px');
  events.pointermove(point(300));
  second();
  assert.equal(scroller.scrollTop,180);
  events.pointermove(point(38));
  second();
  assert.equal(scroller.scrollTop,90);
  events.pointermove(point(600));
  second();
  events.pointerup(point(600));
  assert.deepEqual(drops,['8']);
  assert.equal(next,null);
  assert.equal(item.style.translate,'');
  scroller.scrollTop=0;
  events.pointerdown(point(50));
  events.pointermove(point(599));
  second();
  events.pointercancel();
  assert.equal(next,null);
  assert.equal(drops.length,1);
});
