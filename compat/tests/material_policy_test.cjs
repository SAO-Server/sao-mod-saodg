// Authored for later verification; not a Rhino/Forge or multiplayer integration test.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');

class Tag {
    constructor(value = {}) { this.value = value; }
    getString(key) { return String(this.value[key] || ''); }
    toString() { return JSON.stringify(this.value); }
}
class Stack {
    constructor(id, count = 1, data = {}) { this.id = id; this.count = count; this.data = structuredClone(data); }
    isEmpty() { return this.id === 'minecraft:air' || this.count === 0; }
    getCount() { return this.count; }
    setCount(value) { this.count = value; }
    copy() { return new Stack(this.id, this.count, this.data); }
    save() { return new Tag({ id: this.id, Count: this.count, ...this.data }); }
}
const context = { global: {}, JsonIO: { readString() { return fs.readFileSync(path.join(__dirname, '../kubejs/config/sao_dungeon_materials_zh_cn.json'), 'utf8'); } }, Java: { loadClass(name) {
    if (name === 'net.minecraft.nbt.CompoundTag') return Tag;
    if (name === 'net.minecraft.nbt.TagParser') return { parseTag(value) { return new Tag(JSON.parse(value)); } };
    throw Error('Unexpected Java dependency: ' + name);
} } };
vm.runInNewContext(fs.readFileSync(path.join(__dirname, '../kubejs/server_scripts/sao_dungeon_materials.js'), 'utf8'), context);
const policy = context.global.saoDungeonMaterials;
const material = (owner = 'original') => new Stack('saodg:ruins_fragment', 6, { tag: { saodg_bound_material: { schema: 1, owner } }, ForgeCaps: { fixture: { value: 7 } } });
const slots = (...items) => Array.from({ length: 36 }, (_, i) => items[i] || new Stack('minecraft:air', 0));
const pack = stack => String(stack.save());
const emptyMarket = () => ({ orders: [], pending: {} });

assert.equal(policy.restricted(material()), true);
assert.equal(policy.restricted(new Stack('saodg:seal_core')), true); // Missing/foreign ownership never makes it ordinary.
assert.equal(policy.restricted(new Stack('minecraft:diamond', 1, { tag: { saodg_bound_material: {} } })), false);
assert.throws(() => policy.assertOrdinary(material()));
assert.throws(() => policy.assertOrdinarySerialized(pack(material())));
policy.assertOrdinary(new Stack('minecraft:stone'));
policy.assertOrdinarySerialized(pack(new Stack('minecraft:stone')));
assert.throws(() => policy.assertOrdinarySerialized('{bad-tag'));

const before = slots(material(), new Stack('minecraft:stone', 4));
const splitA = material(), splitB = material(); splitA.setCount(2); splitB.setCount(4);
policy.assertPreserved(before, slots(new Stack('minecraft:diamond', 2), splitA, splitB));
policy.assertPreserved(slots(material('foreign')), slots(material('foreign'))); // Preserve, never adopt or destroy foreign items.
assert.throws(() => policy.assertPreserved(before, slots()));
assert.throws(() => policy.assertPreserved(slots(), before));
assert.throws(() => policy.assertPreserved(before, slots(material('another-owner'))));
const tampered = material(); tampered.data.ForgeCaps.fixture.value = 8;
assert.throws(() => policy.assertPreserved(before, slots(tampered)));
assert.throws(() => policy.assertPreserved(before, before.slice(0, 35)));

const ordinaryOrder = { id: 'normal', itemId: 'minecraft:stone', count: 1 };
const blockedOrder = { id: 'held', itemId: 'saodg:ruins_fragment', stacks: [pack(material())], price: 20 };
assert.equal(policy.restrictedOrder(blockedOrder), true);
assert.equal(policy.restrictedOrder({ id: 'legacy', itemId: 'saodg:seal_core' }), true);
assert.equal(policy.restrictedOrder({ id: 'template', template: pack(material()) }), true);
assert.equal(policy.restrictedOrder(ordinaryOrder), false);
policy.assertMarketPreserved(emptyMarket(), { orders: [ordinaryOrder], pending: { owner: { money: 20, stacks: [] } } });
assert.throws(() => policy.assertMarketPreserved(emptyMarket(), { orders: [blockedOrder], pending: {} }));
const held = { orders: [blockedOrder], pending: { original: { money: 0, stacks: [pack(material())] } } };
policy.assertMarketPreserved(held, { orders: [ordinaryOrder, structuredClone(blockedOrder)], pending: { original: { money: 10, stacks: [pack(material())] } } });
assert.throws(() => policy.assertMarketPreserved(held, emptyMarket()));
const bid = structuredClone(held); bid.orders[0].bid = 30;
assert.throws(() => policy.assertMarketPreserved(held, bid));
const moved = structuredClone(held); moved.pending.foreign = moved.pending.original; delete moved.pending.original;
assert.throws(() => policy.assertMarketPreserved(held, moved));
const claimed = structuredClone(held); claimed.pending.original.stacks = [];
assert.throws(() => policy.assertMarketPreserved(held, claimed));
const oldPurchase = { orders: [blockedOrder], pending: {} };
const settlement = { orders: [], pending: { seller: { money: 20, stacks: [] }, buyer: { money: 0, stacks: [pack(material())] } } };
assert.throws(() => policy.assertMarketPreserved(oldPurchase, settlement));
process.stdout.write('SAODG material policy logic fixtures passed; real SNBT/Rhino/market persistence remain separate.\n');
