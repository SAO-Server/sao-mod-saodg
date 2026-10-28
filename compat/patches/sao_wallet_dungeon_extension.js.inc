
// SAODG wallet-owned transaction participant. Append inside the sao_wallet.js module.
// This is a new transaction boundary: it deliberately does not use saoWalletCommit's rollback-on-save path.
(function () {
  if (typeof saodg === 'undefined') return;
  var epoch = Number(saodg.generation());
  function readBalance(root) {
    if (root.contains('PlayerPersisted') && !root.contains('PlayerPersisted', 10)) throw Error('saodg.reward.conflict');
    var data = root.getCompound('PlayerPersisted');
    if (data.contains('sao_kol_balance') && !data.contains('sao_kol_balance', 3)) throw Error('saodg.reward.conflict');
    var value = Number(data.getInt('sao_kol_balance'));
    if (value < 0 || value > SAOWalletLimit) throw Error('saodg.reward.wallet_limit');
    return value;
  }
  global.saoWalletDungeonAccessRegistration = {
    generation: epoch,
    busy: function (player) { return Boolean(SAOWalletLocks[String(player.uuid)]); },
    access: {
      id: 'sao:pack_wallet_v1',
      maximum: function () { return SAOWalletLimit; },
      balance: function (player) {
        if (SAOWalletLocks[String(player.uuid)]) throw Error('saodg.reward.busy');
        return readBalance(player.getPersistentData());
      },
      apply: function (player, slots, dungeon, before, after) {
        var key = String(player.uuid);
        if (SAOWalletLocks[key]) throw Error('saodg.reward.busy');
        if (slots.size() !== 36 || !dungeon || !isFinite(before) || !isFinite(after) || Math.floor(after) !== after || after < 0 || after > SAOWalletLimit ||
            readBalance(player.getPersistentData()) !== before) throw Error('saodg.reward.conflict');
        SAOWalletLocks[key] = true;
        try {
          // All preflight and durable world intent are complete before this callback.
          // No save or external event is called between these memory writes.
          for (var i = 0; i < 36; i++) player.inventory.setStackInSlot(i, slots.get(i).copy());
          var data = saoWalletData(player);
          data.putInt('sao_kol_balance', after);
          // Java coordinator writes the dungeon receipt to ForgeData, separately from this wallet.
          player.getInventory().setChanged();
          SAOWalletStats.transactions++;
        } finally { delete SAOWalletLocks[key]; }
        // Do not roll back/reissue if a later player save is uncertain; SAODG holds the asset lease.
      },
      save: function (player) { saoWalletSave(player); },
      diskBalance: function (file) {
        if (file.contains('KubeJSPersistentData') && !file.contains('KubeJSPersistentData', 10)) throw Error('saodg.reward.conflict');
        return readBalance(file.getCompound('KubeJSPersistentData'));
      }
    }
  };
})();
