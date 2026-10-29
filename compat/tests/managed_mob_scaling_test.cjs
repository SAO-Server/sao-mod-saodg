// Execute the exact merged source, including its spawn callback and receipt logic.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const [script, pack] = process.argv.slice(2);
if (!script || !pack) throw Error('Pass a verified merged script and its read-only source pack');
const spawned = [];
const world = {
    global: {}, Java: { loadClass() { return {}; } },
    JsonIO: { read(file) { return JSON.parse(fs.readFileSync(path.join(pack, file), 'utf8')); } },
    EntityEvents: { spawned(fn) { spawned.push(fn); } },
    ServerEvents: { tick() {}, loaded() {} },
    console: { info() {}, error(message) { throw Error(message); } }
};
vm.createContext(world);
vm.runInContext(fs.readFileSync(script, 'utf8'), world);
function enemy() {
    const values = new Map();
    const data = {};
    for (const name of ['Boolean', 'Int', 'Double']) {
        data['get' + name] = key => values.get(key) || (name === 'Boolean' ? false : 0);
        data['put' + name] = (key, value) => values.set(key, value);
    }
    data.contains = key => values.has(key);
    const attributes = new Map();
    for (const [id, base] of [['max_health', 20], ['attack_damage', 3], ['movement_speed', .23], ['armor', 0]]) {
        const attr = { base, getValue() { return this.base; }, getBaseValue() { return this.base; }, setBaseValue(value) { this.base = value; } };
        attributes.set('minecraft:generic.' + id, attr);
    }
    return { type: 'minecraft:zombie', health: 20, level: { dimension: 'saodg:dungeon', isClientSide() { return false; } },
        isLiving() { return true; }, getPersistentData() { return data; }, getForgePersistentData() { return data; }, getAttribute(id) { return attributes.get(id); } };
}
let managed = true, queries = 0;
world.global.saoDungeonIsManaged = () => { queries++; return managed; };
const opaque = new Proxy({}, { get() { throw Error('Managed entity body reached'); } });
world.saoApplySoulEntity(opaque);
assert.equal(queries, 1);
const controlled = enemy();
spawned[0]({ entity: controlled });
world.saoApplySoulEntity(controlled);
assert.equal(controlled.health, 20);
assert.equal(controlled.getAttribute('minecraft:generic.max_health').base, 20);
assert.equal(controlled.getPersistentData().getBoolean('soulsBuffed'), false);
managed = false;
for (const bridgePresent of [true, false]) {
    if (!bridgePresent) delete world.global.saoDungeonIsManaged;
    const ordinary = enemy();
    const expected = 20 * world.mobCfgFor(ordinary).hp;
    spawned[0]({ entity: ordinary });
    world.saoApplySoulEntity(ordinary);
    assert.equal(ordinary.getAttribute('minecraft:generic.max_health').base, expected);
    assert.equal(ordinary.health, expected);
    assert.equal(ordinary.getPersistentData().getBoolean('soulsBuffed'), true);
}
if (fs.readFileSync(script, 'utf8').includes('saoArenaRun075')) {
    const arena = enemy(); arena.getPersistentData().putBoolean('saoArenaRun075', true);
    world.saoApplySoulEntity(arena);
    assert.equal(arena.getAttribute('minecraft:generic.max_health').base, 20, 'Existing client arena exclusion must survive the merge');
}
console.log('PASS: managed spawn/recheck unchanged; ordinary and absent-bridge scaling retained without compounding.');
