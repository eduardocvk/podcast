import test from 'node:test';
import assert from 'node:assert/strict';
import { CastAudio, castUrl } from '../docs/cast.js';

const episode = { title:'Capítulo', podcast:'Programa', audio:'https://publisher.test/audio.m4a?q=1', duration:340 };

function fixture() {
  const local = Object.assign(new EventTarget(), {
    currentTime:71, paused:false, pause() { this.paused = true; }, play() { this.paused = false; }
  });
  const errors = [], sent = [];
  const output = new CastAudio(local, () => {}, message => errors.push(message));
  const session = {
    addUpdateListener(fn) { this.update = fn; },
    stop(done) { this.stopped = true; done(); },
    loadMedia(request, done, failed) { sent.push({request,done,failed}); }
  };
  output.sdk = { requestSession: done => done(session), media: {
    MediaInfo: class { constructor(url,type) { this.contentId=url; this.contentType=type; } },
    LoadRequest: class { constructor(media) { this.media=media; } },
    MusicTrackMediaMetadata: class {}, SeekRequest: class {}
  }};
  const media = {
    playerState:'PLAYING', time:71, getEstimatedTime() { return this.time; },
    addUpdateListener(fn) { this.update=fn; }, removeUpdateListener() {},
    seek(request,done) { this.time=request.currentTime; done(); },
  };
  output.select(episode);
  return { local, output, session, sent, errors, media };
}

test('Cast entrega la posición y solo datos del episodio, acepta el mando y vuelve en pausa', t => {
  const { local, output, session, sent, media } = fixture();
  t.after(() => output.disconnect(false));
  output.choose();
  assert.ok(local.paused);
  const { request,done } = sent[0];
  assert.equal(request.currentTime,71);
  assert.equal(request.autoplay,true);
  assert.equal(request.media.contentType,'audio/mp4');
  assert.deepEqual(request.media.customData,{sender:'total-podcast-web'});
  done(media);
  assert.equal(output.paused,false);
  media.playerState='PAUSED';
  media.time=114;
  media.update(true);
  assert.equal(output.paused,true);
  assert.equal(output.currentTime,114);
  output.currentTime=144;
  session.update(false);
  assert.equal(local.currentTime,144);
  assert.ok(local.paused);
  assert.equal(session.stopped,undefined);
});

test('Cast ignora respuestas antiguas y solo termina una vez por final natural', t => {
  const { output, sent, media, session } = fixture();
  t.after(() => output.disconnect(false));
  let ended=0;
  output.addEventListener('ended',()=>ended++);
  output.choose();
  output.select({...episode,title:'Otro'});
  output.send(17,true);
  sent[0].failed();
  assert.equal(output.session,session);
  sent[1].done(media);
  media.idleReason='FINISHED';
  media.update(false);
  media.update(false);
  assert.equal(ended,1);
  output.choose();
  assert.ok(session.stopped);
});

test('Cast no envía archivos del teléfono ni direcciones con credenciales', () => {
  for (const url of ['blob:https://example.com/abc','http://example.test/a','https://podcast.local/local-audio/a','https://user:pass@example.com/']) {
    assert.equal(castUrl(url),null);
  }
  const {output,sent}=fixture();
  output.select({audio:'file:///private.mp3'});
  output.choose();
  assert.equal(sent.length,0);
});

test('Si falla la carga, conserva el punto en el ordenador', () => {
  const {output,local,sent,errors}=fixture();
  output.choose();
  sent[0].failed();
  assert.equal(local.currentTime,71);
  assert.ok(local.paused);
  assert.equal(output.session,null);
  assert.equal(errors.length,1);
});

test('Cast aplica la velocidad al cargar y al cambiarla sin perder la pausa ni el punto', async t => {
  const { output, sent, media } = fixture();
  t.after(() => output.disconnect(false));
  output.playbackRate = 1.2;
  output.choose();
  assert.equal(sent[0].request.playbackRate,1.2);
  sent[0].done(media);
  media.playerState = 'PAUSED';
  media.time = 95.25;
  media.update(true);
  output.playbackRate = 1.3;
  output.playbackRate = 1.4;
  await new Promise(resolve => setTimeout(resolve,550));
  assert.equal(sent.length,2);
  assert.equal(sent[1].request.playbackRate,1.4);
  assert.equal(sent[1].request.currentTime,95.25);
  assert.equal(sent[1].request.autoplay,false);
});
