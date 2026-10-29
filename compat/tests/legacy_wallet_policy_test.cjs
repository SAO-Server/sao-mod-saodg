// Exact merged legacy wallet policy check. Native save/receipt behavior is tested by the opt-in pack fixture.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const file = process.argv[2];
const profile = process.argv[3] || 'sao-server-0.7';
assert.ok(['sao-server-0.7', 'development', 'client'].includes(profile));
if (!file) throw Error('Pass a verified merged wallet path and its profile');
let frozen = true;
const world = { global: { saoWalletCatalog: { grants: {}, trades: {} }, saoDungeonAssetFrozen: () => frozen },
    saodg: { generation: () => 7 }, Java: { loadClass: () => function () {} }, console: { info() {} },
    ServerEvents: { commandRegistry() {}, tick() {} }, PlayerEvents: { loggedIn() {}, respawned() {}, loggedOut() {} } };
vm.createContext(world); vm.runInContext(fs.readFileSync(file, 'utf8'), world);
const player = { uuid: 'probe', getUUID() { return this.uuid; } };
for (const name of ['saoWalletArmorTransact', 'saoWalletCommit', 'saoWalletCreditCombat', 'saoWalletDeposit', 'saoWalletTransact', 'saoWalletGrant', 'saoWalletRecover']) {
    const fn = world[name] || world.global[name];
    assert.equal(typeof fn, 'function', name);
    assert.throws(() => fn(player), /资产保存待确认/, name + ' must reject before reading inventory, grants or mutable account state');
}
assert.equal(world.global.saoWalletDungeonAccessRegistration.generation, 7);
assert.equal(world.global.saoWalletDungeonAccessRegistration.access.id, 'sao:pack_wallet_v1');
assert.equal(world.global.saoWalletDungeonAccessRegistration.legacyProfile, profile === 'sao-server-0.7' ? 'sao-server-0.7' : undefined);
if (profile === 'development') {
    assert.throws(() => world.saoWalletBuyback(player, 'old-offer'), /资产保存待确认/, 'Buyback must reject before touching persisted offers');
}
if (profile === 'client') {
    const peer = { uuid: 'peer' }; let called = 0;
    const previousFence = world.global.saoDungeonAssetFrozen;
    world.global.saoDungeonAssetFrozen = player => player.uuid === peer.uuid;
    assert.equal(typeof world.global.saoWalletTradeGuard, 'function', 'Existing two-person trade API must survive module append');
    for (const order of [[player, peer], [peer, player]]) {
        assert.throws(() => world.global.saoWalletTradeGuard(order, () => { called++; }), /资产保存待确认/);
    }
    assert.equal(called, 0); assert.equal(Object.keys(world.SAOWalletLocks).length, 0);
    world.global.saoDungeonAssetFrozen = previousFence;
}
assert.equal(world.global.saoWalletDungeonAccessRegistration.busy(player), false);
world.SAOWalletLocks[String(player.uuid)] = true;
assert.equal(world.global.saoWalletDungeonAccessRegistration.busy(player), true);
delete world.SAOWalletLocks[String(player.uuid)];
assert.equal(world.global.saoWalletDungeonAccessRegistration.busy(player), false);
frozen = false;
assert.throws(() => world.saoWalletCoin({}), /policy_missing/);
assert.throws(() => world.saoWalletTransact(player, {}), /policy_missing/);
world.global.saoDungeonMaterials = { schema: 1, restricted(stack) { return stack.bound === true; }, assertTradeId(id) { if (id === 'saodg:seal_core') throw Error('material blocked'); }, assertPreserved() { throw Error('material changed'); } };
assert.equal(world.saoWalletCoin({ bound: true }), 0);
assert.equal(world.saoWalletMatches({ bound: true }, { id: 'saodg:seal_core' }), false);
assert.throws(() => world.saoWalletArmorTransact(player, { armor: 'saodg:seal_core' }), /material blocked/);
assert.throws(() => world.saoWalletTransact(player, { outputs: [{ id: 'saodg:seal_core' }] }), /material blocked/);
player.inventory = { getStackInSlot() { return { copy() { return {}; } }; } };
if (profile === 'development') { world.global.saoAssets = { snapshot() { return Array(36).fill({}); } }; }
assert.throws(() => world.saoWalletCommit(player, Array(36).fill({}), 0), /material changed/);
assert.equal(Object.keys(world.SAOWalletLocks).length, 0);
if (profile === 'client') {
    let callbacks = 0;
    assert.equal(world.global.saoWalletTradeGuard([player, { uuid: 'peer' }], () => { callbacks++; return 17; }), 17);
    assert.equal(callbacks, 1); assert.equal(Object.keys(world.SAOWalletLocks).length, 0);
}
console.log('Wallet policy PASS (' + profile + '): frozen writes, missing policy rejection, material preservation, registration and profile-specific APIs. Native transactions remain a separate test.');
