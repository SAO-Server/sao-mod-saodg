package cn.saodg.client.combat;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.platform.forge.network.CombatEffect;

/**
 * The sign on a warning, so its answer can be read without telling colours apart: a shield can be blocked, arrows to both
 * sides have to be left, a bolt can be interrupted. Same glyphs as the SAO duel HUD. A shield or bolt stands upright for
 * whoever looks at it and is drawn out along the view like road markings; arrows are tied to the lane they lead out of.
 *
 * @param side where its middle lies in the attack's frame; the arrows are repeated on both sides
 * @param size half its height in blocks
 * @param upSide direction of its top in the attack's frame
 */
record WarningMark(CombatEffect.Answer answer, double side, double along, double size, double upSide, double upAlong) {
    static final double STRETCH = 1.55, GAP = 3.3;
    /** Closer than this a sign lies under the player's own feet, where nobody looks in a fight. */
    private static final double UNDERFOOT = 2.2, AHEAD = 3.6, SMALLER = .62;
    /** Quads as x and y of four corners, y up. The arrows point to the right. */
    private static final double[] SHIELD = {-.82, .78, -.09, .98, -.09, 0, -.82, 0, -.82, 0, -.09, 0, -.09, -1, -.54, -.56, .09, .98, .82, .78, .82, 0, .09, 0, .09, 0, .82, 0, .54, -.56, .09, -1};
    private static final double[] ARROWS = {-.95, .86, -.48, .86, .07, 0, -.40, 0, -.40, 0, .07, 0, -.48, -.86, -.95, -.86, -.07, .86, .40, .86, .95, 0, .48, 0, .48, 0, .95, 0, .40, -.86, -.07, -.86};
    private static final double[] BOLT = {.34, 1, -.66, -.14, 0, -.14, .10, .18, .66, .18, .10, .18, 0, -.14, -.34, -1};

    /** @param lookX level direction the player looks in, in the world */
    static WarningMark of(CombatEffect effect, double lookX, double lookZ) {
        var zone = effect.zone(); var answer = effect.answer(); double length = Math.hypot(lookX, lookZ); if (length < 1.0E-4) { lookX = -effect.facingX(); lookZ = -effect.facingZ(); length = 1; }
        double side = (lookZ * effect.facingX() - lookX * effect.facingZ()) / length, along = (lookX * effect.facingX() + lookZ * effect.facingZ()) / length;
        if (answer == CombatEffect.Answer.DODGE) { double size = zone.shape() == AttackZone.Shape.LANE ? zone.width() * .40 : zone.extent() * .12; return new WarningMark(answer, zone.shape() == AttackZone.Shape.LANE ? zone.width() * .52 : zone.extent() * .5, 0, size, 0, 1); }
        return switch (zone.shape()) {
            case CIRCLE -> new WarningMark(answer, 0, 0, Math.min(1.15, zone.extent() * .27), side, along);
            case CONE -> new WarningMark(answer, 0, zone.extent() * .62, Math.min(1.05, zone.extent() * .22), side, along);
            case LANE -> new WarningMark(answer, 0, zone.extent() * .5, Math.min(1, zone.width() * .58), side, along);
        };
    }
    WarningMark at(double[] place) { return new WarningMark(answer, place[0], place[1], place[2], upSide, upAlong); }
    /** Middle and size of the sign for someone at this place of the frame: its own, or in front of whoever stands on it and small enough to be seen whole from there. */
    double[] stand(AttackZone zone, double fromSide, double fromAlong) {
        double[] own = {side, along, size}; if (answer == CombatEffect.Answer.DODGE || Math.hypot(side - fromSide, along - fromAlong) >= UNDERFOOT) { return own; }
        for (double share = 1; share > .05; share -= .1) {
            double[] place = {side + (fromSide + upSide * AHEAD - side) * share, along + (fromAlong + upAlong * AHEAD - along) * share, size * SMALLER}; var moved = at(place); double[] glyph = glyph(); boolean inside = true;
            for (int i = 0; i < glyph.length && inside; i += 2) { double[] corner = moved.place(glyph[i], glyph[i + 1]); inside = zone.distance(corner[0], corner[1]) < -.05; }
            if (inside) { return place; }
        }
        return own;
    }
    /** Keep a nearby cone shield small enough to see the moving front around it.
     * Distance to the fixed sign, independent of camera turn. Leave room for its central seam at very close range. */
    WarningMark fitted(AttackZone zone, double distance, double projectionY) {
        if (answer != CombatEffect.Answer.BLOCK || zone.shape() != AttackZone.Shape.CONE || projectionY <= 0) { return this; }
        double limit = Math.max(.48 * size, .175 * distance / projectionY);
        return limit >= size ? this : new WarningMark(answer, side, along, limit, upSide, upAlong);
    }

    double[] glyph() { return switch (answer) { case BLOCK -> SHIELD; case DODGE -> ARROWS; case INTERRUPT -> BOLT; }; }
    /** A point of the glyph in the attack's frame. */
    double[] place(double x, double y) {
        double wide = x * size, high = y * size * (answer == CombatEffect.Answer.DODGE ? 1 : STRETCH); return new double[] {side + upAlong * wide + upSide * high, along - upSide * wide + upAlong * high};
    }
}
