// priority: -90
// Optional bindings. Resolve the current registrations at runtime, never a run's old closure.
(function () {
  var api = null;
  try { api = Java.loadClass('cn.saodg.api.SaodgApi'); } catch (ignored) {}
  global.saoDungeonIsManaged = function (entity) {
    if (!api || !entity) return false;
    try { return Boolean(api.isManaged(entity)); } catch (ignored) {}
    try { return Boolean(api.isManaged(entity.getMinecraftEntity())); } catch (ignored) { return false; }
  };
  global.saoDungeonCountsForLegacyKills = function (entity) {
    if (!api || !entity) return true;
    try { return Boolean(api.countsForLegacyKills(entity)); } catch (ignored) {}
    try { return Boolean(api.countsForLegacyKills(entity.getMinecraftEntity())); } catch (ignored) { return true; }
  };
  global.saoDungeonAssetFrozen = function (player) {
    if (!api || !player) return false;
    try { return Boolean(api.assetsFrozen(player)); } catch (ignored) {}
    try { return Boolean(api.assetsFrozen(player.getMinecraftEntity())); } catch (ignored) { return false; }
  };
  global.saoDungeonCanSupport = function (source, target) {
    if (!api || !source || !target) return false;
    try { return Boolean(api.canSupport(source, target)); } catch (ignored) {}
    try { return Boolean(api.canSupport(source.getMinecraftEntity(), target.getMinecraftEntity())); } catch (ignored) { return false; }
  };
  global.saoDungeonCanHarm = function (source, target) {
    if (!api || !source || !target) return false;
    try { return Boolean(api.canHarm(source, target)); } catch (ignored) {}
    try { return Boolean(api.canHarm(source.getMinecraftEntity(), target.getMinecraftEntity())); } catch (ignored) { return false; }
  };
  global.saoDungeonCanCast = function (source) {
    if (!api || !source) return false;
    try { return Boolean(api.canCast(source)); } catch (ignored) {}
    try { return Boolean(api.canCast(source.getMinecraftEntity())); } catch (ignored) { return false; }
  };
  if (typeof saodg === 'undefined') { global.saodg = false; return; }
  global.saodg = saodg;
  function install() {
    var current = global.saodg;
    if (!current) return;
    var epoch = Number(current.generation());
    if (Number(global.saoDungeonBridgeInstalledGeneration) === epoch) return;
    var assets = global.saoDungeonExternalAssetsRegistration;
    if (assets && Number(assets.generation) === epoch && typeof assets.status === 'function') {
      if (typeof current.externalAssets !== 'function') return;
      current.externalAssets(function (player) {
        var active = global.saoDungeonExternalAssetsRegistration;
        return active && Number(active.generation) === epoch && typeof active.status === 'function' ? String(active.status(player)) : 'UNKNOWN';
      });
    }
    var quests = global.saoDungeonQuestFactoryRegistration;
    if (quests && Number(quests.generation) === epoch && typeof quests.attach === 'function' && quests.attach(current) !== true) return;
    var admission = global.saoDungeonAdmissionRegistration;
    if (admission && Number(admission.generation) === epoch && typeof admission.check === 'function') {
      current.admission(function (request) {
        var active = global.saoDungeonAdmissionRegistration;
        return active && Number(active.generation) === epoch && typeof active.check === 'function'
          ? String(active.check(request)) : 'saodg.integration.scripts_not_ready';
      });
    }
    // The wallet owner must explicitly register a full RewardTransactionPort in this epoch.
    // Existing saoWalletTransact/questlineClaim receipts are deliberately not reused.
    var access = global.saoWalletDungeonAccessRegistration;
    if (access && Number(access.generation) === epoch && typeof global.saoDungeonRegisterWalletAccess === 'function') {
      global.saoDungeonRegisterWalletAccess(access.access, epoch);
    }
    var wallet = global.saoWalletDungeonRegistration;
    if (wallet && Number(wallet.generation) === epoch && wallet.port) current.wallet(wallet.port);
    var consumer = global.saoDungeonFactRegistration;
    if (consumer && Number(consumer.generation) === epoch && typeof consumer.accept === 'function') {
      current.facts(function (fact) {
        var active = global.saoDungeonFactRegistration;
        return Boolean(active && Number(active.generation) === epoch && typeof active.accept === 'function' && active.accept(fact) === true);
      });
    }
    current.finish();
    global.saoDungeonBridgeInstalledGeneration = epoch;
  }
  ServerEvents.loaded(function () { install(); });
  var retryTick = 0;
  ServerEvents.tick(function () { if ((retryTick++ % 20) === 0) install(); });
})();
