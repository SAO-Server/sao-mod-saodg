// priority: -40
// Server-specific unlock policy. No wallet, team, progression or inventory writes.
(function () {
  if (typeof saodg === 'undefined') return;
  var text = JsonIO.readString('kubejs/config/sao_dungeon.json');
  var config = text ? JSON.parse(String(text)) : {};
  var epoch = Number(saodg.generation());
  global.saoDungeonAdmissionRegistration = {
    generation: epoch,
    check: function (request) {
      if (config.schema_version !== 1 || config.enabled !== true) return 'saodg.integration.pack_disabled';
      if (!Array.isArray(config.allowed_dungeons) || config.allowed_dungeons.indexOf(String(request.dungeon())) < 0 ||
          !Array.isArray(config.allowed_difficulties) || config.allowed_difficulties.indexOf(String(request.difficulty())) < 0) {
        return 'saodg.integration.dungeon_locked';
      }
      if (config.require_sao_profile === true) {
        var minimum = Number(config.minimum_sao_level);
        if (config.minimum_sao_level === null || !isFinite(minimum) || minimum < 1 || Math.floor(minimum) !== minimum) return 'saodg.integration.unlock_not_configured';
        // Request retains its immutable snapshot; Rhino needs a public collection implementation.
        var members = new (Java.loadClass('java.util.ArrayList'))(request.members());
        for (var i = 0; i < members.size(); i++) {
          var profile = global.saodg.profile(String(members.get(i)));
          if (String(profile.getString('level_status')) !== 'KNOWN' || String(profile.getString('downed_status')) !== 'KNOWN') return 'saodg.integration.member_unavailable';
          if (profile.getBoolean('downed')) return 'saodg.integration.member_unavailable';
          if (Number(profile.getInt('level')) < minimum) return 'saodg.integration.level_locked';
        }
      }
      if (config.require_quest_admission === true) {
        var quests = global.saoDungeonQuestAdmissionRegistration;
        if (!quests || Number(quests.generation) !== epoch || typeof quests.check !== 'function') return 'saodg.integration.quests_not_ready';
        if (quests.check(request) !== true) return 'saodg.integration.quest_locked';
      }
      return '';
    }
  };
})();
