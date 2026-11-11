package cn.saodg.domain.exploration;

import cn.saodg.domain.layout.Layout;

/** Public next-step guidance only; never reveals puzzle answers or undiscovered coordinates. */
public final class RoomGuidance {
    public static String next(Layout.Kind kind, boolean cleared, boolean requiredEvent, boolean bossReady, boolean math) {
        if (requiredEvent) { return "saodg.room.guide.event"; }
        if (kind == Layout.Kind.OUTPOST && cleared && bossReady) { return "saodg.room.guide.portal"; }
        if (kind == Layout.Kind.ENTRANCE) { return "saodg.room.guide.entrance"; }
        if (kind == Layout.Kind.SAFE) { return "saodg.room.guide.safe"; }
        if (cleared) { return "saodg.room.guide.cleared"; }
        return switch (kind) {
            case COMBAT -> "saodg.room.guide.combat";
            case ELITE -> "saodg.room.guide.elite";
            case PUZZLE -> math ? "saodg.room.guide.math" : "saodg.room.guide.puzzle";
            case OUTPOST -> "saodg.room.guide.outpost";
            case BOSS -> "saodg.room.guide.boss";
            default -> "saodg.room.guide.entrance";
        };
    }
    private RoomGuidance() {}
}
