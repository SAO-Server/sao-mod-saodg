// Exact merged script callback ordering. Native membership and FTB hooks are a separate packTest fixture.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const [merged, pack] = process.argv.slice(2);
if (!merged || !pack) throw Error('Pass the verified merged profile directory and read-only source pack');
let callbacks = 0;
for (const filename of ['sao_battle_monitor.js', 'sao_boss_enrage.js', 'sao_combat_income.js', 'sao_boss_armor_drops.js', 'sao_quest_kill_history.js']) {
    const registered = [], noop = () => {};
    let allowed = false;
    function type() {}
    type.fromString = value => value;
    const world = { global: {}, Java: { loadClass(name) { return name === 'cn.saodg.api.SaodgApi' ? { countsForLegacyKills() { return allowed; } } : type; } },
        EntityEvents: { hurt(fn) { registered.push(fn); }, death(fn) { registered.push(fn); } },
        ServerEvents: new Proxy({}, { get() { return noop; } }), PlayerEvents: new Proxy({}, { get() { return noop; } }),
        JsonIO: { read(name) { const p = path.join(pack, name); return fs.existsSync(p) ? JSON.parse(fs.readFileSync(p, 'utf8')) : null; },
            readString(name) { const p = path.join(pack, name); return fs.existsSync(p) ? fs.readFileSync(p, 'utf8') : 'null'; }, write() { throw Error('Fixture cannot write pack data'); } },
        console: { info: noop, error: noop, warn: noop } };
    vm.createContext(world); vm.runInContext(fs.readFileSync(path.join(merged, 'kubejs/server_scripts', filename), 'utf8'), world);
    if (filename === 'sao_quest_kill_history.js') {
        let scheduled = 0, accesses = 0;
        const victim = new Proxy({}, { get() { accesses++; throw Error('Victim body reached'); } });
        const event = { entity: victim, source: { actual: { type: 'minecraft:player' } }, server: { scheduleInTicks() { scheduled++; } } };
        for (const fn of registered) { fn(event); }
        world.global.saoQuestRecordKill({}, victim, false, 0);
        assert.equal(scheduled, 0); assert.equal(accesses, 0, 'Frozen false rejects before scheduling and before direct history writes');
        allowed = true; for (const fn of registered) { fn(event); }
        assert.equal(scheduled, 1, 'Frozen true preserves original history scheduling');
        callbacks += registered.length; continue;
    }
    assert.ok(registered.length > 0);
    for (const fn of registered) {
        let body = 0, queries = 0;
        const victim = new Proxy({}, { get() { body++; throw Error('Body reached'); } });
        const event = { entity: victim, source: { actual: null }, server: {} };
        world.global.saoDungeonIsManaged = entity => { assert.equal(entity, victim); queries++; return true; };
        fn(event); assert.equal(queries, 1); assert.equal(body, 0, filename + ' must reject before legacy entity reads or writes');
        world.global.saoDungeonIsManaged = () => false;
        try { fn(event); } catch (error) { assert.match(String(error), /Body reached/); }
        assert.ok(body > 0, filename + ' must preserve the unmanaged callback body');
        body = 0; delete world.global.saoDungeonIsManaged;
        try { fn(event); } catch (error) { assert.match(String(error), /Body reached/); }
        assert.ok(body > 0, filename + ' must preserve optional-mod absence behavior');
        callbacks++;
    }
}
assert.equal(callbacks, 7);
console.log('Legacy entity guard PASS: seven actual merged callbacks, early rejection, ordinary/absent bridge fallthrough, history scheduling and direct-entry guard. Native identity and event outcomes require the pack fixture.');
