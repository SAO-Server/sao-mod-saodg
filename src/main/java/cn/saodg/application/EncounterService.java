package cn.saodg.application;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.encounter.EncounterProgress;
import cn.saodg.domain.encounter.EncounterBalance;
import cn.saodg.platform.forge.CombatEffects;
import cn.saodg.platform.forge.RoomSpawnPlacement;
import cn.saodg.domain.encounter.SentinelStages;
import cn.saodg.domain.encounter.BossDefinition;
import cn.saodg.domain.layout.Cell;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.Point;
import cn.saodg.domain.layout.RoomGeometry;
import cn.saodg.domain.puzzle.PuzzleProgress;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.domain.run.PortalEntryCharge;
import cn.saodg.domain.score.Score;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.SaodgRegistries;
import cn.saodg.platform.forge.StructurePlacer;
import cn.saodg.platform.forge.DungeonSounds;
import cn.saodg.platform.forge.DungeonSounds.Cue;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import cn.saodg.platform.forge.network.CombatEffect;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;

import java.io.IOException;
import java.util.*;

/** Runtime encounters and interactions; all calls execute on the owning server thread. */
public final class EncounterService {
    private final MinecraftServer server;
    private final InstanceService instances;
    private final EnemyCombatService enemyCombat;
    public EnemyCombatService enemyCombat() { return enemyCombat; }
    private final SentinelCombatService sentinelCombat;
    private final RoomInteractionService roomInteraction;
    private final SecretService secrets;
    private final RoomEventService roomEvents;
    private final MathChallengeService math;
    private final Map<UUID, Map<Integer, RoomRuntime>> rooms = new HashMap<>();
    private record MemberKey(UUID run, UUID player) {}
    private final Map<MemberKey, Integer> lastRoom = new HashMap<>();
    private final Map<MemberKey, Integer> requestTicks = new HashMap<>();
    private final Map<MemberKey, PortalEntryCharge> portalCharges = new HashMap<>();
    private final Map<UUID, Long> portalWarnings = new HashMap<>();
    private final Map<UUID, DeathCandidate> deaths = new LinkedHashMap<>();
    private final Map<UUID, List<DeathCandidate>> enemyDeaths = new LinkedHashMap<>();
    private final Set<UUID> ambiguousEnemyRuns = new HashSet<>();
    private final Map<String, DamageCandidate> participation = new LinkedHashMap<>();
    private final Map<UUID, RescueCandidate> rescues = new LinkedHashMap<>();

    public static final class RoomRuntime {
        public final EncounterProgress encounter;
        public final PuzzleProgress puzzle;
        public long started;
        public long nextWave;
        private UUID shortCircuitActor;
        private long shortCircuitStrikeAt;
        private long observed;
        public final Map<UUID, Integer> missing = new HashMap<>();
        public BossRuntime boss;
        private RoomRuntime(EncounterProgress encounter, PuzzleProgress puzzle, long tick) {
            this.encounter = encounter; this.puzzle = puzzle; started = tick; observed = tick;
        }
    }
    public static final class BossRuntime {
        public final UUID entity;
        public final SentinelStages stages;
        public final BossDefinition definition;
        public final boolean nativeBoss;
        private boolean nativePause;
        private final ServerBossEvent bar = new ServerBossEvent(Component.translatable("entity.saodg.ruin_sentinel"),
                BossEvent.BossBarColor.BLUE, BossEvent.BossBarOverlay.NOTCHED_10);
        public EncounterProgress adds;
        public long phaseStarted;
        public final SentinelCombatService.State combat;
        private BossRuntime(UUID entity, long tick, BossDefinition definition) {
            this(entity, tick, definition, false);
        }
        private BossRuntime(UUID entity, long tick, BossDefinition definition, boolean nativeBoss) {
            this.nativeBoss = nativeBoss;
            this.entity = entity; this.definition = definition; stages = new SentinelStages(definition.firstThreshold(), definition.finalThreshold());
            combat = new SentinelCombatService.State(tick, definition); phaseStarted = tick;
        }
    }
    private record DeathCandidate(UUID runId, LivingDeathEvent event, long due, UUID actor, UUID sourceRun, boolean nativeTimeout) {}
    private record DamageCandidate(UUID run, UUID actor, String proof, LivingDamageEvent event, float before, long due) {}
    private record RescueCandidate(UUID run, UUID actor, ServerPlayer rescued, long due) {}

    public EncounterService(MinecraftServer server, InstanceService instances) { this.server = server; this.instances = instances; enemyCombat = new EnemyCombatService(server, instances, this); sentinelCombat = new SentinelCombatService(server, instances, this); roomInteraction = new RoomInteractionService(server, instances, this); secrets = new SecretService(server, instances, this); roomEvents = new RoomEventService(server, instances); math = new MathChallengeService(server, instances, this); }
    public MathChallengeService math() { return math; }
    public RoomInteractionService roomInteraction() { return roomInteraction; }
    public RoomEventService roomEvents() { return roomEvents; }
    public SecretService secrets() { return secrets; }
    public Map<Integer, RoomRuntime> rooms(UUID runId) { return Map.copyOf(rooms.getOrDefault(runId, Map.of())); }
    public void entered(InstanceService.RuntimeRun run) { run.record.members.forEach(id -> lastRoom.put(new MemberKey(run.record.id, id), 0)); }
    public void closed(UUID runId, List<UUID> members) {
        enemyCombat.close(runId);
        roomInteraction.closed(runId);
        secrets.closed(runId); roomEvents.closed(runId);
        math.closed(runId);
        portalCharges.keySet().removeIf(key -> key.run().equals(runId)); portalWarnings.remove(runId);
        rooms.getOrDefault(runId, Map.of()).values().forEach(room -> { if (room.boss != null) { room.boss.bar.removeAllPlayers(); } });
        rooms.remove(runId); lastRoom.keySet().removeIf(key -> key.run().equals(runId)); requestTicks.keySet().removeIf(key -> key.run().equals(runId));
        deaths.values().removeIf(candidate -> candidate.runId().equals(runId));
        enemyDeaths.values().forEach(candidates -> candidates.removeIf(candidate -> candidate.runId().equals(runId)));
        enemyDeaths.entrySet().removeIf(entry -> entry.getValue().isEmpty()); ambiguousEnemyRuns.remove(runId);
        participation.values().removeIf(candidate -> candidate.run().equals(runId));
        rescues.values().removeIf(candidate -> candidate.run().equals(runId));
    }
    public void stopPresentation() {
        enemyCombat.stop();
        math.stop();
        rooms.values().forEach(byRoom -> byRoom.values().forEach(room -> { if (room.boss != null) { room.boss.bar.removeAllPlayers(); } }));
    }
    /** Small public presentation state, restricted to participants actually in this boss room. */
    public void synchronizePresentation() {
        for (var entry : rooms.entrySet()) {
            var run = instances.run(entry.getKey());
            for (var roomEntry : entry.getValue().entrySet()) {
                BossRuntime state = roomEntry.getValue().boss;
                if (state == null) { continue; }
                Entity found = level(run) == null ? null : level(run).getEntity(state.entity);
                if (run == null || !instances.healthy() || run.record.phase != RunPhase.BOSS_ACTIVE
                        || !(found instanceof LivingEntity boss) || !boss.isAlive()) { state.bar.removeAllPlayers(); continue; }
                if (boss instanceof DungeonEnemy sentinel) { sentinel.sentinelPresentation(state.stages.phase().ordinal(), state.combat.presentation(server.getTickCount(), state.stages.phase())); }
                state.bar.setName(state.nativeBoss ? Component.translatable("saodg.boss.native_bar", boss.getDisplayName()) : Component.translatable("saodg.boss.bar", Component.translatable("entity.saodg.ruin_sentinel"),
                        Component.translatable("saodg.boss.phase." + state.stages.phase().name().toLowerCase(Locale.ROOT))));
                state.bar.setProgress(Math.max(0, Math.min(1, boss.getHealth() / boss.getMaxHealth())));
                state.bar.setColor(switch (state.stages.phase()) {
                    case SEALS -> BossEvent.BossBarColor.PURPLE; case SECOND -> BossEvent.BossBarColor.YELLOW;
                    case FINAL -> BossEvent.BossBarColor.RED; default -> BossEvent.BossBarColor.BLUE;
                });
                Set<ServerPlayer> visible = new HashSet<>();
                for (UUID member : run.record.members) {
                    ServerPlayer player = server.getPlayerList().getPlayer(member);
                    if (player == null || !player.isAlive() || run.record.eliminated.contains(member) || player.level() != level(run)) { continue; }
                    var placed = roomAt(run, player.blockPosition());
                    if (placed != null && placed.index() == roomEntry.getKey()) { visible.add(player); }
                }
                for (ServerPlayer player : new ArrayList<>(state.bar.getPlayers())) { if (!visible.contains(player)) { state.bar.removePlayer(player); } }
                visible.forEach(state.bar::addPlayer);
            }
        }
    }
    private ServerLevel level(InstanceService.RuntimeRun run) { return instances.level(run); }
    private Map<Integer, RoomRuntime> mutableRooms(InstanceService.RuntimeRun run) { return rooms.computeIfAbsent(run.record.id, ignored -> new HashMap<>()); }

    public void tick(InstanceService.RuntimeRun run) throws IOException {
        portalCharges.entrySet().removeIf(entry -> {
            if (!entry.getKey().run().equals(run.record.id)) { return false; }
            if (run.record.phase != RunPhase.BOSS_READY) { return true; }
            if (!entry.getValue().expired(server.getTickCount())) { return false; }
            var player = server.getPlayerList().getPlayer(entry.getKey().player());
            if (player != null && instances.runForPlayer(player.getUUID()) == run) {
                InstanceMessages.chat(player, "saodg.portal.canceled");
            }
            return true;
        });
        roomEvents.tick(run);
        if (run.layout == null || !run.record.phase.isCombatTimed()) { return; }
        tickKeys(run);
        long tick = server.getTickCount();
        if (tick % 5 == 0) {
            for (UUID id : run.record.members) {
                ServerPlayer player = server.getPlayerList().getPlayer(id);
                if (player == null || !player.isAlive() || run.record.eliminated.contains(id) || !instances.canAct(id)) { continue; }
                Layout.PlacedRoom current = roomAt(run, player.blockPosition());
                MemberKey key = new MemberKey(run.record.id, id); int previous = lastRoom.getOrDefault(key, 0);
                if (run.record.phase == RunPhase.BOSS_ACTIVE) {
                    int boss = bossRoom(run).index();
                    if (current == null || current.index() != boss) { instances.teleportToRoom(run, player, boss); }
                    lastRoom.put(key, boss); continue;
                }
                if (current == null || (current.index() != previous && !canCross(run, previous, current.index()))) {
                    instances.teleportToRoom(run, player, previous); continue;
                }
                lastRoom.put(key, current.index());
                discover(run, current, player, tick);
            }
        }
        List<ServerPlayer> fighters = onlineAlive(run);
        for (var entry : new ArrayList<>(mutableRooms(run).entrySet())) {
            int roomId = entry.getKey(); RoomRuntime room = entry.getValue();
            long gap = Math.max(0, tick - room.observed); room.observed = tick;
            if (room.shortCircuitActor != null && tick >= room.shortCircuitStrikeAt) {
                UUID actor = room.shortCircuitActor; room.shortCircuitActor = null;
                var player = server.getPlayerList().getPlayer(actor); var at = player == null ? null : roomAt(run, player.blockPosition());
                if (player != null && player.isAlive() && instances.canAct(actor) && legalPosition(run, player) && at != null && at.index() == roomId) {
                    var bolt = net.minecraft.world.entity.EntityType.LIGHTNING_BOLT.create(level(run));
                    if (bolt != null) { bolt.setVisualOnly(true); bolt.moveTo(player.getX(), player.getY(), player.getZ()); level(run).addFreshEntity(bolt); }
                    player.hurt(level(run).damageSources().lightningBolt(), 5);
                }
            }
            boolean occupied = fighters.stream().anyMatch(player -> { var at = roomAt(run, player.blockPosition()); return at != null && at.index() == roomId; });
            boolean paused = run.layout.rooms().get(roomId).kind() == Layout.Kind.BOSS ? fighters.isEmpty()
                    : run.record.phase == RunPhase.BOSS_ACTIVE || !occupied;
            if (room.puzzle != null && room.puzzle.advance(tick)) {
                renderPuzzle(run, roomId, room.puzzle); diagnose(run, roomId);
                if (room.puzzle.type().equals("circuit")) {
                    for (var viewer : fighters) {
                        var at = roomAt(run, viewer.blockPosition());
                        if (at != null && at.index() == roomId) { viewer.sendSystemMessage(Component.translatable(room.puzzle.contactorGuidance(tick))); }
                    }
                }
            }
            if (room.encounter != null) {
                inspectRequired(run, roomId, room.encounter, room, occupied && !paused && room.encounter.state() == EncounterProgress.State.ACTIVE);
            }
            if (paused) {
                room.started += gap; room.nextWave += gap;
                if (room.boss != null) {
                    room.boss.phaseStarted += gap;
                    resetBossCombat(room.boss, tick);
                }
                continue;
            }
            if (room.encounter != null && room.encounter.state() == EncounterProgress.State.ACTIVE) {
                var placed = run.layout.rooms().get(roomId); var definition = run.snapshot.rooms().get(placed.definitionId());
                long timeout = placed.kind() == Layout.Kind.BOSS ? run.record.limitTicks
                        : run.snapshot.encounters().get(definition.encounter()).waves().get(Math.max(0, room.encounter.wave() - 1)).timeoutTicks();
                if (tick - room.started > timeout) { instances.abort(run.record.id, "encounter_timeout"); return; }
            }
            if (room.encounter != null && (room.encounter.state() == EncounterProgress.State.PREPARING || room.encounter.state() == EncounterProgress.State.BETWEEN_WAVES) && tick >= room.nextWave) {
                if (!onlineAlive(run).isEmpty()) { spawnWave(run, roomId, room.encounter, false); if (room.encounter.state() == EncounterProgress.State.ACTIVE) { room.started = tick; } }
            }
            if (room.boss != null && run.record.phase == RunPhase.BOSS_ACTIVE) {
                bossTick(run, roomId, room);
                if (run.record.phase == RunPhase.BOSS_ACTIVE && tick % 10 == 0) { diagnose(run, roomId); }
            }
        }
        if (cn.saodg.platform.forge.SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get()) { enemyCombat.tick(run); }
        else { enemyCombat.close(run.record.id); }
        roomInteraction.tick(run);
        secrets.tick(run);
    }

    private void discover(InstanceService.RuntimeRun run, Layout.PlacedRoom placed, ServerPlayer player, long tick) throws IOException {
        if (placed.kind() == Layout.Kind.BOSS) { return; }
        if (run.record.discovered.add(placed.index()) && cn.saodg.platform.forge.SaodgConfig.ROOM_DISCOVERY_MESSAGES.get()) {
            if (cn.saodg.domain.exploration.RoomGuidance.hasRoomGuide(placed.kind())) {
                player.sendSystemMessage(Component.translatable("saodg.room.guide.enter"));
                player.sendSystemMessage(Component.translatable(cn.saodg.domain.exploration.RoomGuidance.next(placed.kind(), false, false,
                        run.record.phase == RunPhase.BOSS_READY, run.snapshot.rooms().get(placed.definitionId()).puzzle().equals("math"))));
            }
            player.sendSystemMessage(Component.translatable("saodg.room.discovered", placed.index() + 1, Component.translatable("saodg.room.kind." + placed.kind().name().toLowerCase(Locale.ROOT))));
        }
        var currentDefinition = run.snapshot.rooms().get(placed.definitionId());
        if (placed.kind() == Layout.Kind.PUZZLE && currentDefinition.puzzle().equals("math")) {
            math.observe(run, placed, currentDefinition); return;
        }
        if (run.record.completed.contains(placed.index()) || mutableRooms(run).containsKey(placed.index())) { return; }
        if (placed.kind() == Layout.Kind.ENTRANCE || placed.kind() == Layout.Kind.SAFE) {
            completeRoom(run, placed.index()); return;
        }
        if (placed.kind() == Layout.Kind.OUTPOST && !ordinaryCombatCleared(run)) { return; }
        var definition = run.snapshot.rooms().get(placed.definitionId());
        if (placed.kind() == Layout.Kind.PUZZLE) {
            PuzzleProgress puzzle = new PuzzleProgress(definition.puzzle(), run.record.seed ^ (placed.index() * 0x9E3779B97F4A7C15L), run.record.members.size());
            mutableRooms(run).put(placed.index(), new RoomRuntime(null, puzzle, tick));
            renderPuzzle(run, placed.index(), puzzle);
            if (definition.puzzleScene() == null) { showPuzzle(player, puzzle); }
            else { player.sendSystemMessage(Component.translatable(puzzle.type().equals("circuit") ? "saodg.puzzle.contactor_enter" : "saodg.puzzle.enter")); }
            return;
        }
        var encounterDefinition = run.snapshot.encounters().get(definition.encounter());
        EncounterProgress progress = new EncounterProgress(UUID.randomUUID(), encounterDefinition.waves().size());
        RoomRuntime runtime = new RoomRuntime(progress, null, tick); runtime.nextWave = tick + (placed.kind() == Layout.Kind.ELITE ? Math.min(20, encounterDefinition.waves().get(0).prepareTicks()) : encounterDefinition.waves().get(0).prepareTicks());
        mutableRooms(run).put(placed.index(), runtime);
        updateDoors(run);
    }

    List<ServerPlayer> inRoom(InstanceService.RuntimeRun run, int room, List<ServerPlayer> players) {
        return players.stream().filter(player -> { var at = roomAt(run, player.blockPosition()); return at != null && at.index() == room; }).toList();
    }

    /** Cosmetic arrival cue. One positioned sound per wave keeps a full room from stacking identical copies. */
    private void arrived(InstanceService.RuntimeRun run, List<? extends Mob> enemies, boolean boss) {
        if (enemies.isEmpty()) { return; }
        for (Mob enemy : enemies) {
            boolean starred = run.record.managed.get(enemy.getUUID()).required();
            CombatEffects.burst(run, enemy, CombatEffect.Kind.SPAWN, boss ? CombatEffect.Style.BOSS : starred ? CombatEffect.Style.STARRED : CombatEffect.Style.NORMAL,
                    Math.max(.8, enemy.getBbWidth() * (boss ? 2.4 : 1.4)), boss ? 40 : 24);
        }
        var center = enemies.stream().map(Entity::position).reduce(net.minecraft.world.phys.Vec3.ZERO, net.minecraft.world.phys.Vec3::add).scale(1D / enemies.size());
        CombatEffects.sound(CombatEffects.audience(run, level(run), center), center, "arrive", boss ? 1.8F : .55F, boss ? 1 : 1.6F,
                net.minecraft.sounds.SoundEvents.RESPAWN_ANCHOR_CHARGE, boss ? 1.6F : 1, boss ? .5F : 1.3F);
    }

    private void spawnWave(InstanceService.RuntimeRun run, int roomId, EncounterProgress progress, boolean boss) throws IOException {
        Layout.PlacedRoom placed = run.layout.rooms().get(roomId);
        var definition = run.snapshot.rooms().get(placed.definitionId());
        var bossDefinition = boss ? run.snapshot.bosses().get(definition.boss()) : null;
        var waveDefinition = boss ? null : run.snapshot.encounters().get(definition.encounter()).waves().get(progress.wave());
        int totalWaves = boss ? 0 : run.layout.rooms().stream().map(room -> run.snapshot.rooms().get(room.definitionId()).encounter())
                .filter(id -> !id.isEmpty()).mapToInt(id -> run.snapshot.encounters().get(id).waves().size()).sum();
        int minimumRequired = boss ? 1 : waveDefinition.starredCount();
        int requested = boss ? 1 : run.record.encounterTuning.population(waveDefinition.count(), definition.shape().cells().size(), minimumRequired, Math.max(1, totalWaves));
        int liveRun = aliveRegistered(run), liveGlobal = globalAlive();
        int count = EncounterBalance.availablePopulation(requested, minimumRequired, liveRun, liveGlobal);
        if (count == 0) {
            if (boss) { throw new IOException("boss spawn budget unavailable: run=" + liveRun + ", global=" + liveGlobal); }
            // Capacity pressure is temporary, not corrupt content. Preserve wave/key/death state and retry.
            mutableRooms(run).get(roomId).nextWave = server.getTickCount() + 20;
            if (server.getTickCount() % 200 == 0) {
                cn.saodg.bootstrap.Saodg.LOGGER.warn("SAODG wave waiting for capacity: run={}, room={}, required={}, runAlive={}, globalAlive={}", run.record.id, roomId, minimumRequired, liveRun, liveGlobal);
            }
            return;
        }
        List<Mob> prepared = new ArrayList<>();
        var random = cn.saodg.domain.encounter.RoomEnemyRoster.random(run.record.seed, roomId, progress.wave());
        var survey = boss ? List.<RoomSpawnPlacement.Spot>of() : RoomSpawnPlacement.survey(level(run), run.record.slot, placed, definition);
        var beforePortal = RoomSpawnPlacement.beforePortal(run.record.slot, placed, definition);
        var occupied = new ArrayList<RoomSpawnPlacement.Spot>();
        var placementPolicy = run.record.encounterTuning.placement();
        var playerPositions = onlineAlive(run).stream().filter(player -> !player.isSpectator()).map(Entity::position).toList();
        for (int i = 0; i < count; i++) {
            boolean ranged = run.record.encounterTuning.supportMobs() && run.record.encounterTuning.enemyType().equals("AUTO") && !run.record.nativeEntities && !boss && !waveDefinition.isMiniboss(i) && i % 4 == 1;
            boolean brute = run.record.encounterTuning.supportMobs() && run.record.encounterTuning.enemyType().equals("AUTO") && !run.record.nativeEntities && !boss && !waveDefinition.isMiniboss(i) && i == 2 && count >= 5;
            String configuredType = run.record.encounterTuning.enemyType();
            String profileType = !boss && configuredType.equals("AUTO")
                    ? run.record.encounterTuning.profile().select(random, run.record.encounterTuning.supportMobs(), run.record.nativeEntities, waveDefinition.isMiniboss(i)) : "";
            if (profileType.equals("AUTO")) { profileType = ""; }
            Mob enemy = !profileType.isEmpty() ? cn.saodg.domain.encounter.NativeEncounterIds.approved(profileType)
                    ? cn.saodg.integration.NativeEncounterEntities.create(level(run), profileType)
                    : cn.saodg.platform.forge.RoomEnemyTypes.create(profileType, level(run)) : !boss && !configuredType.equals("AUTO")
                    ? cn.saodg.platform.forge.RoomEnemyTypes.create(configuredType.equals("CONSTRUCTS")
                        ? cn.saodg.domain.encounter.RoomEnemyRoster.select(random, false, false, false) : configuredType, level(run)) : ranged ? SaodgRegistries.ARCHER.get().create(level(run)) : brute ? SaodgRegistries.BRUTE.get().create(level(run)) : run.record.nativeEntities ? cn.saodg.integration.NativeEncounterEntities.create(level(run), boss ? cn.saodg.domain.encounter.NativeEncounterIds.FINAL_BOSS
                    : cn.saodg.domain.encounter.RoomEnemyRoster.select(random, true, false, waveDefinition.isMiniboss(i))) : boss ? SaodgRegistries.SENTINEL.get().create(level(run))
                    : cn.saodg.platform.forge.RoomEnemyTypes.create(cn.saodg.domain.encounter.RoomEnemyRoster.select(random, false, run.record.vanillaEnemies, waveDefinition.isMiniboss(i)), level(run));
            if (enemy == null) { throw new IOException("enemy factory failed"); }
            ranged = enemy.getType() == SaodgRegistries.ARCHER.get();
            Point marker = boss ? definition.spawns().get(0) : definition.spawns().get(i % definition.spawns().size());
            BlockPos spawn = StructurePlacer.world(run.record.slot, placed, definition, marker);
            if (!boss) {
                try {
                    spawn = RoomSpawnPlacement.chooseDistributed(level(run), enemy, survey, ranged, random,
                            pos -> { var at = roomAt(run, pos); return at != null && at.index() == roomId && beforePortal.test(pos); }, prepared, occupied, placementPolicy, playerPositions);
                } catch (IOException noSpace) {
                    if (enemy.getBbWidth() <= .65 && enemy.getBbHeight() <= 2) { throw noSpace; }
                    // Large native bodies and spiders may not fit a narrow platform after earlier slots.
                    // Retain the role/star identity with our audited small melee body, without overlapping others.
                    enemy = SaodgRegistries.ENEMY.get().create(level(run));
                    brute = false; ranged = false;
                    spawn = RoomSpawnPlacement.chooseDistributed(level(run), enemy, survey, false, random,
                            pos -> { var at = roomAt(run, pos); return at != null && at.index() == roomId && beforePortal.test(pos); }, prepared, occupied, placementPolicy, playerPositions);
                }
            }
            enemy.moveTo(spawn.getX() + .5, spawn.getY(), spawn.getZ() + .5, 180, 0);
            if (run.record.nativeEntities && cn.saodg.integration.NativeEncounterEntities.matches(enemy)) {
                enemy.finalizeSpawn(level(run), level(run).getCurrentDifficultyAt(spawn), net.minecraft.world.entity.MobSpawnType.EVENT, null, null);
            }
            if (enemy instanceof net.minecraft.world.entity.monster.Zombie zombie) { zombie.setBaby(false); zombie.setCanBreakDoors(false); }
            if (!ReturnLocation.safe(level(run), enemy.getX(), enemy.getY(), enemy.getZ()) || !level(run).noCollision(enemy)) {
                throw new IOException("unsafe enemy spawn: " + spawn);
            }
            cn.saodg.platform.forge.RoomEnemyTypes.prepareCombatStats(enemy,
                    boss ? bossDefinition.health() : waveDefinition.baseHealth(i, false),
                    boss ? bossDefinition.attack() : waveDefinition.baseAttack(i, false));
            String role = boss ? "boss" : waveDefinition.isMiniboss(i) ? "miniboss"
                    : placed.kind() == Layout.Kind.ELITE ? "elite" : placed.kind() == Layout.Kind.OUTPOST ? "outpost" : "ordinary";
            applyProfile(run, enemy, role, roomId);
            if (ranged) { enemy.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BOW)); }
            enemy.setHealth(enemy.getMaxHealth()); enemy.setNoAi(boss && !run.record.nativeEntities && cn.saodg.platform.forge.SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get());
            enemy.setPersistenceRequired(); enemy.setCanPickUpLoot(false);
            var reinforcement = enemy.getAttribute(Attributes.SPAWN_REINFORCEMENTS_CHANCE);
            if (reinforcement != null) { reinforcement.setBaseValue(0); }
            String type = net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(enemy.getType()).toString();
            boolean required = boss || i < waveDefinition.starredCount();
            RunRecord.ManagedEntity registration = new RunRecord.ManagedEntity(enemy.getUUID(), progress.id(), roomId, type, boss, required, !boss && waveDefinition.isMiniboss(i),
                    cn.saodg.integration.NativeEncounterEntities.matches(enemy) || cn.saodg.platform.forge.RoomEnemyTypes.matchesSupport(enemy)
                            ? cn.saodg.integration.NativeEncounterEntities.equipmentHash(enemy) : "");
            instances.registerEnemy(run, registration);
            CompoundTag tag = enemyMetadataTag(run.record.id, progress.id(), roomId, progress.wave(),
                    !run.record.encounterTuning.profile().equals(cn.saodg.domain.encounter.EncounterProfile.LEGACY),
                    level(run).getGameTime() + cn.saodg.platform.forge.SaodgConfig.ENEMY_GLOW_DELAY_TICKS.get(),
                    boss, registration.miniboss(), required);
            enemy.getPersistentData().put("saodg", tag);
            prepared.add(enemy);
        }
        progress.beginWave(prepared.stream().filter(enemy -> run.record.managed.get(enemy.getUUID()).required()).map(Entity::getUUID).collect(java.util.stream.Collectors.toSet()));
        diagnose(run, roomId); instances.checkpoint(); // Persist planned UUIDs before entity joins/world callbacks.
        for (var enemy : prepared) {
            if (!instances.addRegisteredEnemy(run, enemy)) { throw new IOException("managed entity insertion failed"); }
            int index = prepared.indexOf(enemy);
            if (!boss && !run.record.nativeEntities && !cn.saodg.domain.encounter.RoomEnemyRoster.LARGE.contains(String.valueOf(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(enemy.getType()))) && enemy instanceof net.minecraft.world.entity.monster.Zombie zombie && cn.saodg.platform.forge.SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get() && !waveDefinition.behaviors().isEmpty()) { enemyCombat.register(run, roomId, zombie, waveDefinition.behaviors().get(index % waveDefinition.behaviors().size())); }
            if (!boss && waveDefinition.isMiniboss(index)) {
                enemy.setCustomName(run.record.nativeEntities ? Component.translatable("saodg.miniboss.native_name", enemy.getDisplayName()) : Component.translatable(waveDefinition.miniboss().name()));
                broadcast(run, "saodg.encounter.miniboss", roomId + 1, enemy.getDisplayName());
            }
            if (run.record.managed.get(enemy.getUUID()).required()) { enemy.setCustomName(Component.literal("★ ").append(enemy.getDisplayName().copy()).withStyle(net.minecraft.ChatFormatting.GOLD)); enemy.setCustomNameVisible(true); }
            else { enemy.setCustomNameVisible(false); }
        }
        arrived(run, prepared, boss);
        if (placed.kind() == Layout.Kind.ELITE) { broadcast(run, "saodg.encounter.elite_round", roomId + 1, progress.wave() + 1, waveDefinition.starredCount(), count - waveDefinition.starredCount()); }
        else if (placed.kind() == Layout.Kind.OUTPOST) { broadcast(run, "saodg.encounter.blood_round", roomId + 1, progress.wave() + 1, waveDefinition.starredCount(), count - waveDefinition.starredCount()); }
        else if (!boss) { broadcast(run, "saodg.encounter.fixed", roomId + 1, waveDefinition.starredCount(), count - waveDefinition.starredCount()); }
    }

    static String managedEntityRole(boolean boss, boolean miniboss, boolean required) {
        return boss ? "boss" : miniboss ? "miniboss" : required ? "required_enemy" : "ordinary_enemy";
    }

    static CompoundTag enemyMetadataTag(UUID runId, UUID encounterId, int roomId, int spawnWave, boolean tunedArrows,
            long glowAt, boolean boss, boolean miniboss, boolean required) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("schema", 1);
        tag.putUUID("run_id", runId);
        tag.putInt("spawn_wave", spawnWave);
        tag.putBoolean("tuned_arrows", tunedArrows);
        tag.putUUID("encounter_id", encounterId);
        tag.putInt("room_id", roomId);
        tag.putString("role", managedEntityRole(boss, miniboss, required));
        tag.putLong("glow_at", glowAt);
        tag.putString("reward_policy", "managed_completion");
        tag.putBoolean("starred", required);
        return tag;
    }

    void applyProfile(InstanceService.RuntimeRun run, Mob enemy, String role, int room) {
        var tuning = run.record.encounterTuning; var profile = tuning.profile(); var stats = profile.stats(role, room, String.valueOf(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(enemy.getType())));
        if (stats != null) {
            setAttribute(enemy, Attributes.MAX_HEALTH, stats.health() == 0 ? enemy.getMaxHealth() : stats.health());
            if (stats.attack() > 0) { setAttribute(enemy, Attributes.ATTACK_DAMAGE, stats.attack()); }
            setAttribute(enemy, Attributes.ARMOR, stats.armor()); setAttribute(enemy, Attributes.MOVEMENT_SPEED, stats.speed());
            setAttribute(enemy, Attributes.KNOCKBACK_RESISTANCE, stats.knockbackResistance());
        }
        var health = enemy.getAttribute(Attributes.MAX_HEALTH); var attack = enemy.getAttribute(Attributes.ATTACK_DAMAGE);
        if (health != null) { health.setBaseValue(Math.min(100000, health.getBaseValue() * tuning.healthMultiplier() * profile.healthGrowth(room))); }
        if (attack != null) { attack.setBaseValue(Math.min(1000, attack.getBaseValue() * tuning.attackMultiplier() * profile.attackGrowth(room))); }
    }
    private static void setAttribute(Mob enemy, net.minecraft.world.entity.ai.attributes.Attribute attribute, double value) {
        var instance = enemy.getAttribute(attribute); if (instance != null) { instance.setBaseValue(value); }
    }

    private void inspectRequired(InstanceService.RuntimeRun run, int roomId, EncounterProgress progress, RoomRuntime room, boolean expectLoaded) throws IOException {
        for (UUID id : run.record.managed.values().stream().filter(entity -> entity.room() == roomId).map(RunRecord.ManagedEntity::id).toList()) {
            if (run.record.confirmedEnemyDeaths.contains(id)) { continue; }
            if (progress.confirmed().contains(id)) { continue; }
            Entity entity = level(run).getEntity(id);
            if (entity == null || entity.isRemoved()) {
                if (!progress.required().contains(id)) { continue; }
                if (!expectLoaded) { continue; }
                if (deaths.containsKey(id) || enemyDeaths.containsKey(id)) { continue; }
                int missing = room.missing.merge(id, 1, Integer::sum);
                if (missing >= 20) {
                    progress.missing(id); diagnose(run, roomId); instances.checkpoint();
                    instances.abort(run.record.id, "required_enemy_missing:" + id); return;
                }
            } else {
                room.missing.remove(id);
                var metadata = entity.getPersistentData().getCompound("saodg");
                var registration = run.record.managed.get(id);
                if (registration.required() && metadata.contains("glow_at", net.minecraft.nbt.Tag.TAG_LONG)
                        && level(run).getGameTime() >= metadata.getLong("glow_at")) { entity.setGlowingTag(true); }
                Layout.PlacedRoom actual = roomAt(run, entity.blockPosition());
                var placed = run.layout.rooms().get(roomId); var definition = run.snapshot.rooms().get(placed.definitionId());
                if (actual == null || actual.index() != roomId || entity.getY() < definition.baseY() + 1 || entity.getY() >= definition.baseY() + definition.height()) {
                    BlockPos spawn = StructurePlacer.world(run.record.slot, placed, definition, definition.spawns().get(0));
                    if (!ReturnLocation.safe(level(run), spawn.getX() + .5, spawn.getY(), spawn.getZ() + .5)) { throw new IOException("enemy recovery point unsafe"); }
                    if (entity instanceof net.minecraft.world.entity.Mob mob) { mob.getNavigation().stop(); mob.setTarget(null); }
                    entity.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
                    entity.moveTo(spawn.getX() + .5, spawn.getY(), spawn.getZ() + .5, 0, 0);
                }
            }
        }
    }

    public void candidateDeath(LivingDeathEvent event) {
        UUID runId = instances.ownerOf(event.getEntity());
        if (runId == null) { return; }
        Entity source = event.getSource().getDirectEntity() instanceof Projectile ? event.getSource().getDirectEntity() : event.getSource().getEntity();
        source = ProjectileEffectScope.source(source);
        var candidate = new DeathCandidate(runId, event, server.getTickCount() + 1L, instances.contributingPlayer(source), instances.ownerOf(source),
                cn.saodg.integration.sao.SaoRescueHooks.nativeFinalDeath(event.getEntity(), event.getSource()));
        if (!(event.getEntity() instanceof ServerPlayer)) {
            if (!enemyDeaths.containsKey(event.getEntity().getUUID()) && enemyDeaths.size() >= 512) { ambiguousEnemyRuns.add(runId); return; }
            var candidates = enemyDeaths.computeIfAbsent(event.getEntity().getUUID(), ignored -> new ArrayList<>());
            if (candidates.stream().anyMatch(previous -> previous.event() == event)) { return; }
            candidates.removeIf(previous -> previous.event().isCanceled());
            if (candidates.size() >= 8) { ambiguousEnemyRuns.add(runId); return; }
            candidates.add(candidate); return;
        }
        deaths.compute(event.getEntity().getUUID(), (id, previous) -> previous == null || previous.event().isCanceled() ? candidate : previous);
    }

    public boolean hasPendingPlayerDeath(UUID runId) {
        return deaths.values().stream().anyMatch(c -> c.runId().equals(runId) && c.event().getEntity() instanceof ServerPlayer);
    }

    public void confirmDeaths() throws IOException {
        for (UUID runId : new ArrayList<>(ambiguousEnemyRuns)) {
            ambiguousEnemyRuns.remove(runId); var run = instances.run(runId);
            if (run != null && run.record.phase.isCombatTimed()) { instances.abort(runId, "ambiguous_enemy_death"); }
        }
        for (var entry : new ArrayList<>(enemyDeaths.entrySet())) {
            var due = entry.getValue().stream().filter(candidate -> candidate.due() <= server.getTickCount()).toList();
            if (due.isEmpty()) { continue; }
            entry.getValue().removeAll(due); if (entry.getValue().isEmpty()) { enemyDeaths.remove(entry.getKey()); }
            var valid = due.stream().filter(candidate -> !candidate.event().isCanceled()).toList(); if (valid.isEmpty()) { continue; }
            var selected = valid.stream().filter(candidate -> candidate.event().getSource().is(DamageTypes.GENERIC_KILL)).findFirst().orElse(valid.get(0));
            if (!selected.event().getSource().is(DamageTypes.GENERIC_KILL) && valid.stream().anyMatch(candidate -> !candidate.runId().equals(selected.runId())
                    || candidate.event().getEntity() != selected.event().getEntity() || !Objects.equals(candidate.actor(), selected.actor()) || !Objects.equals(candidate.sourceRun(), selected.sourceRun()))) {
                var run = instances.run(selected.runId()); if (run != null && run.record.phase.isCombatTimed()) { instances.abort(run.record.id, "ambiguous_enemy_death_source"); } continue;
            }
            deaths.put(entry.getKey(), selected);
        }
        for (var candidate : new ArrayList<>(deaths.entrySet())) {
            DeathCandidate death = candidate.getValue();
            if (server.getTickCount() < death.due()) { continue; }
            if (death.event().getEntity() instanceof ServerPlayer && instances.profiles().detected()) {
                var state = instances.profiles().downed(death.event().getEntity().getUUID());
                if (!state.known()) {
                    if (server.getTickCount() - death.due() <= 20) { continue; }
                    deaths.remove(candidate.getKey()); var pendingRun = instances.run(death.runId());
                    if (pendingRun != null) { instances.abort(pendingRun.record.id, "death_state_unknown"); } continue;
                }
                if (state.value()) { deaths.remove(candidate.getKey()); continue; }
            }
            deaths.remove(candidate.getKey());
            var run = instances.run(death.runId());
            if (run == null || !run.record.phase.isCombatTimed()) { continue; }
            LivingEntity entity = death.event().getEntity();
            boolean dead = entity.isDeadOrDying() && entity.getHealth() <= 0 && !entity.isAlive();
            if (death.event().isCanceled() || !dead || death.event().getSource().is(DamageTypes.GENERIC_KILL) && !death.nativeTimeout()) { continue; }
            if (entity instanceof ServerPlayer) {
                if (run.record.confirmedPlayerDeaths.add(entity.getUUID())) {
                    run.record.eliminated.add(entity.getUUID()); run.record.deaths++;
                    instances.checkpoint(); broadcast(run, "saodg.run.member_died", entity.getDisplayName(), run.record.deaths);
                }
                continue;
            }
            if (entity.getRemovalReason() != null && entity.getRemovalReason() != Entity.RemovalReason.KILLED) { continue; }
            RunRecord.ManagedEntity registration = run.record.managed.get(entity.getUUID());
            if (registration == null || !instances.isRegisteredEnemy(run, entity)) { continue; }
            RoomRuntime room = mutableRooms(run).get(registration.room());
            if (room == null) { continue; }
            EncounterProgress progress = room.encounter;
            if (room.boss != null) {
                if (registration.boss()) {
                    if (!room.boss.nativeBoss && !room.boss.stages.finalDeath()) { instances.abort(run.record.id, "boss_early_death"); continue; }
                } else { progress = room.boss.adds; }
            }
            boolean accepted = registration.required() ? progress != null && progress.confirmDeath(registration.encounterId(), entity.getUUID(), false, true)
                    : !run.record.confirmedEnemyDeaths.contains(entity.getUUID());
            if (accepted) {
                var nativeExperience = instances.nativeExperience();
                if (run.record.nativeExperienceReserved > 0 && (nativeExperience == null || !nativeExperience.healthy())) { throw new IOException("native XP journal unavailable before death confirmation"); }
                UUID nativeOperation;
                try { nativeOperation = nativeExperience == null ? null : nativeExperience.seal(run, registration, death.event(), death.actor(), death.sourceRun()); }
                catch (IOException error) { instances.abort(run.record.id, "native_xp_confirmation_failed"); throw error; }
                run.record.confirmedEnemyDeaths.add(entity.getUUID());
                if (nativeOperation != null) { run.record.nativeExperienceLinks.put(entity.getUUID(), nativeOperation); }
                UUID actor = death.actor();
                if (actor != null && run.record.members.contains(actor) && run.record.id.equals(death.sourceRun())) { run.record.recordAction(actor, "combat:" + entity.getUUID()); }
                diagnose(run, registration.room()); instances.checkpoint();
                if (nativeOperation != null) { nativeExperience.confirm(nativeOperation); }
                if (registration.boss()) { CombatEffects.burst(run, entity, CombatEffect.Kind.DEFEAT, CombatEffect.Style.BOSS, 14, 40); }
                else if (registration.required()) { CombatEffects.burst(run, entity, CombatEffect.Kind.DEFEAT, CombatEffect.Style.STARRED, 2.6, 18); }
                if (registration.required() && progress.state() == EncounterProgress.State.COMPLETED && (room.boss == null || registration.boss())) {
                    completeRoom(run, registration.room(), entity.blockPosition());
                } else if (registration.required() && progress.state() == EncounterProgress.State.BETWEEN_WAVES) {
                    var placed = run.layout.rooms().get(registration.room()); var definition = run.snapshot.rooms().get(placed.definitionId());
                    room.nextWave = server.getTickCount() + (placed.kind() == Layout.Kind.ELITE ? Math.min(20, run.snapshot.encounters().get(definition.encounter()).waves().get(progress.wave()).prepareTicks()) : run.snapshot.encounters().get(definition.encounter()).waves().get(progress.wave()).prepareTicks());
                }
                diagnose(run, registration.room()); instances.checkpoint();
            }
        }
    }

    private UUID playerOwner(Entity entity) { return instances.contributingPlayer(entity); }

    public void damage(LivingDamageEvent event) {
        UUID owner = instances.ownerOf(event.getEntity());
        var run = instances.run(owner);
        if (run == null || !run.record.phase.isCombatTimed()) { return; }
        var registration = run.record.managed.get(event.getEntity().getUUID());
        if (registration != null && registration.boss()) {
            RoomRuntime room = mutableRooms(run).get(registration.room());
            if (room != null && room.boss != null && !room.boss.nativeBoss) {
                event.setAmount(room.boss.stages.permittedDamage(event.getEntity().getHealth(), event.getEntity().getMaxHealth(), event.getAmount()));
            }
        }
        if (!Float.isFinite(event.getAmount()) || event.getAmount() <= 0 || participation.size() >= 2048) { return; }
        Entity source = event.getSource().getDirectEntity() instanceof Projectile ? event.getSource().getDirectEntity() : event.getSource().getEntity();
        if (source == null) { source = event.getSource().getDirectEntity(); }
        source = ProjectileEffectScope.source(source);
        if (source == null || !canDamage(source, event.getEntity())) { return; }
        UUID actor = null; String proof = "";
        UUID sourcePlayer = playerOwner(source);
        if (registration != null && sourcePlayer != null && (instances.effectAllowed(source) || Boolean.TRUE.equals(SkillAreaPolicy.permission(source, event.getEntity())))) {
            actor = sourcePlayer; proof = "combat:" + event.getEntity().getUUID();
        } else if (event.getEntity() instanceof ServerPlayer player && run.record.managed.containsKey(source.getUUID()) && instances.canAct(player.getUUID())) {
            actor = player.getUUID(); proof = "defend:" + source.getUUID();
        }
        if (actor != null && run.record.members.contains(actor) && (source instanceof Projectile || !run.record.eliminated.contains(actor))) {
            participation.putIfAbsent(actor + ":" + proof, new DamageCandidate(run.record.id, actor, proof, event, event.getEntity().getHealth(), server.getTickCount() + 1L));
        }
    }

    public void candidateRescue(ServerPlayer helper, ServerPlayer rescued) {
        if (!server.isSameThread() || helper == rescued || helper.server != server || rescued.server != server
                || server.getPlayerList().getPlayer(helper.getUUID()) != helper || server.getPlayerList().getPlayer(rescued.getUUID()) != rescued
                || !helper.isAlive() || !rescued.isAlive() || helper.distanceToSqr(rescued) > 9.00001 || rescues.size() >= 16
                || !cn.saodg.api.SaodgApi.canSupport(helper, rescued)) { return; }
        var run = instances.run(instances.ownerOf(rescued));
        if (run == null || !run.record.phase.isCombatTimed() || !run.record.members.contains(helper.getUUID())
                || run.record.eliminated.contains(helper.getUUID()) || run.record.eliminated.contains(rescued.getUUID())) { return; }
        rescues.putIfAbsent(rescued.getUUID(), new RescueCandidate(run.record.id, helper.getUUID(), rescued, server.getTickCount() + 1L));
    }

    public void confirmParticipation() {
        for (var entry : new ArrayList<>(rescues.entrySet())) {
            var proof = entry.getValue(); if (server.getTickCount() < proof.due()) { continue; }
            var state = instances.profiles().downed(proof.rescued().getUUID());
            if (!state.known() && server.getTickCount() - proof.due() <= 20) { continue; }
            rescues.remove(entry.getKey()); var run = instances.run(proof.run());
            if (run == null || !run.record.phase.isCombatTimed() || !state.known() || state.value()
                    || server.getPlayerList().getPlayer(proof.rescued().getUUID()) != proof.rescued() || !proof.rescued().isAlive()
                    || proof.rescued().getHealth() <= 0 || !run.record.id.equals(instances.ownerOf(proof.rescued()))) { continue; }
            run.record.recordAction(proof.actor(), "rescue:" + proof.rescued().getUUID());
        }
        for (var value : new ArrayList<>(participation.entrySet())) {
            var proof = value.getValue();
            if (server.getTickCount() < proof.due()) { continue; }
            participation.remove(value.getKey()); var run = instances.run(proof.run());
            if (run == null || !run.record.phase.isCombatTimed() || proof.event().isCanceled()
                    || !Float.isFinite(proof.event().getAmount()) || proof.event().getAmount() <= 0
                    || !Float.isFinite(proof.before()) || proof.event().getEntity().getHealth() >= proof.before()) { continue; }
            run.record.recordAction(proof.actor(), proof.proof());
        }
    }

    void completeRoom(InstanceService.RuntimeRun run, int index) throws IOException {
        completeRoom(run, index, null);
    }

    private void completeRoom(InstanceService.RuntimeRun run, int index, BlockPos defeatedAt) throws IOException {
        if (run.record.completed.contains(index) || !roomEvents.beforeClear(run, index)) { return; }
        run.record.completed.add(index);
        Layout.PlacedRoom placed = run.layout.rooms().get(index);
        if (placed.kind() == Layout.Kind.OUTPOST) {
            // Completion is driven by confirmed final-wave star deaths. Keep the durable
            // one-use boss credential, without a pickup delaying the physical portal.
            run.record.keys++; run.record.phase = RunPhase.BOSS_READY; run.record.revision++;
        } else if (run.record.routePolicy == 1 && run.bloodRoute.keySources().containsValue(index)) {
            var definition = run.snapshot.rooms().get(placed.definitionId());
            var at = StructurePlacer.world(run.record.slot, placed, definition, definition.arrival());
            if (defeatedAt != null && roomAt(run, defeatedAt) == placed && ReturnLocation.safe(level(run), defeatedAt.getX() + .5, defeatedAt.getY(), defeatedAt.getZ() + .5)) { at = defeatedAt; }
            var key = SaodgRegistries.DUNGEON_KEY.get().create(level(run));
            if (key == null) { throw new IOException("key factory failed"); }
            key.moveTo(at.getX() + .5, at.getY(), at.getZ() + .5, 0, 0);
            run.record.pendingKeys.put(index, key.getUUID()); instances.checkpoint();
            if (!level(run).addFreshEntity(key)) { throw new IOException("key insertion rejected"); }
            DungeonSounds.at(run, level(run), at, Cue.KEY_SPAWN);
            broadcast(run, "saodg.key.spawned", (cn.saodg.platform.forge.SaodgConfig.KEY_AUTO_PICKUP_TICKS.get() + 19) / 20);
        }
        instances.checkpoint(); updateDoors(run); broadcast(run, "saodg.room.completed", index + 1);
        if (placed.kind() == Layout.Kind.OUTPOST) { broadcast(run, "saodg.boss.ready", run.record.revision); }
        if (placed.kind() != Layout.Kind.BOSS) {
            var definition = run.snapshot.rooms().get(placed.definitionId());
            DungeonSounds.at(run, level(run), StructurePlacer.world(run.record.slot, placed, definition, definition.arrival()), Cue.ROOM_CLEAR);
        }
        roomEvents.cleared(run, index);
        if (placed.kind() == Layout.Kind.BOSS) { instances.completePrototype(run, score(run)); }
    }

    private void tickKeys(InstanceService.RuntimeRun run) throws IOException {
        for (var entry : new ArrayList<>(run.record.pendingKeys.entrySet())) {
            Entity entity = level(run).getEntity(entry.getValue());
            if (!(entity instanceof cn.saodg.platform.forge.entity.DungeonKey key)) { throw new IOException("pending key missing"); }
            boolean nearby = onlineAlive(run).stream().anyMatch(player -> !player.isSpectator() && instances.canAct(player.getUUID())
                    && run.record.id.equals(instances.ownerOf(player)) && legalPosition(run, player)
                    && player.level() == level(run) && player.distanceToSqr(key) <= Math.pow(cn.saodg.platform.forge.SaodgConfig.KEY_PICKUP_RADIUS.get(), 2) && player.hasLineOfSight(key));
            if (!nearby && key.tickCount < cn.saodg.platform.forge.SaodgConfig.KEY_AUTO_PICKUP_TICKS.get()) { continue; }
            run.record.pendingKeys.remove(entry.getKey());
            if (run.layout.rooms().get(entry.getKey()).kind() == Layout.Kind.OUTPOST) {
                run.record.keys++; run.record.phase = RunPhase.BOSS_READY;
            }
            run.record.revision++; instances.checkpoint(); key.discard(); updateDoors(run);
            DungeonSounds.party(server, run, Cue.KEY_PICKUP);
            broadcast(run, "saodg.key.collected");
            if (run.record.phase == RunPhase.BOSS_READY) { broadcast(run, "saodg.boss.ready", run.record.revision); }
            else { broadcast(run, "saodg.route.key_earned", run.bloodRoute.keys(run.record.availableKeyRooms(), run.record.openedRouteDoors)); }
        }
    }

    public Score score(InstanceService.RuntimeRun run) {
        int total = 0, done = 0, puzzles = 0, solved = 0, secrets = 0;
        for (var placed : run.layout.rooms()) {
            if (Set.of(Layout.Kind.COMBAT, Layout.Kind.ELITE, Layout.Kind.OUTPOST).contains(placed.kind())) { total++; if (run.record.completed.contains(placed.index())) { done++; } }
            if (placed.kind() == Layout.Kind.PUZZLE) { puzzles++; if (run.record.completed.contains(placed.index()) && !run.record.failedPuzzles.contains(placed.index())) { solved++; } }
            secrets += run.snapshot.rooms().get(placed.definitionId()).secrets().size();
        }
        return Score.calculate(done, total, run.record.completed.contains(bossRoom(run).index()), run.record.secrets.size(), secrets,
                solved, puzzles, run.record.elapsed, run.record.targetTicks, run.record.limitTicks, run.record.deaths);
    }

    private boolean ordinaryCombatCleared(InstanceService.RuntimeRun run) {
        if (run.record.routePolicy == 1) { return run.bloodRoute.ready(run.record.completed); }
        return run.layout.rooms().stream().filter(r -> r.kind() == Layout.Kind.COMBAT || r.kind() == Layout.Kind.ELITE).allMatch(r -> run.record.completed.contains(r.index()));
    }
    private int aliveRegistered(InstanceService.RuntimeRun run) { return (int) run.record.managed.keySet().stream().filter(id -> !run.record.confirmedEnemyDeaths.contains(id)).count(); }
    private int globalAlive() { return instances.runs().stream().mapToInt(this::aliveRegistered).sum(); }
    public Layout.PlacedRoom roomAt(InstanceService.RuntimeRun run, BlockPos pos) {
        Cell cell = new Cell(Math.floorDiv(pos.getX() - run.record.slot * 1024, RoomGeometry.CELL_STRIDE), Math.floorDiv(pos.getZ(), RoomGeometry.CELL_STRIDE));
        return run.layout.rooms().stream().filter(r -> r.occupied().contains(cell)).findFirst().orElse(null);
    }
    private Layout.PlacedRoom bossRoom(InstanceService.RuntimeRun run) { return run.layout.rooms().stream().filter(r -> r.kind() == Layout.Kind.BOSS).findFirst().orElseThrow(); }
    private List<ServerPlayer> onlineAlive(InstanceService.RuntimeRun run) {
        return run.record.members.stream().filter(id -> !run.record.eliminated.contains(id)).map(server.getPlayerList()::getPlayer)
                .filter(Objects::nonNull).filter(ServerPlayer::isAlive).filter(p -> p.level() == level(run)).filter(p -> instances.canAct(p.getUUID())).toList();
    }
    private boolean locked(InstanceService.RuntimeRun run, Layout.Link link) {
        if (link.bossLock() && !run.record.bossGateOpened) { return true; }
        if (run.record.routePolicy == 1) { return run.bloodRoute.locked(run.layout.links().indexOf(link), run.record.openedRouteDoors); }
        for (int endpoint : new int[] {link.a(), link.b()}) {
            RoomRuntime room = mutableRooms(run).get(endpoint);
            if (room != null && room.encounter != null && !run.record.completed.contains(endpoint)) { return true; }
        }
        return false;
    }
    public boolean isLinkLocked(InstanceService.RuntimeRun run, Layout.Link link) { return locked(run, link); }
    private boolean canCross(InstanceService.RuntimeRun run, int from, int to) {
        return run.layout.links().stream().anyMatch(link -> !link.portal() && ((link.a() == from && link.b() == to) || (link.b() == from && link.a() == to)) && !locked(run, link));
    }
    public boolean canMoveBetween(InstanceService.RuntimeRun run, int from, int to) { return from == to || canCross(run, from, to); }
    public void authorizedSkillLocation(InstanceService.RuntimeRun run, Entity entity) {
        if (!(entity instanceof ServerPlayer player) || !run.record.members.contains(player.getUUID()) || run.record.eliminated.contains(player.getUUID())) { return; }
        var room = roomAt(run, player.blockPosition()); if (room != null) { lastRoom.put(new MemberKey(run.record.id, player.getUUID()), room.index()); }
    }
    public boolean legalPosition(InstanceService.RuntimeRun run, Entity entity) {
        if (run.layout == null || entity.level() != level(run) || !instances.inside(run, entity.blockPosition())) { return false; }
        if (entity instanceof Projectile projectile) { return instances.projectiles().legalPosition(run, projectile); }
        var actual = roomAt(run, entity.blockPosition()); if (actual == null) { return false; }
        if (entity instanceof ServerPlayer player) {
            Integer previous = lastRoom.get(new MemberKey(run.record.id, player.getUUID()));
            return previous != null && canMoveBetween(run, previous, actual.index());
        }
        var registration = run.record.managed.get(entity.getUUID());
        if (registration != null) { return registration.room() == actual.index(); }
        return instances.companions().legalPosition(run, entity, actual.index());
    }
    public boolean canDamage(Entity source, Entity target) {
        source = ProjectileEffectScope.source(source);
        Boolean projectileEffect = ProjectileEffectScope.permission(source, target);
        if (projectileEffect != null) { return projectileEffect; }
        if (source instanceof Projectile projectile) { return instances.projectiles().canHit(projectile, target); }
        var run = instances.run(instances.ownerOf(target));
        UUID actor = instances.contributingPlayer(source);
        if (run == null || !run.record.phase.isCombatTimed() || source.level() != level(run) || target.level() != level(run)
                || !legalPosition(run, source) || !legalPosition(run, target)
                || !instances.inside(run, source.blockPosition()) || !instances.inside(run, target.blockPosition())
                || !run.record.id.equals(instances.ownerOf(source))) { return false; }
        Boolean area = SkillAreaPolicy.permission(source, target);
        if (area != null) { return area; }
        if (!instances.effectAllowed(source)) { return false; }
        Layout.PlacedRoom from = roomAt(run, source.blockPosition()), to = roomAt(run, target.blockPosition());
        if (run.record.phase == RunPhase.BOSS_ACTIVE && (from == null || to == null || from.index() != bossRoom(run).index() || to.index() != bossRoom(run).index())) { return false; }
        return from != null && to != null && (from.index() == to.index() || canCross(run, from.index(), to.index()));
    }
    private void verifyDoorBlocks(InstanceService.RuntimeRun run) throws IOException {
        for (var link : run.layout.links()) { for (int endpoint : new int[] {link.a(), link.b()}) {
            var placed = run.layout.rooms().get(endpoint);
            if (link.portal() && placed.kind() == Layout.Kind.BOSS) { continue; }
            if (authoredPortal(run, placed, link)) {
                for (BlockPos pos : bossPortalCells(run)) {
                    var actual = level(run).getBlockState(pos);
                    if (level(run).getBlockEntity(pos) != null || !actual.isAir() && !actual.is(SaodgRegistries.BLOOD_PORTAL.get())) { throw new IOException("saodg.route.foreign_door"); }
                }
                continue;
            }
            var port = RoomGeometry.doorway(Layout.port(placed, endpoint == link.a() ? link.portA() : link.portB()), link.portal());
            BlockPos base = StructurePlacer.origin(run.record.slot, placed);
            for (BlockPos pos : BlockPos.betweenClosed(base.offset(port.min().x(), port.min().y(), port.min().z()), base.offset(port.max().x(), port.max().y(), port.max().z()))) {
                var actual = level(run).getBlockState(pos);
                if (level(run).getBlockEntity(pos) != null || !(link.portal() && actual.is(Blocks.STONE_BRICKS)) && !cn.saodg.platform.forge.DoorwayBlocks.ownedDoorState(actual)) {
                    throw new IOException("saodg.route.foreign_door");
                }
            }
        } }
    }
    public int routeDoor(InstanceService.RuntimeRun run, int room, BlockPos position) {
        if (run.record.routePolicy != 1 || run.bloodRoute == null) { return -1; }
        for (int index : run.bloodRoute.keySources().keySet()) {
            var link = run.layout.links().get(index); if (link.a() != room && link.b() != room) { continue; }
            var placed = run.layout.rooms().get(room); var port = RoomGeometry.doorway(Layout.port(placed, link.a() == room ? link.portA() : link.portB()), link.portal());
            var origin = StructurePlacer.origin(run.record.slot, placed);
            if (position.getX() >= origin.getX() + port.min().x() && position.getX() <= origin.getX() + port.max().x()
                    && position.getY() >= origin.getY() + port.min().y() && position.getY() <= origin.getY() + port.max().y()
                    && position.getZ() >= origin.getZ() + port.min().z() && position.getZ() <= origin.getZ() + port.max().z()) { return index; }
        }
        return -1;
    }
    private void updateDoors(InstanceService.RuntimeRun run) throws IOException {
        verifyDoorBlocks(run);
        for (Layout.Link link : run.layout.links()) {
            boolean closed = link.portal() || locked(run, link);
            BlockPos openedAt = null;
            for (int endpoint : new int[] {link.a(), link.b()}) {
                var placed = run.layout.rooms().get(endpoint);
                if (link.portal() && placed.kind() == Layout.Kind.BOSS) { continue; }
                if (authoredPortal(run, placed, link)) {
                    var scene = run.snapshot.rooms().get(placed.definitionId()).portalScene();
                    var facing = scene.facing().rotate(placed.rotation());
                    var state = SaodgRegistries.BLOOD_PORTAL.get().defaultBlockState().setValue(cn.saodg.platform.forge.block.BloodPortalBlock.AXIS,
                            facing.dx == 0 ? net.minecraft.core.Direction.Axis.X : net.minecraft.core.Direction.Axis.Z);
                    var cells = bossPortalCells(run);
                    boolean opening = run.record.phase == RunPhase.BOSS_READY
                            && cells.stream().noneMatch(pos -> level(run).getBlockState(pos).is(SaodgRegistries.BLOOD_PORTAL.get()));
                    for (BlockPos pos : cells) { level(run).setBlock(pos, run.record.phase == RunPhase.BOSS_READY ? state : Blocks.AIR.defaultBlockState(), 2 | 16); }
                    if (opening) { cn.saodg.platform.forge.RunePortalEffects.opened(run, level(run), cells); }
                    continue;
                }
                var port = RoomGeometry.doorway(Layout.port(placed, endpoint == link.a() ? link.portA() : link.portB()), link.portal());
                BlockPos base = StructurePlacer.origin(run.record.slot, placed);
                boolean opened = false;
                for (BlockPos pos : BlockPos.betweenClosed(base.offset(port.min().x(), port.min().y(), port.min().z()), base.offset(port.max().x(), port.max().y(), port.max().z()))) {
                    var state = cn.saodg.platform.forge.DoorwayBlocks.state(port, base, pos, true, closed, link.bossLock(),
                            run.record.routePolicy == 1 && run.bloodRoute.keySources().containsKey(run.layout.links().indexOf(link)));
                    if (link.portal()) { state = Blocks.STONE_BRICKS.defaultBlockState(); }
                    if (!link.portal() && closed && link.bossLock() && placed.kind() == Layout.Kind.OUTPOST && run.record.phase == RunPhase.BOSS_READY
                            && cn.saodg.platform.forge.DoorwayBlocks.portalCell(port, base, pos)) { state = cn.saodg.platform.forge.DoorwayBlocks.portalState(port); }
                    if (!link.portal() && !closed && !level(run).getBlockState(pos).isAir() && state.isAir()) { opened = true; }
                    level(run).setBlock(pos, state, 2 | 16);
                }
                if (opened) {
                    var center = base.offset((port.min().x() + port.max().x()) / 2, port.min().y() + 1, (port.min().z() + port.max().z()) / 2);
                    openedAt = openedAt == null ? center : new BlockPos((openedAt.getX() + center.getX()) / 2,
                            (openedAt.getY() + center.getY()) / 2, (openedAt.getZ() + center.getZ()) / 2);
                }
                if (link.portal() && placed.kind() == Layout.Kind.OUTPOST) {
                    BlockPos inner = base.offset(-port.facing().dx, 0, -port.facing().dz);
                    for (BlockPos pos : BlockPos.betweenClosed(inner.offset(port.min().x(), port.min().y(), port.min().z()), inner.offset(port.max().x(), port.max().y(), port.max().z()))) {
                        if (!cn.saodg.platform.forge.DoorwayBlocks.portalCell(port, inner, pos)) { continue; }
                        var actual = level(run).getBlockState(pos);
                        if (level(run).getBlockEntity(pos) != null || !actual.isAir() && !actual.is(SaodgRegistries.BLOOD_PORTAL.get())) { throw new IOException("saodg.route.foreign_door"); }
                        level(run).setBlock(pos, run.record.phase == RunPhase.BOSS_READY ? cn.saodg.platform.forge.DoorwayBlocks.portalState(port) : Blocks.AIR.defaultBlockState(), 2 | 16);
                    }
                }
            }
            if (openedAt != null) { DungeonSounds.at(run, level(run), openedAt, Cue.DOOR_OPEN); }
        }
    }

    public boolean interact(ServerPlayer player, BlockPos position) throws IOException {
        if (instances.settlement().interact(player, position)) { return true; }
        if (!server.isSameThread() || player.server != server || server.getPlayerList().getPlayer(player.getUUID()) != player || !player.isAlive() || player.isSpectator() || player.hasDisconnected()) { return false; }
        var run = instances.run(instances.ownerOf(player));
        if (run == null || !instances.healthy() || !run.record.phase.isCombatTimed() || player.level() != level(run)
                || !instances.canAct(player.getUUID()) || !legalPosition(run, player)
                || !roomInteraction.reachable(player, position)) { return false; }
        int tick = server.getTickCount();
        MemberKey key = new MemberKey(run.record.id, player.getUUID());
        Layout.PlacedRoom placed = roomAt(run, player.blockPosition());
        if (placed == null || !run.record.discovered.contains(placed.index()) || !run.record.members.contains(player.getUUID()) || run.record.eliminated.contains(player.getUUID())
                || routeDoor(run, placed.index(), position) < 0
                        && (roomAt(run, position) == null || roomAt(run, position).index() != placed.index())) { return false; }
        if (routeDoor(run, placed.index(), position) >= 0) {
            int door = routeDoor(run, placed.index(), position);
            MemberKey doorMember = new MemberKey(run.record.id, player.getUUID());
            if (server.getTickCount() - requestTicks.getOrDefault(doorMember, Integer.MIN_VALUE / 2) < 4) { return true; }
            requestTicks.put(doorMember, server.getTickCount());
            if (run.record.openedRouteDoors.contains(door)) { return true; }
            if (!run.bloodRoute.canOpen(door, run.record.availableKeyRooms(), run.record.openedRouteDoors)) {
                DungeonSounds.personal(player, Cue.DOOR_LOCKED);
                InstanceMessages.chat(player, 20, "saodg.route.need_key"); return true;
            }
            verifyDoorBlocks(run);
            run.record.openedRouteDoors.add(door); run.record.revision++; instances.checkpoint(); updateDoors(run);
            broadcast(run, "saodg.route.opened", run.bloodRoute.keys(run.record.availableKeyRooms(), run.record.openedRouteDoors)); return true;
        }
        var definition = run.snapshot.rooms().get(placed.definitionId());
        if (tick - requestTicks.getOrDefault(key, Integer.MIN_VALUE / 2) < 4) {
            // Consume duplicate/offhand uses of owned controls, without advancing them or falling through to compass/item use.
            var markers = new ArrayList<Point>(definition.secrets()); markers.addAll(definition.controls()); markers.addAll(definition.bossSeals());
            definition.secretScenes().forEach(scene -> markers.add(scene.clue()));
            if (definition.puzzleScene() != null) { markers.add(definition.puzzleScene().clue()); markers.add(definition.puzzleScene().reset()); }
            return markers.stream().anyMatch(marker -> position.equals(StructurePlacer.world(run.record.slot, placed, definition, marker)));
        }
        requestTicks.put(key, tick);
        if (secrets.interact(run, placed, definition, player, position)) { return true; }
        RoomRuntime room = mutableRooms(run).get(placed.index());
        if (room != null && room.puzzle != null && run.record.phase != RunPhase.BOSS_ACTIVE && definition.puzzleScene() != null) {
            var scene = definition.puzzleScene();
            if (position.equals(StructurePlacer.world(run.record.slot, placed, definition, scene.clue()))) { hintPuzzle(player); return true; }
            if (position.equals(StructurePlacer.world(run.record.slot, placed, definition, scene.reset()))) {
                if (room != null && room.puzzle != null && room.puzzle.shortCircuited()) { showPuzzleState(player, room.puzzle); return true; }
                if (room.puzzle.canStartMotor()) { startMotor(player); return true; }
                if (room.puzzle.type().equals("circuit")) {
                    if (player.isShiftKeyDown() && !room.puzzle.completed()) { resetPuzzle(player); }
                    else { showContactorStep(player, room.puzzle); }
                    return true;
                }
                if (!player.isShiftKeyDown()) { player.sendSystemMessage(Component.translatable("saodg.puzzle.reset_crouch")); }
                else { resetPuzzle(player); } return true;
            }
        }
        if (room != null && room.boss != null && room.boss.stages.phase() == SentinelStages.Phase.SEALS) {
            for (int seal = 0; seal < 2; seal++) {
                BlockPos marker = StructurePlacer.world(run.record.slot, placed, definition, definition.bossSeals().get(seal));
                if (position.equals(marker)) {
                    if (room.boss.stages.activateSeal(seal, false)) {
                        run.record.recordAction(player.getUUID(), "boss_seal:" + placed.index() + ":" + seal); diagnose(run, placed.index()); instances.checkpoint();
                        broadcast(run, "saodg.boss.seal", seal + 1);
                        DungeonSounds.at(run, level(run), marker, Cue.SEAL_ACTIVATE);
                    }
                    return true;
                }
            }
        }
        if (room == null || room.puzzle == null || run.record.phase == RunPhase.BOSS_ACTIVE) { return false; }
        for (int control = 0; control < 3; control++) {
            Point local = definition.controls().get(control);
            if (position.equals(StructurePlacer.world(run.record.slot, placed, definition, local))) {
                if (room.puzzle.shortCircuited()) { showPuzzleState(player, room.puzzle); return true; }
                long previousRevision = room.puzzle.revision();
                if (room.puzzle.interact(control, player.getUUID(), tick)) {
                    for (UUID contributor : room.puzzle.contributors()) { run.record.recordAction(contributor, "puzzle:" + placed.index()); }
                    completeRoom(run, placed.index());
                }
                if (room.puzzle.circuitBonusCompleted() && run.record.circuitBonuses.add(placed.index())) {
                    for (UUID contributor : room.puzzle.bonusContributors()) { run.record.recordAction(contributor, "circuit_bonus:" + placed.index()); }
                    diagnose(run, placed.index()); instances.checkpoint();
                    broadcast(run, "saodg.puzzle.circuit_bonus", run.record.rewardTuning.circuitBonus());
                    DungeonSounds.at(run, level(run), position, Cue.ROOM_CLEAR);
                }
                if (room.puzzle.type().equals("circuit") && room.puzzle.revision() == previousRevision && !room.puzzle.circuitBonusCompleted()) {
                    player.sendSystemMessage(Component.translatable("saodg.puzzle.contactor_blocked"));
                }
                renderPuzzle(run, placed.index(), room.puzzle);
                if (room.puzzle.revision() != previousRevision && !room.puzzle.shortCircuited()) {
                    DungeonSounds.at(run, level(run), position, Cue.PUZZLE_CLICK);
                }
                if (room.puzzle.shortCircuited()) {
                    // Resolve the room for traversal, but persist failure separately from solved rooms.
                    if (!room.puzzle.completed()) { run.record.failedPuzzles.add(placed.index()); }
                    run.record.completed.add(placed.index()); diagnose(run, placed.index()); instances.checkpoint(); updateDoors(run);
                    room.shortCircuitActor = player.getUUID(); room.shortCircuitStrikeAt = tick + 12;
                    level(run).sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION_EMITTER, position.getX() + .5, position.getY() + .5, position.getZ() + .5, 1, 0, 0, 0, 0);
                    level(run).playSound(null, position, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE, net.minecraft.sounds.SoundSource.BLOCKS, 1.5F, .8F);
                    player.hurt(level(run).damageSources().explosion(null, null), 6);
                    broadcast(run, room.puzzle.completed() ? "saodg.puzzle.motor_short_circuit" : "saodg.puzzle.short_circuit", placed.index() + 1);
                }
                showPuzzleState(player, room.puzzle); diagnose(run, placed.index()); return true;
            }
        }
        return false;
    }
    public void resetPuzzle(ServerPlayer player) throws IOException {
        var run = instances.run(instances.ownerOf(player));
        if (run == null || !instances.healthy() || run.record.phase == RunPhase.BOSS_ACTIVE || !run.record.phase.isCombatTimed()
                || !instances.canAct(player.getUUID()) || !legalPosition(run, player)) { throw new IllegalStateException("saodg.error.puzzle_state"); }
        var placed = roomAt(run, player.blockPosition());
        RoomRuntime room = placed == null ? null : mutableRooms(run).get(placed.index());
        if (room == null || room.puzzle == null) { throw new IllegalStateException("saodg.error.puzzle_state"); }
        var definition = run.snapshot.rooms().get(placed.definitionId());
        if (room.puzzle.shortCircuited()) { throw new IllegalStateException("saodg.puzzle.short_failed"); }
        if (definition.puzzleScene() != null && !roomInteraction.reachable(player, StructurePlacer.world(run.record.slot, placed, definition, definition.puzzleScene().reset()))) { throw new IllegalStateException("saodg.ui.puzzle_approach"); }
        room.puzzle.reset(); renderPuzzle(run, placed.index(), room.puzzle); showPuzzleState(player, room.puzzle); diagnose(run, placed.index());
        DungeonSounds.personal(player, Cue.PUZZLE_RESET);
    }
    public void startMotor(ServerPlayer player) throws IOException {
        var run = instances.run(instances.ownerOf(player));
        if (!server.isSameThread() || player.server != server || server.getPlayerList().getPlayer(player.getUUID()) != player
                || !player.isAlive() || player.isSpectator() || player.hasDisconnected()
                || run == null || !instances.healthy() || !run.record.phase.isCombatTimed() || run.record.phase == RunPhase.BOSS_ACTIVE
                || !instances.canAct(player.getUUID()) || !legalPosition(run, player)) { throw new IllegalStateException("saodg.error.puzzle_state"); }
        var placed = roomAt(run, player.blockPosition());
        var room = placed == null ? null : mutableRooms(run).get(placed.index());
        if (room == null || room.puzzle == null || !room.puzzle.canStartMotor()) { throw new IllegalStateException("saodg.error.puzzle_state"); }
        var definition = run.snapshot.rooms().get(placed.definitionId());
        if (definition.puzzleScene() == null || !roomInteraction.reachable(player, StructurePlacer.world(run.record.slot, placed, definition, definition.puzzleScene().reset()))) {
            throw new IllegalStateException("saodg.ui.puzzle_approach");
        }
        if (room.puzzle.startMotor(player.getUUID(), server.getTickCount())) {
            renderPuzzle(run, placed.index(), room.puzzle); diagnose(run, placed.index()); instances.checkpoint();
            DungeonSounds.personal(player, Cue.PUZZLE_CLICK); showContactorStep(player, room.puzzle);
        }
    }
    public void hintPuzzle(ServerPlayer player) {
        var run = instances.run(instances.ownerOf(player));
        if (run == null || !instances.healthy() || !run.record.phase.isCombatTimed() || run.record.phase == RunPhase.BOSS_ACTIVE || !instances.canAct(player.getUUID()) || !legalPosition(run, player)) { throw new IllegalStateException("saodg.error.puzzle_state"); }
        var placed = roomAt(run, player.blockPosition()); var room = placed == null ? null : mutableRooms(run).get(placed.index());
        if (room == null || room.puzzle == null) { throw new IllegalStateException("saodg.error.puzzle_state"); }
        var definition = run.snapshot.rooms().get(placed.definitionId());
        if (definition.puzzleScene() != null && !roomInteraction.reachable(player, StructurePlacer.world(run.record.slot, placed, definition, definition.puzzleScene().clue()))) { throw new IllegalStateException("saodg.ui.puzzle_approach"); }
        showPuzzle(player, room.puzzle);
    }
    public void refreshPuzzle(InstanceService.RuntimeRun run, int roomId) {
        var room = mutableRooms(run).get(roomId); if (room != null && room.puzzle != null) { renderPuzzle(run, roomId, room.puzzle); diagnose(run, roomId); }
    }
    private void showPuzzleState(ServerPlayer player, PuzzleProgress puzzle) {
        if (puzzle.type().equals("circuit")) { showContactorStep(player, puzzle); return; }
        if (puzzle.shortCircuited()) { player.sendSystemMessage(Component.translatable("saodg.puzzle.short_failed")); return; }
        player.sendSystemMessage(Component.translatable(puzzle.completed() ? "saodg.puzzle.completed" : "saodg.puzzle.state", puzzle.progress(), puzzle.failureRecorded() ? 1 : 0));
        if (puzzle.statePuzzle() && !puzzle.completed()) { showPuzzle(player, puzzle); }
    }
    private void renderPuzzle(InstanceService.RuntimeRun run, int index, PuzzleProgress puzzle) {
        var placed = run.layout.rooms().get(index); var definition = run.snapshot.rooms().get(placed.definitionId());
        var updates = new java.util.LinkedHashMap<BlockPos, net.minecraft.world.level.block.state.BlockState>();
        for (int i = 0; i < 3; i++) {
            var marker = StructurePlacer.world(run.record.slot, placed, definition, definition.controls().get(i));
            var block = puzzle.type().equals("light") ? puzzle.mirrors().get(i) == 0 ? Blocks.WHITE_WOOL : Blocks.BLACK_WOOL
                    : puzzle.type().equals("circuit") ? (puzzle.controlValues().get(i) == 1 ? Blocks.LIME_WOOL : Blocks.WHITE_WOOL)
                    : puzzle.statePuzzle() ? switch (puzzle.controlValues().get(i)) {
                        case 0 -> Blocks.RED_WOOL; case 1 -> Blocks.WHITE_WOOL; case 2 -> Blocks.LIME_WOOL;
                        default -> Blocks.BLUE_WOOL;
                    }
                    : puzzle.activeControls().contains(i) ? Blocks.LIME_WOOL : i == 0 ? Blocks.RED_WOOL : i == 1 ? Blocks.GREEN_WOOL : Blocks.BLUE_WOOL;
            updates.put(marker, block.defaultBlockState());
        }
        if (puzzle.statePuzzle() && definition.puzzleScene() != null) {
            var indicators = definition.puzzleScene().indicators(); var shown = puzzle.displayValues(); var targets = puzzle.targetValues();
            for (int i = 0; i < indicators.size(); i++) {
                updates.put(StructurePlacer.world(run.record.slot, placed, definition, indicators.get(i)),
                        (puzzle.shortCircuited() ? Blocks.RED_WOOL : shown.get(i).equals(targets.get(i)) ? Blocks.LIME_WOOL : Blocks.GRAY_WOOL).defaultBlockState());
            }
        }
        // Validate every owned marker before writing any; foreign blocks/entities are never replaced.
        var owned = java.util.Set.of(Blocks.RED_WOOL, Blocks.GREEN_WOOL, Blocks.BLUE_WOOL, Blocks.LIME_WOOL,
                Blocks.WHITE_WOOL, Blocks.BLACK_WOOL, Blocks.GRAY_WOOL);
        for (var marker : updates.keySet()) {
            if (!owned.contains(level(run).getBlockState(marker).getBlock()) || level(run).getBlockEntity(marker) != null) {
                throw new IllegalStateException("puzzle presentation ownership lost: " + marker);
            }
        }
        updates.forEach((marker, state) -> level(run).setBlock(marker, state, 2));
    }
    private void showContactorStep(ServerPlayer player, PuzzleProgress puzzle) {
        long tick = server.getTickCount();
        player.sendSystemMessage(Component.translatable(puzzle.contactorGuidance(tick)));
        if (puzzle.remainingTicks(tick) > 0) {
            player.sendSystemMessage(Component.translatable("saodg.ui.contactor_wait", String.format(java.util.Locale.ROOT, "%.1f", puzzle.remainingTicks(tick) / 20.0)));
        }
    }
    private void showPuzzle(ServerPlayer player, PuzzleProgress puzzle) {
        if (puzzle.type().equals("circuit")) {
            if (!puzzle.circuitBonusCompleted()) {
                var run = instances.run(instances.ownerOf(player));
                if (run != null) { player.sendSystemMessage(Component.translatable("saodg.puzzle.motor_reward_hint", run.record.rewardTuning.circuitBonus())); }
            }
            if (puzzle.completed()) { player.sendSystemMessage(Component.translatable(puzzle.motorStatus(server.getTickCount()))); }
            var contacts = Component.empty();
            String[] names = {"KM1", "KMY", "KMD"};
            for (int i = 0; i < 3; i++) {
                if (i > 0) { contacts.append(" | "); }
                contacts.append(names[i] + "：").append(Component.translatable(puzzle.controlValues().get(i) == 1
                        ? "saodg.puzzle.contactor_closed" : "saodg.puzzle.contactor_open"));
            }
            player.sendSystemMessage(Component.translatable(puzzle.motorStarted() ? "saodg.puzzle.circuit_delta" : "saodg.puzzle.circuit", contacts));
            showContactorStep(player, puzzle);
            return;
        }
        if (puzzle.shortCircuited()) { player.sendSystemMessage(Component.translatable("saodg.puzzle.short_failed")); return; }
        if (puzzle.completed() && !puzzle.motorStarted()) { player.sendSystemMessage(Component.translatable("saodg.puzzle.completed")); return; }
        if (puzzle.type().equals("light")) {
            player.sendSystemMessage(Component.translatable("saodg.puzzle.light", puzzle.mirrors().get(0) == 0 ? "/" : "\\",
                    puzzle.mirrors().get(1) == 0 ? "/" : "\\", puzzle.mirrors().get(2) == 0 ? "/" : "\\"));
        } else if (puzzle.statePuzzle()) {
            player.sendSystemMessage(Component.translatable("saodg.puzzle." + puzzle.type(), puzzle.controlValues().toString(), puzzle.displayValues().toString(), puzzle.targetValues().toString()));
        } else {
            player.sendSystemMessage(Component.translatable("saodg.puzzle." + puzzle.type(), puzzle.sequence().get(0) + 1,
                    puzzle.sequence().get(1) + 1, puzzle.sequence().get(2) + 1, puzzle.progress()));
        }
    }

    /** Retain the old command/packet intent for compatibility, but only the physical blood portal starts combat. */
    public void readyBoss(ServerPlayer player, long expectedRevision) throws IOException {
        var run = instances.run(instances.ownerOf(player));
        if (run == null || run.record.phase != RunPhase.BOSS_READY || run.record.revision != expectedRevision
                || !instances.canAct(player.getUUID()) || !legalPosition(run, player)
                || run.record.eliminated.contains(player.getUUID())) { throw new IllegalStateException("saodg.error.boss_state"); }
        throw new IllegalStateException("saodg.boss.portal_only");
    }

    public boolean enterBossPortal(ServerPlayer player, BlockPos position) throws IOException {
        var run = instances.runForPlayer(player.getUUID());
        if (!server.isSameThread() || player.server != server || server.getPlayerList().getPlayer(player.getUUID()) != player || !instances.healthy()
                || !instances.canAct(player.getUUID()) || !player.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(position))
                || player.level() != level(run) || !level(run).getBlockState(position).is(SaodgRegistries.BLOOD_PORTAL.get())) { return false; }
        if (run == null || run.record.eliminated.contains(player.getUUID()) || !run.record.members.contains(player.getUUID()) || !isBossPortal(run, position)) { return false; }
        var key = new MemberKey(run.record.id, player.getUUID());
        if (player.isShiftKeyDown()) {
            if (portalCharges.remove(key) != null) { InstanceMessages.chat(player, "saodg.portal.canceled"); }
            return false;
        }
        var progress = portalCharges.computeIfAbsent(key, ignored -> new PortalEntryCharge()).touch(server.getTickCount());
        if (progress == null) { return false; }
        if (progress.started() && server.getTickCount() - portalWarnings.getOrDefault(run.record.id, -100L) >= 100) {
            portalWarnings.put(run.record.id, (long) server.getTickCount());
            int combat = 0, puzzles = 0, remainingSecrets = 0;
            for (var room : run.layout.rooms()) {
                if (!run.record.completed.contains(room.index())) {
                    if (room.kind() == Layout.Kind.COMBAT || room.kind() == Layout.Kind.ELITE) { combat++; }
                    if (room.kind() == Layout.Kind.PUZZLE) { puzzles++; }
                }
                remainingSecrets += run.snapshot.rooms().get(room.definitionId()).secrets().size();
            }
            broadcast(run, "saodg.portal.charging_party", player.getDisplayName(), combat, puzzles,
                    Math.max(0, remainingSecrets - run.record.secrets.size()));
        }
        if (progress.announce() && !progress.complete()) {
            InstanceMessages.chat(player, 10, "saodg.portal.charging", progress.secondsRemaining());
        }
        if (!progress.complete()) { return false; }
        portalCharges.remove(key);
        startBoss(run); return true;
    }
    /** Shared physical identity for the entry trigger and its non-mutating warning projection. */
    public boolean isBossPortal(InstanceService.RuntimeRun run, BlockPos position) {
        if (run.layout == null || run.record.phase != RunPhase.BOSS_READY || !level(run).getBlockState(position).is(SaodgRegistries.BLOOD_PORTAL.get())) { return false; }
        var blood = run.layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.OUTPOST).findFirst().orElseThrow();
        if (!run.record.completed.contains(blood.index())) { return false; }
        if (run.snapshot.rooms().get(blood.definitionId()).portalScene() != null) {
            var actualRoom = roomAt(run, position);
            return actualRoom != null && actualRoom.index() == blood.index() && bossPortalCells(run).contains(position);
        }
        for (var link : run.layout.links()) {
            if (!link.bossLock() || link.a() != blood.index() && link.b() != blood.index()) { continue; }
            var port = RoomGeometry.port(Layout.port(blood, link.a() == blood.index() ? link.portA() : link.portB())); var origin = StructurePlacer.origin(run.record.slot, blood);
            if (link.portal()) { origin = origin.offset(-port.facing().dx, 0, -port.facing().dz); }
            if (roomAt(run, position) != null && roomAt(run, position).index() == blood.index()
                    && cn.saodg.platform.forge.DoorwayBlocks.portalCell(port, origin, position)
                    && (port.facing().dx == 0 ? position.getZ() == origin.getZ() + port.min().z() : position.getX() == origin.getX() + port.min().x())) { return true; }
        }
        return false;
    }
    private boolean authoredPortal(InstanceService.RuntimeRun run, Layout.PlacedRoom room, Layout.Link link) {
        return link.portal() && room.kind() == Layout.Kind.OUTPOST && run.snapshot.rooms().get(room.definitionId()).portalScene() != null;
    }
    /** Exact authored mask, transformed with the room, shared by generation and entry checks. */
    public java.util.List<BlockPos> bossPortalCells(InstanceService.RuntimeRun run) {
        var blood = run.layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.OUTPOST).findFirst().orElseThrow();
        var definition = run.snapshot.rooms().get(blood.definitionId()); var scene = definition.portalScene();
        if (scene == null) { return java.util.List.of(); }
        return scene.cells().stream().map(cell -> StructurePlacer.world(run.record.slot, blood, definition, cell)).toList();
    }
    private void startBoss(InstanceService.RuntimeRun run) throws IOException {
        if (run.record.phase != RunPhase.BOSS_READY || !instances.healthy()) { throw new IllegalStateException("saodg.error.boss_state"); }
        var members = run.record.members.stream().filter(id -> !run.record.eliminated.contains(id)).map(server.getPlayerList()::getPlayer)
                .filter(Objects::nonNull).filter(ServerPlayer::isAlive).filter(member -> !member.hasDisconnected()).toList();
        if (members.isEmpty() || members.stream().anyMatch(cn.saodg.platform.forge.AssetGuard::frozen)) { throw new IllegalStateException("saodg.portal.party_busy"); }
        if (members.stream().anyMatch(member -> !instances.profiles().downed(member.getUUID()).known())) { throw new IllegalStateException("saodg.integration.member_unavailable"); }
        if (run.record.keys < 1 || run.record.bossGateOpened) { throw new IllegalStateException("saodg.error.boss_state"); }
        if (EncounterBalance.availablePopulation(1, 1, aliveRegistered(run), globalAlive()) == 0) { throw new IllegalStateException("saodg.portal.party_busy"); }
        run.record.keys--; run.record.bossGateOpened = true; run.record.phase = RunPhase.BOSS_ACTIVE; run.record.revision++;
        try {
            instances.checkpoint(); updateDoors(run);
            Layout.PlacedRoom boss = bossRoom(run);
            for (ServerPlayer member : members) { instances.teleportToRoom(run, member, boss.index()); lastRoom.put(new MemberKey(run.record.id, member.getUUID()), boss.index()); }
            EncounterProgress encounter = new EncounterProgress(UUID.randomUUID(), 1);
            RoomRuntime room = new RoomRuntime(encounter, null, server.getTickCount()); mutableRooms(run).put(boss.index(), room);
            spawnWave(run, boss.index(), encounter, true);
            room.boss = new BossRuntime(encounter.required().iterator().next(), server.getTickCount(), run.snapshot.bosses().get(run.snapshot.rooms().get(boss.definitionId()).boss()), run.record.nativeEntities);
            run.record.discovered.add(boss.index()); diagnose(run, boss.index()); instances.checkpoint();
            broadcast(run, run.record.nativeEntities ? "saodg.boss.native_started" : "saodg.boss.started");
            DungeonSounds.party(server, run, Cue.BOSS_WARNING);
        } catch (Exception error) {
            try { instances.abort(run.record.id, "boss_party_transfer_failed"); } catch (Exception secondary) { error.addSuppressed(secondary); }
            throw new IOException("saodg.portal.failed", error);
        }
    }

    public void rejoined(InstanceService.RuntimeRun run, ServerPlayer player) throws IOException {
        portalCharges.remove(new MemberKey(run.record.id, player.getUUID()));
        int room;
        if (run.record.phase == RunPhase.BOSS_ACTIVE || run.record.phase == RunPhase.SETTLING) { room = bossRoom(run).index(); }
        else {
            // Only server-confirmed room progress is a checkpoint; saved player coordinates and NBT cannot select it.
            int previous = lastRoom.getOrDefault(new MemberKey(run.record.id, player.getUUID()), 0);
            room = run.layout.rooms().stream().filter(placed -> placed.index() == previous && placed.kind() != Layout.Kind.BOSS
                    && run.record.discovered.contains(placed.index())).mapToInt(Layout.PlacedRoom::index).findFirst().orElse(0);
        }
        instances.teleportToRoom(run, player, room); lastRoom.put(new MemberKey(run.record.id, player.getUUID()), room);
    }

    private void resetBossCombat(BossRuntime state, long tick) {
        state.combat.reset(tick, state.stages.phase() == SentinelStages.Phase.FIRST ? state.definition.firstInterval()
                : state.stages.phase() == SentinelStages.Phase.FINAL ? state.definition.finalInterval() : state.definition.secondInterval());
    }

    private void bossTick(InstanceService.RuntimeRun run, int index, RoomRuntime room) throws IOException {
        BossRuntime state = room.boss;
        Entity found = level(run) == null ? null : level(run).getEntity(state.entity);
        if (state.nativeBoss) {
            if (found instanceof Mob nativeBoss && nativeBoss.isAlive()) {
                if (onlineAlive(run).isEmpty()) {
                    if (!nativeBoss.isNoAi()) { nativeBoss.setNoAi(true); state.nativePause = true; }
                    nativeBoss.getNavigation().stop(); nativeBoss.setTarget(null);
                } else if (state.nativePause && !cn.saodg.integration.sao.SaoStatusHooks.holdsNpcActions(nativeBoss)) {
                    nativeBoss.setNoAi(false); state.nativePause = false;
                }
            }
            return;
        }
        if (!(found instanceof DungeonEnemy boss) || !boss.isAlive()) { return; }
        long tick = server.getTickCount();
        if (onlineAlive(run).isEmpty()) {
            boss.setNoAi(true);
            resetBossCombat(state, tick); return;
        }
        if (!cn.saodg.platform.forge.SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get() && state.stages.phase() != SentinelStages.Phase.SEALS) { boss.setNoAi(false); }
        if (state.stages.observeHealth(boss.getHealth(), boss.getMaxHealth())) {
            state.phaseStarted = tick; state.combat.reset(tick, state.stages.phase() == SentinelStages.Phase.FINAL ? state.definition.finalInterval() : state.definition.secondInterval());
            if (state.stages.phase() == SentinelStages.Phase.SEALS) {
                boss.setInvulnerable(true); boss.setNoAi(true); state.adds = new EncounterProgress(UUID.randomUUID(), 1);
                // The boss-room definition has one boss; intermission creates exactly two bounded guards.
                spawnAdds(run, index, state.adds);
                var placed = run.layout.rooms().get(index); var definition = run.snapshot.rooms().get(placed.definitionId());
                for (int seal = 0; seal < 2; seal++) {
                    level(run).setBlock(StructurePlacer.world(run.record.slot, placed, definition, definition.bossSeals().get(seal)), Blocks.AMETHYST_BLOCK.defaultBlockState(), 2);
                }
                broadcast(run, "saodg.boss.intermission");
                CombatEffects.burst(run, boss, CombatEffect.Kind.PHASE, CombatEffect.Style.SEAL, 9, 26);
            } else {
                broadcast(run, "saodg.boss.final");
                CombatEffects.burst(run, boss, CombatEffect.Kind.PHASE, CombatEffect.Style.ENRAGE, 12, 30);
                CombatEffects.sound(CombatEffects.audience(run, level(run), boss.position()), boss.getEyePosition(), "boss_roar", 2, .85F, null, 0, 0);
            }
            diagnose(run, index); instances.checkpoint();
            DungeonSounds.party(server, run, Cue.BOSS_WARNING);
        }
        if (state.stages.phase() == SentinelStages.Phase.SEALS) {
            inspectRequired(run, index, state.adds, room, true);
            state.stages.releaseSeals(state.adds.state() == EncounterProgress.State.COMPLETED);
            if (state.stages.phase() == SentinelStages.Phase.SECOND) {
                boss.setInvulnerable(false); boss.setNoAi(cn.saodg.platform.forge.SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get()); state.phaseStarted = tick; state.combat.reset(tick, state.definition.secondInterval());
                broadcast(run, "saodg.boss.resumed"); CombatEffects.burst(run, boss, CombatEffect.Kind.PHASE, CombatEffect.Style.RESUME, 10, 26); diagnose(run, index); instances.checkpoint();
            } else if (tick - state.phaseStarted > state.definition.intermissionTicks()) { instances.abort(run.record.id, "boss_intermission_timeout"); }
            return;
        }
        if (cn.saodg.platform.forge.SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get()) { sentinelCombat.tick(run, index, boss, state.definition, state.stages.phase(), state.combat); }
    }

    private void spawnAdds(InstanceService.RuntimeRun run, int roomId, EncounterProgress adds) throws IOException {
        var placed = run.layout.rooms().get(roomId); var definition = run.snapshot.rooms().get(placed.definitionId());
        List<net.minecraft.world.entity.monster.Zombie> prepared = new ArrayList<>();
        var boss = run.snapshot.bosses().get(definition.boss());
        if (aliveRegistered(run) + boss.guardCount() > EncounterBalance.RUN_CAP || globalAlive() + boss.guardCount() > EncounterBalance.GLOBAL_CAP) { throw new IOException("guard budget exceeded"); }
        for (int i = 1; i <= boss.guardCount(); i++) {
            var enemy = run.record.vanillaEnemies ? net.minecraft.world.entity.EntityType.ZOMBIE.create(level(run)) : SaodgRegistries.ENEMY.get().create(level(run));
            if (enemy == null) { throw new IOException("guard factory failed"); }
            BlockPos p = StructurePlacer.world(run.record.slot, placed, definition, definition.spawns().get(i % definition.spawns().size()));
            enemy.moveTo(p.getX() + .5, p.getY(), p.getZ() + .5, 0, 0);
            if (!ReturnLocation.safe(level(run), enemy.getX(), enemy.getY(), enemy.getZ()) || !level(run).noCollision(enemy)) { throw new IOException("unsafe intermission guard spawn"); }
            cn.saodg.platform.forge.RoomEnemyTypes.prepareCombatStats(enemy, boss.guardHealth(), boss.guardAttack());
            if (!run.record.encounterTuning.profile().equals(cn.saodg.domain.encounter.EncounterProfile.LEGACY)) { applyProfile(run, enemy, "guard", roomId); }
            enemy.setHealth(enemy.getMaxHealth());
            enemy.setBaby(false); enemy.setPersistenceRequired(); enemy.setCanPickUpLoot(false); enemy.setCanBreakDoors(false);
            enemy.setCustomName(Component.literal("★ ").append(enemy.getDisplayName().copy()).withStyle(net.minecraft.ChatFormatting.GOLD)); enemy.setCustomNameVisible(true);
            var reinforcement = enemy.getAttribute(Attributes.SPAWN_REINFORCEMENTS_CHANCE);
            if (reinforcement != null) { reinforcement.setBaseValue(0); }
            String type = Objects.requireNonNull(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(enemy.getType())).toString();
            instances.registerEnemy(run, new RunRecord.ManagedEntity(enemy.getUUID(), adds.id(), roomId, type, false)); prepared.add(enemy);
            CompoundTag tag = new CompoundTag(); tag.putInt("schema", 1); tag.putUUID("run_id", run.record.id);
            tag.putUUID("encounter_id", adds.id()); tag.putInt("room_id", roomId); tag.putString("role", "required_enemy");
            tag.putBoolean("starred", true); tag.putLong("glow_at", level(run).getGameTime() + cn.saodg.platform.forge.SaodgConfig.ENEMY_GLOW_DELAY_TICKS.get());
            tag.putString("reward_policy", "managed_completion"); enemy.getPersistentData().put("saodg", tag);
        }
        adds.beginWave(prepared.stream().map(Entity::getUUID).collect(java.util.stream.Collectors.toSet())); instances.checkpoint();
        for (var enemy : prepared) { if (!instances.addRegisteredEnemy(run, enemy)) { throw new IOException("guard insertion rejected"); } }
        arrived(run, prepared, false);
    }

    private void diagnose(InstanceService.RuntimeRun run, int roomId) {
        RoomRuntime room = mutableRooms(run).get(roomId); if (room == null) { return; }
        CompoundTag tag = new CompoundTag();
        if (room.encounter != null) {
            tag.putUUID("encounter", room.encounter.id()); tag.putString("state", room.encounter.state().name());
            tag.putInt("wave", room.encounter.wave()); tag.putInt("required", room.encounter.required().size()); tag.putInt("confirmed", room.encounter.confirmed().size());
        }
        if (room.puzzle != null) { tag.putString("puzzle", room.puzzle.type()); tag.putInt("progress", room.puzzle.progress()); tag.putBoolean("failed", room.puzzle.failed()); tag.putBoolean("short_circuited", room.puzzle.shortCircuited()); tag.putBoolean("failure_recorded", room.puzzle.failureRecorded()); tag.putLong("puzzle_revision", room.puzzle.revision()); tag.putBoolean("motor_started", room.puzzle.motorStarted()); tag.putBoolean("circuit_bonus_completed", room.puzzle.circuitBonusCompleted()); }
        if (room.boss != null) {
            tag.putString("boss_phase", room.boss.stages.phase().name()); tag.putUUID("boss", room.boss.entity);
            tag.putString("boss_attack", room.boss.combat.diagnostic(server.getTickCount())); tag.putLong("boss_ready_at", room.boss.combat.readyAt());
            tag.putIntArray("boss_seals", room.boss.stages.seals().stream().mapToInt(Integer::intValue).sorted().toArray());
        }
        run.record.encounterDiagnostics.put(Integer.toString(roomId), tag);
    }
    private void broadcast(InstanceService.RuntimeRun run, String key, Object... args) {
        instances.notifyRun(run, key, args);
    }
}
