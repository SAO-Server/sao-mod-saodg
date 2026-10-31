// priority: -50
// Full wallet transactions belong to the existing wallet owner, not the dungeon engine.
(function () {
  if (typeof saodg === 'undefined') return;
  var epoch = Number(saodg.generation());
  global.saoDungeonRegisterWalletPort = function (port, generation) {
    if (Number(generation) !== epoch || !port) throw Error('迷宫区钱包端口版本或注册代际无效');
    // ScriptBridge validates the stable port ID; use e.g. sao:pack_wallet_v1.
    // The object implements cn.saodg.api.RewardTransactionPort, including disk confirmation.
    // Do not substitute legacy coin NBT or the NPC questline's claim marker.
    saodg.wallet(port);
    global.saoWalletDungeonRegistration = {generation: epoch, port: port};
  };
  global.saoDungeonRegisterWalletAccess = function (access, generation) {
    if (Number(generation) !== epoch || !access || typeof access.balance !== 'function' || typeof access.maximum !== 'function' ||
        typeof access.apply !== 'function' || typeof access.diskBalance !== 'function' || typeof access.save !== 'function') {
      throw Error('迷宫区钱包所有者接口不完整或代际过期');
    }
    var port = saodg.walletAccess(String(access.id),
      function (player) { return Number(access.balance(player)); },
      function () { return Number(access.maximum()); },
      function (player, slots, dungeon, before, after) { access.apply(player, slots, dungeon, Number(before), Number(after)); },
      function (file) { return Number(access.diskBalance(file)); },
      function (player) { access.save(player); });
    global.saoWalletDungeonRegistration = {generation: epoch, port: port};
    return port;
  };
})();
