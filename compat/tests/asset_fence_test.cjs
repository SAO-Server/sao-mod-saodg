// Owner-query logic with fake reads; no real disk durability or Rhino/Forge proof.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const owner = '11111111-1111-1111-1111-111111111111';
const other = '22222222-2222-2222-2222-222222222222';
const transaction = '33333333-3333-3333-3333-333333333333';
const files = {};
let reads = 0;
function canonical(value) {
    if (value === null || typeof value !== 'object') return JSON.stringify(value);
    if (Array.isArray(value)) return '[' + value.map(canonical).join(',') + ']';
    return '{' + Object.keys(value).sort().map(key => JSON.stringify(key) + ':' + canonical(value[key])).join(',') + '}';
}
const context = { busy: false, building: false, PATH: 'primary', MIRROR: 'mirror', global: {}, canonical,
    read(key) { reads++; if (files[key] instanceof Error) throw files[key]; return structuredClone(files[key]); },
    UUID: { fromString(value) { if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value)) throw Error('invalid UUID'); return value.toLowerCase(); } }
};
vm.runInNewContext(fs.readFileSync(path.join(__dirname, '../patches/sao_market_asset_fence.js.inc'), 'utf8') + '\nglobal.status = assetFenceStatus;', context);
const status = (id = owner) => context.global.status({ uuid: id });
const empty = () => ({ schema: 2, revision: 1, orders: [], pending: {} });
const set = value => { files.primary = structuredClone(value); files.mirror = structuredClone(value); };
set(empty()); assert.equal(status(), 'CLEAR');
context.building = true; const oldReads = reads;
assert.equal(status(), 'BUSY'); assert.equal(reads, oldReads); context.building = false;
context.busy = true; assert.equal(status(), 'BUSY'); context.busy = false;
files.primary = null; assert.equal(status(), 'UNKNOWN');
files.mirror = null; assert.equal(status(), 'UNKNOWN');
set(empty()); files.mirror.revision++; assert.equal(status(), 'UNKNOWN');
set(empty()); files.primary = new Error('read failed'); assert.equal(status(), 'UNKNOWN');
const pending = empty();
pending.transaction = { id: transaction, accounts: [{ owner, balance: 100, saved: false, slots: Array(36).fill('{id:"minecraft:air",Count:0b}') }], next: { orders: [], pending: {} } };
set(pending); assert.equal(status(), 'BUSY'); assert.equal(status(other), 'CLEAR');
pending.transaction.accounts[0].saved = true; set(pending); assert.equal(status(), 'BUSY');
const badSlots = structuredClone(pending); badSlots.transaction.accounts[0].slots.pop(); set(badSlots); assert.equal(status(other), 'UNKNOWN');
const duplicate = structuredClone(pending); duplicate.transaction.accounts.push(structuredClone(duplicate.transaction.accounts[0])); set(duplicate); assert.equal(status(), 'UNKNOWN');
const badBalance = structuredClone(pending); badBalance.transaction.accounts[0].balance = '100'; set(badBalance); assert.equal(status(), 'UNKNOWN');
const badId = structuredClone(pending); badId.transaction.accounts[0].owner = 'not-a-uuid'; set(badId); assert.equal(status(other), 'UNKNOWN');
for (const invalid of [null, 0, false, []]) { const state = empty(); state.transaction = invalid; set(state); assert.equal(status(), 'UNKNOWN'); }
const metadata = structuredClone(pending); metadata.transaction.accounts = []; set(metadata); assert.equal(status(), 'CLEAR');

const registrationSource = fs.readFileSync(path.join(__dirname, '../kubejs/server_scripts/sao_dungeon_asset_fence.js'), 'utf8');
function registration(mode) {
    const world = { global: {}, epoch: 1, JsonIO: { readString() { return JSON.stringify({ schema: 1, owner: mode }); } } };
    world.saodg = { generation() { return world.epoch; } };
    vm.runInNewContext(registrationSource, world);
    return world;
}
const pack = registration('market');
const query = () => pack.global.saoDungeonExternalAssetsRegistration.status({});
assert.equal(query(), 'UNKNOWN'); // Missing owner is never inferred to mean no pending journal.
pack.global.saoWalletDungeonAccessRegistration = { generation: 1, busy() { return false; } };
pack.global.saoMarket = { assetFenceStatus() { return 'CLEAR'; } };
assert.equal(query(), 'CLEAR');
pack.global.saoWalletDungeonAccessRegistration.busy = () => true; assert.equal(query(), 'BUSY');
pack.global.saoWalletDungeonAccessRegistration.busy = () => false;
pack.global.saoMarket.assetFenceStatus = () => { throw Error('read failed'); }; assert.equal(query(), 'UNKNOWN');
pack.global.saoMarket.assetFenceStatus = () => 'CLEAR'; pack.epoch++; assert.equal(query(), 'UNKNOWN');
const isolated = registration('none'); assert.equal(isolated.global.saoDungeonExternalAssetsRegistration.status({}), 'CLEAR');
isolated.global.saoMarket = {}; assert.equal(isolated.global.saoDungeonExternalAssetsRegistration.status({}), 'UNKNOWN');
delete isolated.global.saoMarket; isolated.global.saoWalletTransact = () => {};
assert.equal(isolated.global.saoDungeonExternalAssetsRegistration.status({}), 'UNKNOWN');
assert.throws(() => registration('inferred-auto'));
const legacy = registration('legacy_wallet');
const legacyQuery = () => legacy.global.saoDungeonExternalAssetsRegistration.status({});
assert.equal(legacyQuery(), 'UNKNOWN');
legacy.global.saoWalletTransact = () => {};
legacy.global.saoWalletDungeonAccessRegistration = { generation: 1, legacyProfile: 'sao-server-0.7', access: { id: 'sao:pack_wallet_v1' }, busy() { return false; } };
assert.equal(legacyQuery(), 'UNKNOWN'); // An older runtime without history/directory evidence is insufficient.
legacy.saodg.legacyWalletOnlyScope = () => true; assert.equal(legacyQuery(), 'CLEAR');
legacy.saodg.legacyWalletOnlyScope = () => 'true'; assert.equal(legacyQuery(), 'UNKNOWN');
legacy.saodg.legacyWalletOnlyScope = () => false; assert.equal(legacyQuery(), 'UNKNOWN');
legacy.saodg.legacyWalletOnlyScope = () => { throw Error('unreadable history'); }; assert.equal(legacyQuery(), 'UNKNOWN');
legacy.saodg.legacyWalletOnlyScope = () => true;
legacy.global.saoWalletDungeonAccessRegistration.busy = () => true; assert.equal(legacyQuery(), 'BUSY');
legacy.global.saoWalletDungeonAccessRegistration.busy = () => 'false'; assert.equal(legacyQuery(), 'UNKNOWN');
legacy.global.saoWalletDungeonAccessRegistration.busy = () => false;
delete legacy.global.saoWalletDungeonAccessRegistration.legacyProfile; assert.equal(legacyQuery(), 'UNKNOWN');
legacy.global.saoWalletDungeonAccessRegistration.legacyProfile = 'sao-server-0.7';
legacy.global.saoMarket = {}; assert.equal(legacyQuery(), 'UNKNOWN'); delete legacy.global.saoMarket;
assert.equal(legacyQuery(), 'CLEAR'); legacy.epoch++; assert.equal(legacyQuery(), 'UNKNOWN');
process.stdout.write('SAODG asset fence logic fixtures passed; actual source merge, file I/O, Rhino and transaction failures remain separate.\n');
