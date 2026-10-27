package cn.saodg.application;

import cn.saodg.platform.forge.InstanceServiceDimension;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;

/** A synchronous native effect may use its proven field position instead of the caster's later room. */
public final class SkillAreaPolicy {
    public record Anchor(UUID run, String dimension, Vec3 position, int room) {
        public Anchor {
            if (run == null || dimension == null || position == null || room < 0 || room >= 36 || !finite(position)) { throw new IllegalArgumentException("invalid area origin"); }
        }
    }
    private static final class Frame {
        final ServerPlayer source;
        Anchor anchor;
        double radius = 64;
        Vec3 rangeCenter;
        boolean selected;
        boolean supportTargets;
        boolean released;
        boolean projectileFactory;
        Anchor projectileAnchor;
        Frame(ServerPlayer source) { this.source = source; }
    }
    private static final ThreadLocal<Deque<Frame>> FRAMES = ThreadLocal.withInitial(ArrayDeque::new);
    private static boolean finite(Vec3 point) { return Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z) && Math.abs(point.x) <= 30000000 && Math.abs(point.z) <= 30000000 && Math.abs(point.y) <= 2048; }
    private static Frame frame(Entity source) { var frame = FRAMES.get().peek(); return frame != null && frame.source == source ? frame : null; }
    public static boolean permitsNewAction(Entity source) {
        var frame = frame(source); if (frame == null || !frame.selected) { return true; }
        var service = InstanceService.find(frame.source.server);
        return frame.anchor != null && service != null && frame.anchor.run().equals(service.ownerOf(source))
                && frame.anchor.dimension().equals(source.level().dimension().location().toString());
    }
    public static void nativeCall(ServerPlayer source, Runnable nativeCall) {
        if (!source.server.isSameThread() || !source.level().dimension().equals(InstanceServiceDimension.KEY)) { nativeCall.run(); return; }
        var frames = FRAMES.get(); if (frames.size() >= 32) { throw new IllegalStateException("saodg.skill.area_depth"); }
        frames.push(new Frame(source));
        try { nativeCall.run(); } finally { frames.pop(); if (frames.isEmpty()) { FRAMES.remove(); } }
    }
    public static void projectileFactory(ServerPlayer source, Runnable nativeCall) {
        nativeCall(source, () -> {
            selectReleased(source, captureReleased(source, source.position()), false);
            var frame = frame(source); if (frame != null) { frame.projectileFactory = true; frame.projectileAnchor = frame.anchor; }
            nativeCall.run();
        });
    }
    public static Boolean projectileBirthPermission(Entity source) {
        var frame = frame(source); if (frame == null || !frame.projectileFactory) { return null; }
        return run(frame.source, frame.projectileAnchor, true) != null;
    }
    public static boolean releasedAction(Entity source) { var frame = frame(source); return frame != null && frame.selected && frame.released && run(frame.source, frame.anchor, true) != null; }
    private static InstanceService.RuntimeRun run(ServerPlayer source, Anchor anchor) {
        return run(source, anchor, false);
    }
    private static InstanceService.RuntimeRun run(ServerPlayer source, Anchor anchor, boolean released) {
        if (anchor == null || source.server.getPlayerList().getPlayer(source.getUUID()) != source || !source.server.isSameThread()
                || !source.level().dimension().location().toString().equals(anchor.dimension())) { return null; }
        var service = InstanceService.find(source.server); var run = service == null ? null : service.run(service.ownerOf(source));
        if (run == null || run.layout == null || !service.healthy() || !run.record.id.equals(anchor.run()) || !run.record.phase.isCombatTimed()
                || run.record.eliminated.contains(source.getUUID()) || !source.isAlive() || source.isSpectator()
                || (released ? !service.profiles().downed(source.getUUID()).known() : !service.canAct(source.getUUID())) || !service.encounters().legalPosition(run, source)) { return null; }
        var room = service.encounters().roomAt(run, BlockPos.containing(anchor.position()));
        if (room != null && run.record.phase == cn.saodg.domain.run.RunPhase.BOSS_ACTIVE && room.kind() != cn.saodg.domain.layout.Layout.Kind.BOSS) { return null; }
        return room != null && room.index() == anchor.room() ? run : null;
    }
    private static boolean path(InstanceService service, InstanceService.RuntimeRun run, Vec3 from, int previous, Vec3 to) {
        if (!finite(to) || from.distanceToSqr(to) > 64 * 64) { return false; }
        int steps = Math.max(1, (int) Math.ceil(from.distanceTo(to) * 2));
        for (int index = 0; index <= steps; index++) {
            var point = BlockPos.containing(from.lerp(to, index / (double) steps)); var room = service.encounters().roomAt(run, point);
            if (!service.inside(run, point) || room == null || !service.encounters().canMoveBetween(run, previous, room.index())) { return false; }
            previous = room.index();
        }
        return true;
    }
    public static Anchor capture(ServerPlayer source, Vec3 position) {
        return capture(source, position, false);
    }
    public static Anchor captureReleased(ServerPlayer source, Vec3 position) {
        return capture(source, position, true);
    }
    private static Anchor capture(ServerPlayer source, Vec3 position, boolean released) {
        if (!finite(position) || !source.server.isSameThread()) { return null; }
        var service = InstanceService.find(source.server); var run = service == null ? null : service.run(service.ownerOf(source));
        if (run == null || run.layout == null || !service.encounters().legalPosition(run, source)) { return null; }
        var room = service.encounters().roomAt(run, BlockPos.containing(position));
        var initial = service.encounters().roomAt(run, source.blockPosition()); if (room == null || initial == null) { return null; }
        var anchor = new Anchor(run.record.id, source.level().dimension().location().toString(), position, room.index());
        return run(source, anchor, released) != null && path(service, run, source.position(), initial.index(), position) ? anchor : null;
    }
    public static Anchor captureContact(ServerPlayer source, Vec3 position) {
        var anchor = capture(source, position); if (anchor != null || !finite(position)) { return anchor; }
        // A block face may sit exactly on a closed room boundary. Keep the field on the caster's side of that face.
        return capture(source, position.add(source.getEyePosition().subtract(position).normalize().scale(.0001)));
    }
    public static boolean usable(ServerPlayer source, Anchor anchor) { return run(source, anchor) != null; }
    public static boolean usableReleased(ServerPlayer source, Anchor anchor) { return run(source, anchor, true) != null; }
    public static void select(ServerPlayer source, Anchor anchor) {
        select(source, anchor, false);
    }
    public static void select(ServerPlayer source, Anchor anchor, boolean supportTargets) {
        var frame = frame(source); if (frame == null) { return; }
        frame.selected = true; frame.anchor = anchor; frame.radius = 64; frame.rangeCenter = anchor == null ? null : anchor.position(); frame.supportTargets = supportTargets; frame.released = false;
    }
    public static void selectReleased(ServerPlayer source, Anchor anchor, boolean supportTargets) {
        select(source, anchor, supportTargets); var frame = frame(source); if (frame != null) { frame.released = true; }
    }
    public static void reset(ServerPlayer source) { var frame = frame(source); if (frame != null) { frame.selected = false; frame.anchor = null; frame.released = false; frame.supportTargets = false; } }
    public static void query(ServerPlayer source, Vec3 center, double radius) {
        var frame = frame(source); if (frame == null || !frame.selected) { return; }
        if (frame.anchor == null || !finite(center) || frame.anchor.position().distanceToSqr(center) > .000001 || !Double.isFinite(radius) || radius < 0 || radius > 64) { frame.anchor = null; return; }
        frame.radius = radius; frame.rangeCenter = center;
    }
    /** Null preserves the ordinary permission path; false is a selected field that has no permission. */
    public static Boolean permission(Entity source, Entity target) {
        var frame = frame(source); if (frame == null || !frame.selected) { return null; }
        var service = InstanceService.find(frame.source.server); var run = run(frame.source, frame.anchor, frame.released);
        if (run == null || target == null || target.level() != source.level() || !target.isAlive() || !run.record.id.equals(service.ownerOf(target))) { return false; }
        // Friendly targets require an explicit support field; damage entry points still enforce the instance PvP rule.
        if (service.contributingPlayer(target) != null && !frame.supportTargets) { return null; }
        return service.encounters().legalPosition(run, target) && frame.rangeCenter.distanceToSqr(target.position()) <= frame.radius * frame.radius + .000001
                && path(service, run, frame.anchor.position(), frame.anchor.room(), target.position());
    }
    private SkillAreaPolicy() {}
}
