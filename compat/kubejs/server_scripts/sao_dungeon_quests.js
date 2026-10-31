// priority: -50
// Connection point for a server-owned FTB adapter. No invented task/reward/team IDs.
(function () {
  if (typeof saodg === 'undefined') return;
  var epoch = Number(saodg.generation());
  var encoded = JsonIO.readString('kubejs/config/sao_dungeon_quests.json');
  var config = encoded ? JSON.parse(String(encoded)) : {enabled: false};
  global.saoDungeonQuestFactoryRegistration = {
    generation: epoch,
    attach: function (current) {
      if (config.enabled !== true) return true;
      var receiver = current.connectFtb(JSON.stringify(config));
      if (!receiver) return false;
      global.saoDungeonQuestAdmissionRegistration = {
        generation: epoch,
        check: function (request) { return receiver.checkAdmission(request); }
      };
      global.saoDungeonFactRegistration = {
        generation: epoch,
        accept: function (fact) { return receiver.acceptFact(fact); }
      };
      return true;
    }
  };
  global.saoDungeonRegisterQuestPort = function (port, generation) {
    if (Number(generation) !== epoch || !port || typeof port.acceptFact !== 'function' || typeof port.checkAdmission !== 'function') {
      throw Error('迷宫区任务端口版本或注册代际无效');
    }
    global.saoDungeonQuestAdmissionRegistration = {
      generation: epoch,
      check: function (request) { return port.checkAdmission(request); }
    };
    global.saoDungeonFactRegistration = {
      generation: epoch,
      accept: function (fact) {
        // acceptFact MUST persist fact.id() deduplication, or set an idempotent target state.
        // Returning true acknowledges delivery; it must not mean only "scheduled later".
        return port.acceptFact(fact) === true;
      }
    };
    saodg.facts(function (fact) {
      var current = global.saoDungeonFactRegistration;
      return Boolean(current && Number(current.generation) === epoch && current.accept(fact) === true);
    });
  };
})();
