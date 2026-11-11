package cn.saodg.client.notice;

/** Only automatic dungeon events are rerouted; invitations, commands and recovery messages remain chat. */
public record NotificationPolicy(String group, String title, int color, int priority, boolean keepChat, boolean silent) {
    public static NotificationPolicy forKey(String key) {
        return switch (key) {
            case "saodg.encounter.fixed", "saodg.room.discovered", "saodg.lobby.ready", "saodg.lobby.changed" -> new NotificationPolicy("progress", "progress", 0x81CFED, 0, false, true);
            case "saodg.room.guide.entrance", "saodg.room.guide.combat", "saodg.room.guide.elite",
                 "saodg.room.guide.puzzle", "saodg.room.guide.math", "saodg.room.guide.safe",
                 "saodg.room.guide.outpost", "saodg.room.guide.enter" -> new NotificationPolicy("guide", "progress", 0xFFD779, 1, false, false);
            case "saodg.room.completed", "saodg.route.key_earned", "saodg.route.opened" -> new NotificationPolicy("progress", "clear", 0x86DBAE, 1, false, false);
            case "saodg.encounter.elite_round", "saodg.encounter.blood_round" -> new NotificationPolicy("battle", "battle", 0xF3BC77, 1, false, false);
            case "saodg.encounter.miniboss" -> new NotificationPolicy("miniboss", "battle", 0xF3BC77, 2, false, false);
            case "saodg.run.generating", "saodg.run.entered", "saodg.run.returned",
                 "saodg.lobby.created" -> new NotificationPolicy("progress", "system", 0x81CFED, 0, false, false);
            case "saodg.boss.ready" -> new NotificationPolicy("battle", "portal", 0xC6A1F1, 3, true, false);
            case "saodg.boss.started", "saodg.boss.native_started", "saodg.boss.intermission", "saodg.boss.final", "saodg.boss.resumed", "saodg.boss.seal" -> new NotificationPolicy("battle", "boss", 0xF3BC77, 3, true, false);
            case "saodg.run.member_died" -> new NotificationPolicy("member", "warning", 0xF08C8C, 3, true, false);
            case "saodg.run.aborted", "saodg.run.failed" -> new NotificationPolicy("result", "ended", 0xF08C8C, 3, true, false);
            case "saodg.settlement.begin" -> new NotificationPolicy("settlement", "complete", 0xF1D58B, 3, true, false);
            case "saodg.secret.found" -> new NotificationPolicy("progress", "secret", 0xBDA0ED, 1, false, false);
            case "saodg.secret.room_complete" -> new NotificationPolicy("secret", "secret", 0xBDA0ED, 2, true, false);
            case "saodg.event.pending" -> new NotificationPolicy("event", "event", 0xF1D58B, 2, true, false);
            case "saodg.event.completed" -> new NotificationPolicy("event_result", "event", 0x86DBAE, 2, true, false);
            case "saodg.event.fleet", "saodg.event.guard", "saodg.event.whisper" -> new NotificationPolicy("event", "event", 0xF1D58B, 1, true, false);
            default -> null;
        };
    }
}
