const assert = require('node:assert/strict');
const H = require('../UI/history');
const minute=Date.parse('2026-12-23T10:00Z')/60000;
const sample=(total,minutes)=>({date:'2026-12-23',total,minutes});
const sleep=[{start:'2026-12-23T10:00Z',end:'2026-12-23T11:00Z',incomplete:false}];
const original={...H.empty(),steps:[sample(20,[[minute,5,5]])],sleep};
const other={...H.empty(),steps:[sample(12,[[minute,5,0],[minute+1,7,0]])],sleep};
const merged=H.merge(original,H.parse(JSON.stringify(other)));
assert.deepEqual(merged.steps,[sample(20,[[minute,5,0],[minute+1,7,0]])]);
assert.equal(merged.sleep.length,1);
assert.deepEqual(H.merge(merged,other),merged);
for(const bad of [sample(5,[[minute,6,0]]),sample(7,[[minute,1,4]]),sample(8,[[minute,2,0],[minute,1,0]])]) {
  assert.throws(()=>H.parse(JSON.stringify({...original,steps:[bad]})));
}
assert.equal(H.asleep([...sleep,{start:'2026-12-23T10:30Z',end:'2026-12-23T11:30Z'}],0,Infinity),90*60000);
process.env.TZ='America/New_York';
assert.equal(H.dayStart(H.shifted('2026-11-01',1))-H.dayStart('2026-11-01'),25*3600000);
console.log('Backup validation, idempotent restore, overlap union and DST passed.');
