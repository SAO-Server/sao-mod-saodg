// Exercise the actual legacy NPC script with the pinned real provider; Java GUI classes are stand-ins.
const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const path = require('node:path');
const provider = path.resolve(__dirname, '../legacy-ui/sao_ui_core.js');
const manifest = JSON.parse(fs.readFileSync(path.resolve(__dirname, '../legacy-ui/SOURCE.json')));
const npcFile = process.argv[2];
assert.ok(npcFile, 'Pass the pinned legacy sao_npc.js path');
const npcBytes = fs.readFileSync(npcFile);
assert.equal(crypto.createHash('sha256').update(npcBytes).digest('hex'), manifest.dependency_sha256);
const errors = [], opened = [], commands = [];
let transactionCalls = 0;
class ChestMenuData {
  constructor(player, title, rows) { Object.assign(this, { player, title, rows, slots: new Map() }); }
  getSlot() { return { resetClickHandlers() {} }; }
  button(x, y, item, title, callback) { this.slots.set(x + ',' + y, { item, title, callback }); }
}
class CustomChestMenu { constructor(id, gui) { this.gui = gui; } }
class SimpleMenuProvider { constructor(builder) { this.builder = builder; } }
function command(id) { return { id, children: [], executes(fn) { this.execute = fn; return this; }, then(child) { this.children.push(child); return this; } }; }
const inventory = { untouched: true };
const player = {
  getInventory: () => inventory,
  getPersistentData: () => ({ contains: () => true, getCompound: () => ({ contains: () => true, getInt: () => 123 }) }),
  openMenu: provider => opened.push(provider.builder(1, inventory, player).gui),
  tell() {}, closeContainer() {}, level: { isClientSide: () => false }
};
const merchant = { id: 'fixture', type: 'merchant', title: '测试商人', icon: 'minecraft:emerald', keys: ['测试商人'], trades: ['fixture_trade'], dialogue: [] };
const globals = {
  saoNPCRegistry: { npcs: [merchant], match: value => value === merchant.title ? merchant : null },
  saoWalletCatalog: { trades: { fixture_trade: { title: '测试商品', cost: 10, outputs: [{ id: 'minecraft:apple', count: 1 }] } } },
  saoWalletTransact() { transactionCalls++; }
};
const context = {
  global: globals, console: { info() {}, error: err => errors.push(String(err)) },
  Java: { loadClass: name => ({
    'dev.latvian.mods.kubejs.gui.chest.ChestMenuData': ChestMenuData,
    'dev.latvian.mods.kubejs.gui.chest.CustomChestMenu': CustomChestMenu,
    'net.minecraft.world.SimpleMenuProvider': SimpleMenuProvider
  })[name] },
  Text: { of: text => text, red: text => text }, Item: { of: (...args) => args },
  ServerEvents: { commandRegistry: fn => fn({ commands: { literal: command }, register: root => commands.push(root) }) }
};
vm.createContext(context);
vm.runInContext(fs.readFileSync(provider, 'utf8'), context, { filename: provider });
vm.runInContext(npcBytes.toString('utf8'), context, { filename: npcFile });
assert.equal(typeof globals.saoUI.routes.npc, 'function');
const npcCommand = commands[0].children.find(child => child.id === 'npc');
npcCommand.execute({ source: { getPlayer: () => player } });
assert.equal(opened.length, 1);
assert.equal(opened[0].rows, 6);
assert.equal(opened[0].playerSlots, true);
assert.equal(opened[0].capturedInventory, inventory);
assert.equal(globals.saoUI.balance(player), 123);
opened.at(-1).slots.get('1,1').callback(); // Directory -> merchant shelf.
opened.at(-1).slots.get('1,1').callback(); // Shelf -> confirmation.
assert.equal(transactionCalls, 0, 'Opening and browsing must not transact');
const confirm = opened.at(-1).slots.get('2,3').callback;
confirm(); confirm();
assert.equal(transactionCalls, 1, 'Actual NPC confirmation remains single-use and delegates to Wallet');
let canceled = false;
globals.saoNPCHandle({ getEntity: () => player, getTarget: () => ({ hasCustomName: () => true, getCustomName: () => ({ getString: () => merchant.title }) }),
  setCanceled: () => { canceled = true; }, getHand: () => 'MAIN_HAND' });
assert.ok(canceled);
assert.equal(errors.length, 0, errors.join('\n'));
assert.deepEqual(inventory, { untouched: true });
assert.equal(globals.saoUI.routes.hub, undefined, 'Missing feature pages must not be faked by the dependency repair');
console.log('PASS: real NPC registration, command route, inventory-preserving menu, wallet delegation, duplicate confirmation and entity routing');
