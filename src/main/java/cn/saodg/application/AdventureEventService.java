package cn.saodg.application;

import cn.saodg.domain.exploration.RoomEvent;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import java.io.IOException;
import java.util.*;

/** Server-thread, instance-scoped optional adventures. Restart follows the run's existing abort policy. */
public final class AdventureEventService {
    private record Key(UUID run, int room) {}
    private static final class Trial {
        final RoomEvent event;
        final UUID actor;
        final Set<UUID> enemies = new HashSet<>();
        int rounds;
        int targetRoom;
        int remaining;
        int battleTicks;
        boolean waiting;
        boolean ended;
        Trial(RoomEvent event, UUID actor, int room) { this.event = event; this.actor = actor; targetRoom = room; }
    }
    private final MinecraftServer server;
    private final InstanceService instances;
    private final RoomEventService events;
    private final Map<Key, Trial> trials = new LinkedHashMap<>();
    public AdventureEventService(MinecraftServer server, InstanceService instances, RoomEventService events) {
        this.server = server; this.instances = instances; this.events = events;
    }
    public boolean canOffer(InstanceService.RuntimeRun run, RoomEvent event) {
        if (!event.adventure()) { return true; }
        if (event == RoomEvent.RELIC && run.layout.rooms().stream().filter(room -> Set.of(Layout.Kind.COMBAT, Layout.Kind.ELITE).contains(room.kind())
                && !run.record.completed.contains(room.index()) && !run.record.eventClears.contains(room.index())).count() < 2) { return false; }
        if (event == RoomEvent.LEGACY) {
            return run.record.deaths > 0 || !run.downedSince.isEmpty() || run.record.members.stream().anyMatch(id -> {
                var player = server.getPlayerList().getPlayer(id);
                return player != null && player.isAlive() && player.getHealth() <= player.getMaxHealth() * .3f;
            });
        }
        return trials.entrySet().stream().noneMatch(e -> e.getKey().run().equals(run.record.id) && !e.getValue().ended);
    }
    public void interact(InstanceService.RuntimeRun run, int room, ServerPlayer player) throws IOException {
        var key = new Key(run.record.id, room);
        var event = run.record.roomEvents.get(room);
        var trial = trials.get(key);
        if (trial == null) {
            if (!canOffer(run, event)) { player.sendSystemMessage(Component.translatable("saodg.event.adventure.busy")); return; }
            trial = new Trial(event, player.getUUID(), room); trials.put(key, trial);
            if (event == RoomEvent.LEGACY) {
                // Existing tracked boon lifecycle removes our effects on exit without touching equipment or wallets.
                events.grantLegacy(run, room); complete(run, room, trial); return;
            }
            if (event == RoomEvent.RELIC) {
                trial.waiting = true;
                instances.notifyRun(run, "saodg.event.relic.accepted"); return;
            }
            trial.remaining = event == RoomEvent.HUNTER ? 200 : 60;
            instances.notifyRun(run, event == RoomEvent.HUNTER ? "saodg.event.hunter.warning" : "saodg.event.garrison.warning"); return;
        }
        if (trial.ended) { player.sendSystemMessage(Component.translatable("saodg.event.adventure.ended")); return; }
        if (event == RoomEvent.GARRISON && trial.waiting) {
            if (player.isShiftKeyDown()) { complete(run, room, trial); }
            else { trial.waiting = false; trial.remaining = 60; instances.notifyRun(run, "saodg.event.garrison.warning"); }
        } else { player.sendSystemMessage(Component.translatable("saodg.event.adventure.active")); }
    }
    public boolean returnRelic(InstanceService.RuntimeRun run, ServerPlayer player, boolean apply) {
        var placed = run == null ? null : instances.encounters().roomAt(run, player.blockPosition());
        if (placed == null || placed.kind() != Layout.Kind.SAFE) { return false; }
        for (var entry : trials.entrySet()) {
            var trial = entry.getValue();
            if (entry.getKey().run().equals(run.record.id) && trial.event == RoomEvent.RELIC && !trial.ended && trial.waiting) {
                if (apply) { trial.ended = true; instances.notifyRun(run, "saodg.event.relic.returned"); }
                return true;
            }
        }
        return false;
    }
    public void cleared(InstanceService.RuntimeRun run, int room) {
        if (!run.record.completed.contains(room)) { return; }
        if (!Set.of(Layout.Kind.COMBAT, Layout.Kind.ELITE).contains(run.layout.rooms().get(room).kind())) { return; }
        for (var entry : trials.entrySet()) {
            var trial = entry.getValue();
            if (entry.getKey().run().equals(run.record.id) && trial.event == RoomEvent.RELIC && trial.waiting && !trial.ended
                    && entry.getKey().room() != room) {
                trial.targetRoom = room; trial.waiting = false; trial.remaining = 60;
                instances.notifyRun(run, "saodg.event.relic.guards", room + 1);
            }
        }
    }
    public void tick(InstanceService.RuntimeRun run) throws IOException {
        if (!run.record.interactiveEvents || !instances.healthy() || !run.record.phase.isCombatTimed()) { return; }
        for (var entry : new ArrayList<>(trials.entrySet())) {
            if (!entry.getKey().run().equals(run.record.id)) { continue; }
            var trial = entry.getValue();
            if (trial.ended) { continue; }
            if (run.record.phase == RunPhase.BOSS_ACTIVE) { trial.ended = true; continue; }
            if (trial.waiting) { continue; }
            // Only confirmed deaths satisfy a round; removal/despawn never grants an event reward.
            trial.enemies.removeIf(run.record.confirmedEnemyDeaths::contains);
            if (!trial.enemies.isEmpty()) {
                if (++trial.battleTicks > 7200) { trial.ended = true; instances.notifyRun(run, "saodg.event.adventure.timeout"); }
                continue;
            }
            if (trial.remaining == -1) {
                trial.rounds++;
                if (trial.event == RoomEvent.HUNTER || trial.event == RoomEvent.RELIC && trial.rounds == 2
                        || trial.event == RoomEvent.GARRISON && trial.rounds == 3) { complete(run, entry.getKey().room(), trial); }
                else { trial.waiting = true; instances.notifyRun(run, trial.event == RoomEvent.RELIC ? "saodg.event.relic.progress" : "saodg.event.garrison.choice", trial.rounds); }
                continue;
            }
            boolean occupied = run.record.members.stream().anyMatch(id -> {
                var player = server.getPlayerList().getPlayer(id);
                var at = player == null ? null : instances.encounters().roomAt(run, player.blockPosition());
                return at != null && at.index() == trial.targetRoom && instances.canAct(id);
            });
            if (occupied && --trial.remaining <= 0) {
                if (!spawn(run, trial)) {
                    trial.ended = true; instances.notifyRun(run, "saodg.event.adventure.no_space");
                } else { trial.remaining = -1; }
            }
        }
    }
    private void complete(InstanceService.RuntimeRun run, int room, Trial trial) throws IOException {
        trial.ended = true;
        // Actor may be disconnected; completion proof remains bound to the original member UUID.
        if (trial.event == RoomEvent.GARRISON) { run.record.eventRewardRounds.put(room, trial.rounds); }
        events.finishAdventure(run, room, trial.actor);
    }
    private boolean spawn(InstanceService.RuntimeRun run, Trial trial) throws IOException {
        int count = trial.event == RoomEvent.HUNTER ? 1 : trial.event == RoomEvent.GARRISON ? trial.rounds + 2 : 2;
        long alive = run.record.managed.keySet().stream().filter(id -> !run.record.confirmedEnemyDeaths.contains(id)).count();
        long global = instances.runs().stream().mapToLong(r -> r.record.managed.keySet().stream().filter(id -> !r.record.confirmedEnemyDeaths.contains(id)).count()).sum();
        if (alive + count > cn.saodg.domain.encounter.EncounterBalance.RUN_CAP
                || global + count > cn.saodg.domain.encounter.EncounterBalance.GLOBAL_CAP
                || run.record.managed.size() + count > 512) { return false; }
        var level = instances.level(run);
        var placed = run.layout.rooms().get(trial.targetRoom);
        var definition = run.snapshot.rooms().get(placed.definitionId());
        var survey = RoomSpawnPlacement.survey(level, run.record.slot, placed, definition);
        var prepared = new ArrayList<Mob>();
        var occupied = new ArrayList<RoomSpawnPlacement.Spot>();
        for (int i = 0; i < count; i++) {
            var enemy = SaodgRegistries.ENEMY.get().create(level);
            if (enemy == null) { return false; }
            try {
                var at = RoomSpawnPlacement.chooseDistributed(level, enemy, survey, false, new Random(run.record.seed ^ trial.targetRoom ^ i ^ trial.rounds),
                        pos -> { var room = instances.encounters().roomAt(run, pos); return room != null && room.index() == trial.targetRoom; }, prepared, occupied);
                enemy.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
            } catch (IOException noSpace) {
                cn.saodg.bootstrap.Saodg.LOGGER.debug("SAODG adventure event spawn skipped: no valid position in run {} room {}", run.record.id, trial.targetRoom, noSpace);
                return false;
            }
            RoomEnemyTypes.prepareCombatStats(enemy, trial.event == RoomEvent.HUNTER ? 100 : 40, trial.event == RoomEvent.HUNTER ? 7 : 4);
            instances.encounters().applyProfile(run, enemy, trial.event == RoomEvent.HUNTER ? "miniboss" : "ordinary", trial.targetRoom);
            enemy.setHealth(enemy.getMaxHealth()); enemy.setCanPickUpLoot(false); enemy.setBaby(false);
            enemy.setCanBreakDoors(false); enemy.setPersistenceRequired();
            var reinforcements = enemy.getAttribute(Attributes.SPAWN_REINFORCEMENTS_CHANCE);
            if (reinforcements != null) { reinforcements.setBaseValue(0); }
            prepared.add(enemy);
        }
        trial.battleTicks = 0;
        UUID encounter = UUID.randomUUID();
        for (var enemy : prepared) {
            instances.registerEnemy(run, new RunRecord.ManagedEntity(enemy.getUUID(), encounter, trial.targetRoom, "saodg:ruins_enemy", false, false, false, ""));
            trial.enemies.add(enemy.getUUID());
            var tag = new net.minecraft.nbt.CompoundTag(); tag.putInt("schema", 1); tag.putUUID("run_id", run.record.id);
            tag.putUUID("encounter_id", encounter); tag.putInt("room_id", trial.targetRoom); tag.putString("role", "ordinary_enemy");
            tag.putString("reward_policy", "managed_completion"); enemy.getPersistentData().put("saodg", tag);
        }
        instances.checkpoint();
        for (var enemy : prepared) {
            if (!instances.addRegisteredEnemy(run, enemy)) { throw new IOException("event enemy insertion failed"); }
            if (SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get()) { instances.encounters().enemyCombat().register(run, trial.targetRoom, (net.minecraft.world.entity.monster.Zombie) enemy,
                    new cn.saodg.domain.encounter.EnemyBehavior(cn.saodg.domain.encounter.EnemyBehavior.Role.VANGUARD, 30, 40, 4, 3, 1, 60, 1, .23, true)); }
            enemy.setCustomName(Component.translatable(trial.event == RoomEvent.HUNTER ? "saodg.event.hunter.enemy" : "saodg.event.garrison.enemy"));
            enemy.setCustomNameVisible(true);
        }
        instances.notifyRun(run, "saodg.event.adventure.spawned", trial.targetRoom + 1, count);
        return true;
    }
    public void closed(UUID run) { trials.keySet().removeIf(key -> key.run().equals(run)); }
}
