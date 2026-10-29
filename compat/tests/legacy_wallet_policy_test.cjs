// Exact merged legacy wallet policy check. Native save/receipt behavior is tested by the opt-in pack fixture.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const file = process.argv[2];
if (!file) throw Error('Pass the verified merged sao-server-0.7 wallet path');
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
assert.equal(world.global.saoWalletDungeonAccessRegistration.legacyProfile, 'sao-server-0.7');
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
assert.throws(() => world.saoWalletCommit(player, Array(36).fill({}), 0), /material changed/);
assert.equal(Object.keys(world.SAOWalletLocks).length, 0);
console.log('Legacy wallet policy PASS: seven frozen write paths, missing policy rejection, material trade and snapshot preservation, owner registration metadata. Native transactions remain a separate test.');
