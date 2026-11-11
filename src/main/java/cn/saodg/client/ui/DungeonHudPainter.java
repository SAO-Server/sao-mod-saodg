package cn.saodg.client.ui;

import java.util.ArrayList;
import java.util.List;

/**
 * The dungeon HUD as one SAO card: phase on the band, the run's numbers as chips (room count with its progress track,
 * the run clock, the three key counts, deaths), then the room objective and the focus line; the room map in a framed
 * tile beside or under it, and the team rows when they are on. Every value is the HUD's own text, split on its " · ".
 * Pure: the client draws it on GuiSurface, the preview sheets on Java2D.
 */
public final class DungeonHudPainter {
    private DungeonHudPainter() {}

    public static final int CARD_W = 132, CARD_H = 82, HEADER = 13, GAP = 4, MAP_CELL = 10, MAP_TILE = MAP_CELL * 6 + 4, MEMBER_H = 17;
    public static final double MAP_SCALE_MIN = .75, MAP_SCALE_MAX = 1.25;
    /** Key chip accents: route (withered) keys, boss keys, secrets. */
    public static final int[] KEY_ACCENTS = {0xFFE0AA22, 0xFFE84F70, 0xFF8865B4};

    public record Member(String name, String detail, int detailColor, float share, boolean known) {}
    public record Data(String phase, boolean alert, String progress, float roomShare, long seconds, String keys, String deaths,
                       int deathCount, String objective, String focus, boolean map, List<Member> team) {}

    /** Eased bars and change flashes; one per HUD. */
    public static final class Motion {
        float rooms = -1; final float[] hp = {-1, -1, -1, -1};
        String keys = null; long keysAt = Long.MIN_VALUE / 2; int deaths = -1; long deathsAt = Long.MIN_VALUE / 2; long last;
        public void update(Data d, long now) {
            float dt = last == 0 ? 1 : Math.min(1, (now - last) / 220F); last = now;
            rooms = rooms < 0 ? d.roomShare() : rooms + (d.roomShare() - rooms) * dt;
            for (int i = 0; i < hp.length; i++) {
                float target = i < d.team().size() ? d.team().get(i).share() : 0;
                hp[i] = hp[i] < 0 ? target : hp[i] + (target - hp[i]) * dt;
            }
            if (keys != null && !keys.equals(d.keys())) { keysAt = now; } keys = d.keys();
            if (deaths >= 0 && deaths != d.deathCount()) { deathsAt = now; } deaths = d.deathCount();
        }
        /** A settled motion for still frames. */
        public static Motion still(Data d) { var m = new Motion(); m.update(d, 1); return m; }
        float flash(long at, long now) { long age = now - at; return age < 0 || age > 1600 ? 0 : 1 - age / 1600F; }
    }

    /** The map slider changes the map block only; non-finite or stale values fall back to its original size. */
    public static double normalizeMapScale(double scale) {
        return Double.isFinite(scale) ? Math.max(MAP_SCALE_MIN, Math.min(MAP_SCALE_MAX, scale)) : 1;
    }

    public static int scaledMapDimension(int base, double scale) {
        return Math.max(1, (int) Math.round(base * normalizeMapScale(scale)));
    }

    public static int mapTile(double scale) { return scaledMapDimension(MAP_TILE, scale); }

    public static int mapCell(double scale) { return Math.max(1, (mapTile(scale) - 4) / 6); }

    /** Block size {width, height} for the arrangement. */
    public static int[] size(boolean map, int members, boolean horizontal) {
        return size(map, members, horizontal, 1);
    }

    /** Block size {width, height} for the arrangement at the independent map size. */
    public static int[] size(boolean map, int members, boolean horizontal, double mapScale) {
        boolean side = horizontal && map;
        int tile = mapTile(mapScale);
        int w = side ? CARD_W + GAP + tile : CARD_W;
        int h = side ? Math.max(CARD_H, tile) : CARD_H + (map ? GAP + tile : 0);
        if (members > 0) { h += GAP + members * MEMBER_H; }
        return new int[] {w, h};
    }

    static List<String> parts(String text) {
        var out = new ArrayList<String>(); for (String part : text.split(" · ")) { if (!part.isBlank()) { out.add(part.trim()); } }
        if (out.isEmpty()) { out.add(text); } return out;
    }

    /** Paints at the origin with the original map size. */
    public static int[] paint(SaoSurface s, SaoPalette p, Data d, Motion m, boolean horizontal, long now) {
        return paint(s, p, d, m, horizontal, now, 1);
    }

    /**
     * Paints at the origin; returns where the room map goes {x, y, cell size}, or null without a map.
     * The fixed card text and team rows keep their dimensions while only the map tile follows {@code mapScale}.
     */
    public static int[] paint(SaoSurface s, SaoPalette p, Data d, Motion m, boolean horizontal, long now, double mapScale) {
        int members = Math.min(4, d.team().size());
        int[] size = size(d.map(), members, horizontal, mapScale);
        // ---- card ----
        SaoPainter.hudPlate(s, p, 0, 0, CARD_W, CARD_H, HEADER);
        if (d.alert()) { s.fill(0, 0, CARD_W, HEADER, SaoPalette.alpha(p.amber(), .10F + .16F * SaoPainter.pulse(now, 1400))); s.fill(0, 0, 1.5F, HEADER, p.amber()); }
        var phase = parts(d.phase()); float px = 6;
        String head = SaoPainter.fit(s, phase.get(0), CARD_W - 12); s.text(head, px, 3, p.hudInk()); px += s.textWidth(head);
        if (phase.size() > 1 && px + 14 < CARD_W - 6) {
            SaoPainter.diamond(s, px + 5, 6.5F, 2, p.amber()); px += 10;
            s.text(SaoPainter.fit(s, String.join(" · ", phase.subList(1, phase.size())), CARD_W - 6 - px), px, 3, p.hudQuiet());
        }
        // row 1: rooms with progress track, run clock
        var progress = parts(d.progress());
        String time = progress.size() > 1 ? progress.get(progress.size() - 1) : "";
        String rooms = progress.size() > 1 ? String.join(" · ", progress.subList(0, progress.size() - 1)) : progress.get(0);
        float timeW = time.isEmpty() ? 0 : s.textWidth(time) + 17;
        SaoPainter.progressChip(s, p, 5, 17, CARD_W - 10 - (timeW > 0 ? timeW + 3 : 0), SaoPainter.fit(s, rooms, CARD_W - 40 - timeW), m.rooms, 0xFF74B818);
        if (timeW > 0) {
            float tx = CARD_W - 5 - timeW; int plate = p.dark() ? 0x40FFFFFF : 0x8CFFFFFF;
            s.fill(tx, 17, tx + timeW, 17 + SaoPainter.CHIP_H, plate); s.fill(tx, 17, tx + 1.5F, 17 + SaoPainter.CHIP_H, p.ok());
            SaoPainter.clock(s, p, tx + 8, 17 + SaoPainter.CHIP_H / 2F, 3.6F, d.seconds());
            s.text(time, tx + 14, 19, p.hudInk());
        }
        // row 2: keys and secrets
        var keys = parts(d.keys()); float kx = 5, keyFlash = m.flash(m.keysAt, now);
        for (int i = 0; i < keys.size(); i++) {
            String label = keys.get(i); if (kx + s.textWidth(label) + 8 > CARD_W - 5) { label = SaoPainter.fit(s, label, CARD_W - 13 - kx); if (label.isEmpty()) { break; } }
            kx += SaoPainter.hudChip(s, p, kx, 31, label, KEY_ACCENTS[Math.min(i, KEY_ACCENTS.length - 1)], keyFlash) + 3;
        }
        // row 3: deaths
        SaoPainter.hudChip(s, p, 5, 45, SaoPainter.fit(s, d.deaths(), CARD_W - 18), d.deathCount() > 0 ? p.no() : p.rule(), m.flash(m.deathsAt, now));
        // objective, focus
        if (!d.objective().isEmpty()) {
            s.poly(p.amber(), 6, 60.5F, 6, 66.5F, 9.5F, 63.5F);
            SaoPainter.line(s, d.objective(), 12, 59, CARD_W - 18, p.hudText(0xDCEAF0));
        }
        if (!d.focus().isEmpty()) {
            float glow = SaoPainter.pulse(now, 1200);
            SaoPainter.diamond(s, 7.5F, 74.5F, 2.4F + glow * .8F, SaoPalette.alpha(p.amber(), .55F + .45F * glow));
            SaoPainter.line(s, d.focus(), 12, 71, CARD_W - 18, p.hudText(0xF0D693));
        }
        // ---- map tile ----
        int[] map = null;
        if (d.map()) {
            int tile = mapTile(mapScale);
            int mx = horizontal ? CARD_W + GAP : 0, my = horizontal ? 0 : CARD_H + GAP;
            s.fill(mx - 1, my, mx + tile + 1, my + tile + 1.2F, 0x18000000);
            s.fill(mx, my, mx + tile, my + tile, p.hudBody());
            SaoPainter.outline(s, mx, my, tile, tile, .5F, SaoPalette.alpha(p.rule(), .7F));
            int tick = SaoPalette.alpha(p.amber(), .7F + .3F * SaoPainter.pulse(now, 2400));
            s.fill(mx, my, mx + 6, my + 1, tick); s.fill(mx, my, mx + 1, my + 6, tick);
            s.fill(mx + tile - 6, my + tile - 1, mx + tile, my + tile, tick); s.fill(mx + tile - 1, my + tile - 6, mx + tile, my + tile, tick);
            map = new int[] {mx + 2, my + 2, mapCell(mapScale)};
        }
        // ---- team rows ----
        if (members > 0) {
            int ty = size[1] - members * MEMBER_H, tw = size[0];
            for (int i = 0; i < members; i++) {
                var member = d.team().get(i); int y = ty + i * MEMBER_H;
                s.fill(0, y, tw, y + MEMBER_H - 2, p.hudBody());
                s.fill(0, y, 1.5F, y + MEMBER_H - 2, member.detailColor() | 0xFF000000);
                float detailW = Math.min(s.textWidth(member.detail()), tw / 2F - 6);
                SaoPainter.line(s, member.name(), 5, y + 2, tw - 14 - detailW, p.hudInk());
                SaoPainter.line(s, member.detail(), tw - 5 - detailW, y + 2, detailW, p.hudText(member.detailColor()));
                SaoPainter.hpBar(s, 5, y + 11.5F, tw - 10, member.known() ? m.hp[i] : 0, SaoPalette.alpha(p.rule(), .55F));
            }
        }
        return map;
    }

    // ---- the notice card in the dock ----
    /** The card's default width: the HUD card's. Under a drawn HUD the card takes the HUD's own width. */
    public static final int NOTICE_W = CARD_W;
    /** Body inset and line pitch of the card. */
    public static final int NOTICE_PAD = 6, NOTICE_LINE = 12;
    public static int noticeHeight(int lines) { return noticeHeightFor(lines * NOTICE_LINE); }
    /** The card's height for a body of {@code body} units. */
    public static int noticeHeightFor(int body) { return HEADER + 4 + body + 3; }
    /** Units the card drops from while it fades in (it eases down from under the HUD's bottom edge). */
    public static final float NOTICE_DROP = 3;
    public static float noticeDrop(long age) { return (1 - Math.min(1, age / 180F)) * -NOTICE_DROP; }

    /** The SYSTEM card: one more block of the HUD column. */
    public static void notice(SaoSurface s, SaoPalette p, String heading, List<String> lines, int accent, float opacity, long age) {
        notice(s, p, NOTICE_W, heading, lines, accent, opacity, age, 0, 1, age);
    }
    /**
     * A long notice turns its pages over the card's life: one small diamond per page on the band's right end, the
     * current one in amber; a turned page's lines ease up into place ({@code pageAge}: ms since this page began).
     */
    public static void notice(SaoSurface s, SaoPalette p, float width, String heading, List<String> lines, int accent, float opacity, long age, int page, int pages, long pageAge) {
        float top = noticeFrame(s, p, width, noticeHeight(lines.size()), heading, accent, opacity, age, page, pages);
        float rise = page > 0 ? Math.max(0, 1 - pageAge / 160F) * 3 : 0;
        float lineAlpha = Math.max(.02F, opacity * (1 - rise / 4));
        for (int i = 0; i < lines.size(); i++) {
            s.text(lines.get(i), NOTICE_PAD, top + HEADER + 4 + i * NOTICE_LINE + rise, SaoPalette.alpha(p.hudText(0xDCEAF0), lineAlpha));
        }
    }
    /**
     * The card's plate in the HUD's own make: the HUD band and body, the band's left tick and header rule in the
     * notice's accent, the heading in HUD ink, page diamonds on the band's right. Returns the top of the plate (it
     * eases down from under the HUD while it fades in).
     */
    public static float noticeFrame(SaoSurface s, SaoPalette p, float width, float h, String heading, int accent, float opacity, long age, int page, int pages) {
        float top = noticeDrop(age);
        int tick = 0xFF000000 | accent;
        s.fill(-1, top, width + 1, top + h + 1.2F, SaoPalette.alpha(0x18000000, opacity));
        s.fill(0, top, width, top + HEADER, SaoPalette.alpha(p.hudBand(), opacity));
        s.fill(0, top + HEADER, width, top + h, SaoPalette.alpha(p.hudBody(), opacity));
        s.fill(0, top + HEADER, width, top + HEADER + .75F, SaoPalette.alpha(tick, .55F * opacity));
        float glow = SaoPainter.pulse(age, 900);
        s.fill(0, top, 1.5F, top + HEADER, SaoPalette.alpha(tick, opacity * (.75F + .25F * glow)));
        s.fill(0, top, width, top + .5F, SaoPalette.alpha(0xFFFFFFFF, (p.dark() ? .2F : .9F) * opacity));
        float marks = pages > 1 ? pages * 7 + 2 : 0;
        s.text(SaoPainter.fit(s, heading, width - 12 - marks), 6, top + 3, SaoPalette.alpha(p.hudInk(), Math.max(.02F, opacity)));
        for (int i = 0; pages > 1 && i < pages; i++) {
            float mx = width - 6 - (pages - 1 - i) * 7;
            SaoPainter.diamond(s, mx, top + 6.5F, i == page ? 2.4F : 1.8F, SaoPalette.alpha(i == page ? p.amber() : p.rule(), opacity * (i == page ? 1 : .7F)));
        }
        return top;
    }
}
