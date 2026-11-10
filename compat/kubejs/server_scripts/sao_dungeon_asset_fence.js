// priority: -89
// Resolve the current owner at every query. Never cache CLEAR or mark another module's transaction complete.
(function () {
  global.saoDungeonExternalAssetsRegistration = false;
  if (typeof saodg === 'undefined') return;
  var cfg = JSON.parse(String(JsonIO.readString('kubejs/config/sao_dungeon_asset_fence.json')));
  if (!cfg || cfg.schema !== 1 || ['market', 'none', 'legacy_wallet'].indexOf(cfg.owner) < 0) throw Error('saodg.external_assets.config');
  var epoch = Number(saodg.generation()), owner = cfg.owner;
  global.saoDungeonExternalAssetsRegistration = {
    generation: epoch,
    status: function (player) {
      if (Number(saodg.generation()) !== epoch) return 'UNKNOWN';
      if (owner === 'none') {
        // Explicit isolated-world declaration, never an inference from a script that failed to load.
        return !global.saoMarket && typeof global.saoWalletTransact !== 'function' ? 'CLEAR' : 'UNKNOWN';
      }
      var wallet = global.saoWalletDungeonAccessRegistration, market = global.saoMarket;
      if (owner === 'legacy_wallet') {
        // Explicit old-pack owner: never infer this mode after a market registration failed.
        if (market || typeof global.saoWalletTransact !== 'function' || !wallet || Number(wallet.generation) !== epoch ||
            wallet.legacyProfile !== 'sao-server-0.7' || !wallet.access || wallet.access.id !== 'sao:pack_wallet_v1' ||
            typeof wallet.busy !== 'function' || typeof saodg.legacyWalletOnlyScope !== 'function') return 'UNKNOWN';
        try {
          if (saodg.legacyWalletOnlyScope(player) !== true) return 'UNKNOWN';
          var busy = wallet.busy(player);
          return busy === true ? 'BUSY' : busy === false ? 'CLEAR' : 'UNKNOWN';
        } catch (err) { return 'UNKNOWN'; }
      }
      if (!wallet || Number(wallet.generation) !== epoch || typeof wallet.busy !== 'function' ||
          !market || typeof market.assetFenceStatus !== 'function') return 'UNKNOWN';
      try {
        if (wallet.busy(player)) return 'BUSY';
        var status = String(market.assetFenceStatus(player));
        return status === 'CLEAR' || status === 'BUSY' ? status : 'UNKNOWN';
      } catch (err) { return 'UNKNOWN'; }
    }
  };
})();
