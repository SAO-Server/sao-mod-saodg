// priority: 97
// Additional trade constraints for SAODG's own materials. Never grants an asset operation permission.
(function () {
  global.saoDungeonMaterials = false;
  var Tag = Java.loadClass('net.minecraft.nbt.CompoundTag');
  var Parser = Java.loadClass('net.minecraft.nbt.TagParser');
  var IDS = ['saodg:ruins_fragment', 'saodg:seal_core'];
  var messages = JSON.parse(String(JsonIO.readString('kubejs/config/sao_dungeon_materials_zh_cn.json')));
  if (!messages || typeof messages !== 'object' || Array.isArray(messages)) throw Error('saodg.material.messages_missing');
  function fail(key) { throw Error(messages[key] || key); }
  function restrictedId(value) { return IDS.indexOf(String(value)) >= 0; }
  function assertTradeId(value) { if (restrictedId(value)) fail('saodg.material.ordinary_trade'); }
  function restricted(stack) {
    if (!stack || typeof stack.isEmpty !== 'function') fail('saodg.material.invalid_stack');
    if (stack.isEmpty()) return false;
    // Inspect serialized registry ID: this also works with native ItemStack objects without a Rhino .id property.
    return restrictedId(stack.save(new Tag()).getString('id'));
  }
  function serializedRestricted(value) {
    // Inspect the ID before ItemStack.of can turn an unavailable item into air.
    return restrictedId(Parser.parseTag(String(value)).getString('id'));
  }
  function assertOrdinary(stack) {
    if (restricted(stack)) fail('saodg.material.ordinary_trade');
  }
  function assertOrdinarySerialized(value) {
    if (serializedRestricted(value)) fail('saodg.material.escrow_trade');
  }
  function materialCounts(slots) {
    if (!Array.isArray(slots) || slots.length !== 36) fail('saodg.material.invalid_snapshot');
    var counts = {};
    slots.forEach(function (stack) {
      if (!restricted(stack)) return;
      var n = Number(stack.getCount());
      if (!isFinite(n) || n <= 0 || Math.floor(n) !== n || n > 2000000000) fail('saodg.material.invalid_count');
      var unit = stack.copy(); unit.setCount(1);
      var key = String(unit.save(new Tag())); // Full NBT/capabilities and owner, never just item ID.
      counts[key] = (counts[key] || 0) + n;
    });
    return counts;
  }
  function assertPreserved(before, after) {
    var a = materialCounts(before), b = materialCounts(after), keys = Object.keys(a);
    if (keys.length !== Object.keys(b).length || keys.some(function (key) { return a[key] !== b[key]; })) {
      fail('saodg.material.modified_inventory');
    }
  }
  function blockedOrder(order) {
    if (restrictedId(order.itemId)) return true;
    if (order.template && serializedRestricted(order.template)) return true;
    return (order.stacks || []).some(serializedRestricted);
  }
  function protectedMarketState(store) {
    var result = { orders: [], pending: [] };
    // Existing anomalous escrow is immutable here. Resolving it requires an audited owner recovery, never sale/expiry.
    store.orders.forEach(function (order) { if (blockedOrder(order)) result.orders.push(JSON.stringify(order)); });
    Object.keys(store.pending).sort().forEach(function (owner) {
      var restrictedItems = (store.pending[owner].stacks || []).filter(serializedRestricted);
      if (restrictedItems.length) result.pending.push([owner, restrictedItems]);
    });
    result.orders.sort();
    return JSON.stringify(result);
  }
  function assertMarketPreserved(before, after) {
    if (protectedMarketState(before) !== protectedMarketState(after)) {
      fail('saodg.material.modified_escrow');
    }
  }
  global.saoDungeonMaterials = {
    schema: 1, restrictedId: restrictedId, restricted: restricted, assertOrdinary: assertOrdinary,
    assertOrdinarySerialized: assertOrdinarySerialized, assertPreserved: assertPreserved,
    assertMarketPreserved: assertMarketPreserved, restrictedOrder: blockedOrder, assertTradeId: assertTradeId, fail: fail
  };
})();
