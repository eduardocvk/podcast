import test from 'node:test';
import assert from 'node:assert/strict';
import {startTime, shareData} from '../docs/share.js';

test('minutos acumulados, segundos exactos y límites al compartir',()=>{
  assert.equal(startTime('0','00',0),0);
  assert.equal(startTime('2','15',136),135);
  assert.equal(startTime('62','35',4000),3755);
  for (const [m,s] of [['2','15'],['1','60'],['','2'],['-1','50'],['2','1.5']])
    assert.equal(startTime(m,s,135),null);
});

test('el destinatario recibe solo los datos públicos y el minuto indicado',()=>{
  const publicData={title:'Prueba',podcast:'Programa',artwork:'',audio:'https://example.test/1.mp3'};
  const record={...publicData,key:'privado',position:42,playlistId:'familiar',complete:false,download:'archivo'};
  assert.deepEqual(shareData(record,135,210),{...publicData,start:135,duration:210});
});
