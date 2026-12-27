import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {randomUUID} from 'node:crypto';
import vm from 'node:vm';
import timing from '../kernel/runtime/skydive/timing.json' with {type:'json'};

// Load the same scripts in the same order as SkydiveCalls on Android.
test('two more commands use one screen capture and wait for distinct receipts', async () => {
  const sent = [], ended = [];
  let current, activations = 0;
  const host = vm.createContext({timing, randomUUID, takeMessage:() => current,
    sendMessage:s => sent.push(JSON.parse(s)), utf8Size:s => Buffer.byteLength(s),
    activate:() => activations++, endCall:failed => ended.push(failed),
    alarm:() => {}, cancelAlarm:() => {}});
  const code = ['commands','android','session','peer'].map(name =>
    readFileSync(new URL('../kernel/runtime/skydive/'+name+'.mjs', import.meta.url),'utf8')
      .replace(/^import .*$/gm,'').replace(/^export /gm,'')).join('\n');
  vm.runInContext('Promise.withResolvers = undefined',host);
  vm.runInContext(code,host);
  async function post(type,value) {
    current = JSON.stringify({type,value});
    host.pump();
    await new Promise(resolve => setImmediate(resolve));
  }
  const event = value => post('event',JSON.stringify(value));
  const accept = item => event({type:'input.accepted',delivery:'inference_transport',
    client_event_id:item.event_id,submission_id:item.submission_id});
  await post('start',{id:'one',task:'지도 열어'});
  await event({type:'session.created',session:{id:'one'}});
  await accept(sent[0]);
  await post('interrupt');
  await post('followUp','서울역 찾아');
  await post('followUp','경로 보여 줘');
  assert.equal(sent.length,2);
  await accept(sent[1]);
  await accept(sent[2]);
  assert.deepEqual(sent.map(x => x.text),['지도 열어','서울역 찾아','경로 보여 줘']);
  assert.ok(sent.every(x => x.type === 'input.text.append' && x.source === 'typed'));
  assert.equal(new Set(sent.map(x => x.submission_id)).size,3);
  assert.equal(activations,1);
  assert.deepEqual(ended,[]);
});
