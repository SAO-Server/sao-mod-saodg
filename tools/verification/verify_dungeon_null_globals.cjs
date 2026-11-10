const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const source = name => fs.readFileSync('compat/kubejs/server_scripts/sao_dungeon_' + name + '.js', 'utf8');
function fixture() {
  const values = {}, ticks = [], loaded = [];
  const global = new Proxy(values, {get(t,k) { const v=t[k]; if(v===null) throw Error('null unwrap'); return v; }});
  const c=vm.createContext({global, Java:{loadClass(){throw Error('optional class absent');}},
    ServerEvents:{loaded(fn){loaded.push(fn);},tick(fn){ticks.push(fn);}}});
  return {c,global,ticks,loaded};
}
let f=fixture(); vm.runInContext(source('bridge'),f.c); assert.equal(f.global.saodg,false); assert.equal(f.ticks.length,0);
f=fixture(); f.c.saodg={generation(){return 1;},finish(){this.finished=true;}};
f.c.JsonIO={readString(){throw Error('broken fence config');}};
assert.throws(()=>vm.runInContext(source('asset_fence'),f.c),/broken fence/);
assert.equal(f.global.saoDungeonExternalAssetsRegistration,false);
vm.runInContext(source('bridge'),f.c); f.loaded.forEach(fn=>fn());
for(let i=0;i<100;i++) f.ticks.forEach(fn=>fn());
assert.equal(f.c.saodg.finished,true);
f=fixture(); assert.throws(()=>vm.runInContext(source('materials'),f.c),/optional class/);
assert.equal(f.global.saoDungeonMaterials,false);
console.log('PASS: absent binding, failed fence/material initialization, and repeated bridge ticks avoid null unwrap');
