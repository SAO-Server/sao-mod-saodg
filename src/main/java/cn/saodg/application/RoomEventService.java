package cn.saodg.application;
import cn.saodg.domain.exploration.RoomEvent;
import cn.saodg.domain.layout.Layout;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.*;
import java.io.IOException;
import java.util.*;

public final class RoomEventService {
    private record Boon(UUID run, ServerPlayer player, MobEffectInstance effect, int duration) {}
    private final InstanceService instances;
    private final MinecraftServer server;
    private final AdventureEventService adventures;
    private final List<Boon> boons = new ArrayList<>();
    public RoomEventService(MinecraftServer server, InstanceService instances) { this.server = server; this.instances = instances; this.adventures = new AdventureEventService(server, instances, this); }
    private boolean eligible(InstanceService.RuntimeRun run, int room) {
        return server.isSameThread() && instances.healthy() && run != null && instances.run(run.record.id) == run
                && run.record.phase.isCombatTimed() && run.record.phase != cn.saodg.domain.run.RunPhase.BOSS_ACTIVE
                && run.layout != null && room >= 0 && room < run.layout.rooms().size()
                && Set.of(Layout.Kind.COMBAT, Layout.Kind.ELITE, Layout.Kind.PUZZLE).contains(run.layout.rooms().get(room).kind());
    }
    public boolean beforeClear(InstanceService.RuntimeRun run, int room) throws IOException {
        if (!run.record.interactiveEvents || !eligible(run, room)) { return true; }
        if (!run.record.roomEvents.containsKey(room)) {
            var definition = run.snapshot.rooms().get(run.layout.rooms().get(room).definitionId());
            var clue = definition.secretScenes().stream().filter(scene -> !run.record.secrets.contains(room + ":" + scene.index())).findFirst().orElse(null);
            var event = run.record.eventSettings.draw(run.record.seed, room, clue != null, run.record.roomEvents, e -> adventures.canOffer(run, e) && (e != RoomEvent.RELIC || run.layout.rooms().stream()
                    .filter(r -> r.index() != room && Set.of(Layout.Kind.COMBAT, Layout.Kind.ELITE).contains(r.kind()) && !run.record.completed.contains(r.index())).count() >= 2));
            run.record.eventClears.add(room); run.record.roomEvents.put(room, event); instances.checkpoint();
            if (event == RoomEvent.WHISPER) { instances.notifyRun(run, clue.text()); }
            if (event.adventure()) { instances.notifyRun(run, "saodg.event." + event.name().toLowerCase(Locale.ROOT) + ".offer"); }
            if (event != RoomEvent.NONE) { instances.notifyRun(run, "saodg.event.pending", room + 1, Component.translatable("saodg.event.name." + event.name().toLowerCase(Locale.ROOT)), Component.translatable(run.record.eventSettings.rules().get(event).required() ? "saodg.event.required" : "saodg.event.optional")); }
        }
        var event = run.record.roomEvents.get(room);
        return event == RoomEvent.NONE || !run.record.eventSettings.rules().get(event).required() || run.record.completedEvents.contains(room);
    }
    /** Shared non-mutating admission for the physical command and room-menu button. */
    public String rejection(ServerPlayer player) {
        var run = instances.runForPlayer(player.getUUID());
        var placed = run == null ? null : instances.encounters().roomAt(run, player.blockPosition());
        if (player.server != server || server.getPlayerList().getPlayer(player.getUUID()) != player || player.hasDisconnected() || placed == null || !(eligible(run, placed.index()) || placed.kind() == Layout.Kind.SAFE && adventures.returnRelic(run, player, false)) || !instances.canAct(player.getUUID()) || !instances.encounters().legalPosition(run, player)) { return "saodg.event.unavailable"; }
        if (placed.kind() == Layout.Kind.SAFE && adventures.returnRelic(run, player, false)) { return ""; }
        int room = placed.index(); var event = run.record.roomEvents.get(room);
        if (!run.record.interactiveEvents || event == null || event == RoomEvent.NONE || run.record.completedEvents.contains(room)) { return "saodg.event.unavailable"; }
        if (event == RoomEvent.WHISPER) { return ""; }
        var definition = run.snapshot.rooms().get(placed.definitionId());
        var at = cn.saodg.platform.forge.StructurePlacer.world(run.record.slot, placed, definition, definition.arrival());
        return player.distanceToSqr(at.getX() + .5, at.getY(), at.getZ() + .5) > 36 ? "saodg.event.approach" : "";
    }
    public void interact(ServerPlayer player) throws IOException {
        String reason = rejection(player); if (!reason.isEmpty()) { throw new IllegalStateException(reason); }
        var run = instances.runForPlayer(player.getUUID());
        if (adventures.returnRelic(run, player, true)) { return; }
        int room = instances.encounters().roomAt(run, player.blockPosition()).index();
        if (run.record.roomEvents.get(room).adventure()) { adventures.interact(run, room, player); return; }
        if (run.record.roomEvents.get(room) == RoomEvent.WHISPER) { player.sendSystemMessage(Component.translatable("saodg.event.find_secret")); return; }
        finish(run, room, player);
    }
    public void secretFound(InstanceService.RuntimeRun run, int room, ServerPlayer player) throws IOException {
        if (run.record.interactiveEvents && run.record.roomEvents.get(room) == RoomEvent.WHISPER && !run.record.completedEvents.contains(room)) { finish(run, room, player); }
    }
    void finish(InstanceService.RuntimeRun run, int room, ServerPlayer actor) throws IOException {
        if (!eligible(run, room) || !run.record.eventClears.contains(room) || !run.record.completedEvents.add(room)) { return; }
        run.record.recordAction(actor.getUUID(), "room_event:" + room); instances.checkpoint();
        apply(run, room, run.record.roomEvents.get(room));
        instances.notifyRun(run, "saodg.event.completed", room + 1, run.record.eventSettings.rules().get(run.record.roomEvents.get(room)).experience());
        if (!run.record.completed.contains(room)) { instances.encounters().completeRoom(run, room); }
    }
    void finishAdventure(InstanceService.RuntimeRun run, int room, UUID actor) throws IOException {
        if (!eligible(run, room) || !run.record.members.contains(actor) || !run.record.eventClears.contains(room)
                || !run.record.roomEvents.get(room).adventure() || !run.record.completedEvents.add(room)) { return; }
        run.record.recordAction(actor, "room_event:" + room); instances.checkpoint();
        instances.notifyRun(run, "saodg.event.completed", room + 1, run.record.eventSettings.rules().get(run.record.roomEvents.get(room)).experience() * run.record.eventRewardRounds.getOrDefault(room, 1));
    }
    void grantLegacy(InstanceService.RuntimeRun run, int room) {
        apply(run, room, RoomEvent.GUARD); apply(run, room, RoomEvent.FLEET);
        instances.notifyRun(run, "saodg.event.legacy.granted");
    }
    public void cleared(InstanceService.RuntimeRun run, int room) throws IOException {
        if (run.record.interactiveEvents) { adventures.cleared(run, room); }
        if (!eligible(run, room) || run.record.interactiveEvents || !run.record.completed.contains(room) || run.record.roomEvents.containsKey(room)) { return; }
        var definition = run.snapshot.rooms().get(run.layout.rooms().get(room).definitionId());
        var clue = definition.secretScenes().stream().filter(scene -> !run.record.secretReaders.containsKey(room + ":" + scene.index()) && !run.record.secrets.contains(room + ":" + scene.index())).findFirst().orElse(null);
        var event = RoomEvent.draw(run.record.seed, room, clue != null, run.record.roomEvents);
        run.record.roomEvents.put(room, event); instances.checkpoint();
        if (event == RoomEvent.NONE) { return; }
        instances.notifyRun(run, "saodg.event." + event.name().toLowerCase(Locale.ROOT), room + 1);
        if (event == RoomEvent.WHISPER) { instances.notifyRun(run, clue.text()); } else { apply(run, room, event); }
    }
    private void apply(InstanceService.RuntimeRun run, int room, RoomEvent event) {
        if (event == RoomEvent.WHISPER || event.adventure()) { return; }
        var type = event == RoomEvent.FLEET ? MobEffects.MOVEMENT_SPEED : MobEffects.DAMAGE_RESISTANCE;
        int duration = run.record.eventSettings.seconds() * 20;
        for (UUID member : run.record.members) {
            var player = server.getPlayerList().getPlayer(member);
            if (player == null || !instances.canAct(member) || !run.record.id.equals(instances.ownerOf(player)) || !instances.encounters().legalPosition(run, player) || instances.encounters().roomAt(run, player.blockPosition()).index() != room || player.hasEffect(type)) { continue; }
            player.addEffect(new MobEffectInstance(type, duration, 0, false, true, true));
            var actual = player.getEffect(type); if (actual != null) { boons.add(new Boon(run.record.id, player, actual, duration)); }
        }
    }
    public void tick(InstanceService.RuntimeRun active) throws IOException {
        adventures.tick(active);
        if (active.record.interactiveEvents && active.record.phase.isCombatTimed() && instances.healthy()) { for (int room : Set.copyOf(active.record.completedEvents)) { if (!active.record.completed.contains(room)) { instances.encounters().completeRoom(active, room); } } }
        boons.removeIf(boon -> {
            var current = boon.player().getEffect(boon.effect().getEffect());
            if (current != boon.effect() || current.getAmplifier() != 0 || current.getDuration() > boon.duration()) { return true; }
            var run = instances.run(boon.run());
            if (run != null && run.record.phase.isCombatTimed() && boon.run().equals(instances.ownerOf(boon.player())) && boon.player().isAlive() && !boon.player().hasDisconnected()) { return false; }
            boon.player().removeEffect(current.getEffect()); return true;
        });
    }
    public AdventureEventService adventures() { return adventures; }
    public void closed(UUID run) {
        adventures.closed(run);
        boons.removeIf(boon -> {
            if (!boon.run().equals(run)) { return false; }
            if (boon.player().getEffect(boon.effect().getEffect()) == boon.effect() && boon.effect().getAmplifier() == 0 && boon.effect().getDuration() <= boon.duration()) { boon.player().removeEffect(boon.effect().getEffect()); }
            return true;
        });
    }
}
