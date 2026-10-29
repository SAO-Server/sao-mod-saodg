package cn.saodg.packtest;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.RoomGeometry;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.StructurePlacer;
import com.google.gson.GsonBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;

/** Four native players, two production-generated trials; private pack fixture only. */
final class NativeDualTrialProbe {
    private final List<NativeTrialProbe> teams = new ArrayList<>();
    private final Map<String, Object> report = new LinkedHashMap<>();
    private Boolean oldKeep;
    private Throwable failure;
    private boolean done, secondHeld, foreignDoorChecked;
    private int ticks, stage, since;
    private BlockPos heldDoor;
    private int heldKeys;
    private Set<Integer> heldOpened;
    private Map<Integer, SlotAllocator.Lease> initialSlots;
    private Map<UUID, CompoundTag> retainedRuns = Map.of();
    private NativeBowFlightProbe bowProbe;
    private NativeIceCastProbe iceCastProbe;
    private NativeIceMatrixProbe iceMatrixProbe;
    private NativePetProbe petProbe;
    private NativeTacticalProbe tacticalProbe;
    private NativeAiProbe nativeAiProbe;
    private NativeAiProbe nativeBossAiProbe;
    private NativeSpiritProbe spiritProbe;
    private NativeExplorationProbe explorationProbe;
    private NativeExplorationProbe secondExplorationProbe;
    private long firstExplorationSeed, secondExplorationSeed;
    private int firstPartySize = 2, secondPartySize = 2;
    private boolean fourTwoCase;
    private boolean difficultyMatrix;
    private String firstDifficulty = "trial", secondDifficulty = "trial";
    private Boolean arrivalEntryPrevious;
    private int scopedArrivalTicks;
    private final Set<UUID> scalingBodies = new HashSet<>();
    private int scalingChecks;
    private int insertionIdentityChecks;
    private boolean damageChecked;

    NativeDualTrialProbe() {
        if (Boolean.getBoolean("saodg.packNativeDualTrialAcceptance")) {
            MinecraftForge.EVENT_BUS.addListener(this::tick);
            if (Boolean.getBoolean("saodg.packNativeDifficultyMatrixAcceptance")) {
                MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.HIGHEST, false,
                        TickEvent.ServerTickEvent.class, this::beginArrivalScope);
                MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.LOWEST, false,
                        TickEvent.ServerTickEvent.class, this::endArrivalScope);
            }
            if (Boolean.getBoolean("saodg.packNativePartySizeMatrixAcceptance")) {
                MinecraftForge.EVENT_BUS.addListener(net.minecraftforge.eventbus.api.EventPriority.HIGH, false,
                        net.minecraftforge.event.entity.EntityJoinLevelEvent.class, this::inspectInsertion);
            }
        }
    }

    private void beginArrivalScope(TickEvent.ServerTickEvent event) {
        // The production generator enters immediately on its final placement tick.
        // Only bracket that synchronous END event; never leave admission open between ticks or save the spec.
        if (done || event.phase != TickEvent.Phase.END || teams.stream().noneMatch(team -> team.run != null
                && team.run.record.phase == RunPhase.GENERATING)) { return; }
        arrivalEntryPrevious = SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get();
        SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(true);
        report.put("arrival_entry_scoped_end_ticks", ++scopedArrivalTicks);
    }

    private void endArrivalScope(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || arrivalEntryPrevious == null) { return; }
        SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(arrivalEntryPrevious); arrivalEntryPrevious = null;
    }

    private void inspectInsertion(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level)) { return; }
        var runtime = InstanceService.find(level.getServer()); var entity = event.getEntity();
        if (runtime == null || !runtime.isInsertingEnemy(entity)) { return; }
        require(SaodgApi.isManaged(entity) && runtime.ownerOf(entity) == null,
                "Insertion must suppress legacy scaling without granting unindexed combat authority");
        var copy = entity.getType().create(level); require(copy != null, "Insertion identity control factory failed");
        try {
            copy.load(entity.saveWithoutId(new CompoundTag()));
            require(copy.getUUID().equals(entity.getUUID()) && !runtime.isInsertingEnemy(copy)
                    && !SaodgApi.isManaged(copy) && runtime.ownerOf(copy) == null,
                    "Copied UUID/NBT must not inherit the insertion object's suppression or combat identity");
            insertionIdentityChecks++;
            report.put("preindex_insertion_identity_checks", insertionIdentityChecks);
        } finally { copy.discard(); }
    }

    private void tick(TickEvent.ServerTickEvent event) {
        if (done || event.phase != TickEvent.Phase.END || ++ticks < 40) { return; }
        if (Boolean.getBoolean("saodg.packNativeDualRecoveryAcceptance") && !NativeDualRecoveryProbe.ready()) { return; }
        var server = event.getServer(); var runtime = InstanceService.require(server);
        try {
            for (var team : teams) {
                for (var actor : team.actors) { require(server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()
                        && actor.channel().isOpen(), "Native embedded player disconnected during dual trial"); }
                team.drivePlayers(server); freeze(server, team);
                if (stage != 99 && Boolean.getBoolean("saodg.packNativePartySizeMatrixAcceptance") && team.run != null) { observeScaling(server, team); }
            }
            if (spiritProbe != null) { spiritProbe.observe(runtime); }
            if (stage == 0) { setup(server, runtime); return; }
            require(server.getTickCount() - since < (stage == 99 ? 3600 : 9000), "Dual trial timed out at stage " + stage);
            if (stage == 99) {
                if (teams.stream().anyMatch(team -> team.run != null && runtime.run(team.run.record.id) != null && !quarantined(runtime, team))) { return; }
                finish(server, runtime); return;
            }
            for (var team : teams) {
                if (quarantined(runtime, team)) { throw new IllegalStateException("Native trial entered protective quarantine: " + team.run.record.id); }
            }
            var first = teams.get(0);
            if (stage == 1) {
                if (first.run.record.phase == RunPhase.GENERATING || first.run.record.phase == RunPhase.READY) { return; }
                entered(runtime, first);
                var second = new NativeTrialProbe(false); teams.add(second);
                second.prepareTeam(server, runtime, difficultyMatrix ? "dg_43elite_b" : fourTwoCase ? "dg_42four_b" : "dg_dual_b", secondExplorationSeed, secondPartySize, secondDifficulty);
                if (fourTwoCase || difficultyMatrix) { requireCleanRoster(runtime, second); }
                require(first.run.record.slot != second.run.record.slot && !first.run.record.id.equals(second.run.record.id), "Distinct native parties require distinct instances");
                stage = 2; return;
            }
            var second = teams.get(1);
            if (stage == 2) {
                if (second.run.record.phase == RunPhase.GENERATING || second.run.record.phase == RunPhase.READY) { return; }
                entered(runtime, first); entered(runtime, second);
                require(runtime.runs().size() == 2 + retainedRuns.size() && runtime.pendingReturns() == firstPartySize + secondPartySize, "Both trials and their member return markers must coexist with the protected baseline");
                // Enter the first combat room using the same production helper as the single-team driver.
                for (var team : teams) { for (var actor : team.actors) { runtime.teleportToRoom(team.run, actor.player(), firstKeySource(team)); } }
                report.put("simultaneous_members", firstPartySize + secondPartySize);
                report.put("two_generated_instances", true);
                if (firstPartySize + secondPartySize == 4) { report.put("four_members_two_generated_instances", true); }
                stage = 3; return;
            }
            if (stage == 3) {
                if (required(server, first).isEmpty() || required(server, second).isEmpty()) { return; }
                if (!damageChecked) {
                    probeDamage(runtime, first, second); probeDamage(runtime, second, first);
                    if (Boolean.getBoolean("saodg.packNativeIceTargetsAcceptance")) {
                        report.put("native_ice_targets", NativeIceTargetProbe.verify(runtime, first, second));
                    }
                    damageChecked = true;
                }
                if (Boolean.getBoolean("saodg.packNativeTacticalAcceptance")) {
                    if (tacticalProbe == null) { tacticalProbe = new NativeTacticalProbe(); }
                    if (!tacticalProbe.tick(runtime, first)) { return; }
                    report.put("native_tactical", tacticalProbe.report);
                }
                if (Boolean.getBoolean("saodg.packNativeAiAcceptance")) {
                    if (nativeAiProbe == null) { nativeAiProbe = new NativeAiProbe(); }
                    if (!nativeAiProbe.tick(runtime, first)) { return; }
                    report.put("native_ai", nativeAiProbe.report);
                }
                if (Boolean.getBoolean("saodg.packNativeSpiritAcceptance")) {
                    if (spiritProbe == null) { spiritProbe = new NativeSpiritProbe(); }
                    if (!spiritProbe.tick(runtime, first)) { return; }
                    report.put("native_spirit", spiritProbe.report);
                } else if (Boolean.getBoolean("saodg.packNativePetAcceptance")) {
                    if (petProbe == null) { petProbe = new NativePetProbe(); }
                    if (!petProbe.tick(runtime, first, second)) { return; }
                    report.put("native_pet", petProbe.report);
                } else if (Boolean.getBoolean("saodg.packNativeIceMatrixAcceptance")) {
                    if (iceMatrixProbe == null) { iceMatrixProbe = new NativeIceMatrixProbe(); }
                    if (!iceMatrixProbe.tick(runtime, first, second)) { return; }
                    report.put("native_ice_matrix", iceMatrixProbe.report);
                } else if (Boolean.getBoolean("saodg.packNativeIceCastAcceptance")) {
                    if (iceCastProbe == null) { iceCastProbe = new NativeIceCastProbe(); }
                    if (!iceCastProbe.tick(runtime, first, second)) { return; }
                    report.put("native_ice_cast", iceCastProbe.report);
                }
                if (Boolean.getBoolean("saodg.packNativeBowFlightAcceptance")) {
                    if (bowProbe == null) { bowProbe = new NativeBowFlightProbe(); }
                    if (!bowProbe.tick(runtime, first, second)) { return; }
                    report.put("native_bow_flight", bowProbe.report);
                }
                report.put("bidirectional_colocated_foreign_damage_rejected", true); stage = 4;
            }
            if (stage == 4 && first.run.record.phase == RunPhase.BOSS_ACTIVE && Boolean.getBoolean("saodg.packNativeBossAiAcceptance")) {
                if (nativeBossAiProbe == null) { nativeBossAiProbe = new NativeAiProbe(true); }
                if (!nativeBossAiProbe.tick(runtime, first)) { return; }
                report.put("native_boss_ai", nativeBossAiProbe.report);
            }
            if (server.getTickCount() % 5 != 0) { return; }
            if (stage == 4) {
                if (Boolean.getBoolean("saodg.packNativeExplorationAcceptance") && first.run.record.phase == RunPhase.BOSS_READY) {
                    if (explorationProbe == null) { explorationProbe = new NativeExplorationProbe(); }
                    if (!explorationProbe.tick(runtime, first, second)) { return; }
                    report.put("native_exploration", explorationProbe.report);
                }
                if (second.run.record.completed.contains(firstKeySource(second))) {
                    if (!secondHeld) {
                        secondHeld = true; heldKeys = routeKeys(second); heldOpened = Set.copyOf(second.run.record.openedRouteDoors);
                        require(heldKeys > 0, "Second team must earn a real clear key before the foreign-door probe");
                        heldDoor = probeDoor(runtime, first, second); foreignDoorChecked = true;
                        report.put("foreign_door_with_earned_main_route_key_rejected", true);
                    }
                } else { advance(runtime, second); }
                var positions = second.actors.stream().map(actor -> actor.player().position()).toList();
                boolean portal = first.run.record.phase == RunPhase.BOSS_READY;
                advance(runtime, first);
                if (portal && first.run.record.phase == RunPhase.BOSS_ACTIVE) {
                    require(second.actors.stream().map(actor -> actor.player().position()).toList().equals(positions)
                            && second.run.record.phase == RunPhase.EXPLORING, "First blood portal must never transfer the other team");
                    report.put("blood_portal_transfers_own_party_only", true);
                }
                if (first.run.record.phase == RunPhase.SETTLING) {
                    if (explorationProbe != null) { explorationProbe.settled(runtime, first); }
                    require(secondHeld && foreignDoorChecked, "Second party must remain active with its earned unopened key door");
                    settled(runtime, first, second); leave(runtime, first); stage = 5;
                }
            } else if (stage == 5) {
                require(runtime.run(second.run.record.id) == second.run && second.run.record.phase == RunPhase.EXPLORING
                        && routeKeys(second) == heldKeys && second.run.record.openedRouteDoors.equals(heldOpened), "First cleanup must preserve second progress and keys");
                var level = server.getLevel(InstanceServiceDimension.KEY);
                require(level.getBlockState(heldDoor).is(Blocks.COAL_BLOCK) && second.run.placer.ticketCount() > 0, "First cleanup must retain second door and tickets");
                for (var actor : second.actors) { require(runtime.runForPlayer(actor.player().getUUID()) == second.run && actor.player().level() == level, "Active second members must not return with the first party"); }
                if (runtime.run(first.run.record.id) != null) { return; }
                first.verifyReturned(server, runtime);
                if (spiritProbe != null) { spiritProbe.returned(runtime); }
                require(runtime.pendingReturns() == secondPartySize, "Only the second party's return markers must remain");
                for (UUID id : first.run.record.managed.keySet()) { require(level.getEntity(id) == null, "First cleanup left a managed enemy"); }
                report.put("first_cleanup_preserves_active_second_party", true); stage = 6;
            } else if (stage == 6) {
                if (Boolean.getBoolean("saodg.packNativeExplorationMatrixAcceptance") && second.run.record.phase == RunPhase.BOSS_READY) {
                    if (secondExplorationProbe == null) { secondExplorationProbe = new NativeExplorationProbe(); }
                    if (!secondExplorationProbe.tick(runtime, second, first)) { return; }
                    report.put("native_exploration_second", secondExplorationProbe.report);
                }
                advance(runtime, second);
                if (second.run.record.phase == RunPhase.SETTLING) {
                    if (secondExplorationProbe != null) { secondExplorationProbe.settled(runtime, second); }
                    settled(runtime, second, first); leave(runtime, second); stage = 7;
                }
            } else if (stage == 7) {
                if (runtime.run(second.run.record.id) != null) { return; }
                for (var team : teams) {
                    team.verifyReturned(server, runtime);
                    var other = team == first ? second : first;
                    for (var actor : team.actors) {
                        require(runtime.resultSummaries(actor.player().getUUID(), 100).stream().map(value -> (CompoundTag) value)
                                .noneMatch(value -> value.getUUID("id").equals(other.run.record.id)), "Later foreign completion must not enter the first party's history");
                    }
                }
                report.put("both_returns_xp_and_final_history_isolated", true); finish(server, runtime);
            }
        } catch (Throwable error) {
            if (nativeAiProbe != null) { nativeAiProbe.close(runtime, teams.get(0)); report.put("native_ai", nativeAiProbe.report); }
            if (nativeBossAiProbe != null) { nativeBossAiProbe.close(runtime, teams.get(0)); report.put("native_boss_ai", nativeBossAiProbe.report); }
            if (iceCastProbe != null) { iceCastProbe.close(); report.put("native_ice_cast", iceCastProbe.report); }
            if (iceMatrixProbe != null) { iceMatrixProbe.close(); report.put("native_ice_matrix", iceMatrixProbe.report); }
            if (petProbe != null) { petProbe.close(); report.put("native_pet", petProbe.report); }
            if (spiritProbe != null) { spiritProbe.restore(runtime); report.put("native_spirit", spiritProbe.report); }
            if (explorationProbe != null) { report.put("native_exploration", explorationProbe.report); }
            if (secondExplorationProbe != null) { report.put("native_exploration_second", secondExplorationProbe.report); }
            if (bowProbe != null) { bowProbe.close(); report.put("native_bow_flight", bowProbe.report); }
            if (failure == null) {
                failure = error; report.put("error", error.toString());
                LoggerFactory.getLogger("SAODG-Native-Dual-Trial").error("SAODG_NATIVE_DUAL_TRIAL_FAILED", error);
            }
            try {
                if (stage == 99) { report.put("cleanup_error", error.toString()); finish(server, runtime); return; }
                for (var team : teams) { if (team.run != null && runtime.run(team.run.record.id) != null && !quarantined(runtime, team)) { runtime.abort(team.run.record.id, "native_dual_trial_fixture_failure"); } }
                stage = 99; since = server.getTickCount();
            } catch (Throwable cleanup) { report.put("cleanup_error", cleanup.toString()); finish(server, runtime); }
        }
    }

    private void setup(MinecraftServer server, InstanceService runtime) throws Exception {
        require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private directory mismatch");
        UUID retained = NativeDualRecoveryProbe.retainedRunId();
        var retainedIds = NativeDualRecoveryProbe.retainedRunIds();
        require(retained == null || Boolean.getBoolean("saodg.packNativeDualRecoveryAcceptance") && NativeDualRecoveryProbe.ready(), "Protected baseline requires successful matching recovery in this process");
        require(!Boolean.getBoolean("saodg.packNativeTrialAcceptance") && server.getPlayerList().getPlayerCount() == 0
                && runtime.healthy() && runtime.pendingReturns() == 0
                && runtime.runs().stream().allMatch(run -> retainedIds.contains(run.record.id))
                && runtime.slots().values().stream().allMatch(lease -> lease.state() == SlotAllocator.State.FREE
                        || retainedIds.contains(lease.runId()) && lease.state() == SlotAllocator.State.QUARANTINED), "No players, other probe or unexpected occupied slots allowed");
        require(!SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get() && !SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get()
                && !SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get() && !SaodgConfig.DEVELOPMENT_MATERIAL_REWARDS.get()
                && SaodgConfig.PRESET.get() == SaodgConfig.Preset.SAO_SERVER && SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.get()
                && SaodgConfig.MAX_CONCURRENT_RUNS.get() == 2 && runtime.nativeExperienceAvailable(), "Private gates, native XP or concurrency mismatch");
        initialSlots = runtime.slots();
        retainedRuns = runtime.runs().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(run -> run.record.id, run -> run.record.save()));
        report.put("retained_baseline_runs", retainedRuns.keySet());
        oldKeep = server.overworld().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
        server.overworld().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(true, server);
        boolean sizes = Boolean.getBoolean("saodg.packNativePartySizeMatrixAcceptance");
        difficultyMatrix = Boolean.getBoolean("saodg.packNativeDifficultyMatrixAcceptance");
        require(!difficultyMatrix || sizes, "Difficulty matrix requires the party scaling and exploration checks");
        if (sizes) {
            require(Boolean.getBoolean("saodg.packNativeExplorationMatrixAcceptance"), "Party size matrix requires full exploration");
            String matrixCase = System.getProperty("saodg.packNativePartySizeCase", "solo_three");
            require(matrixCase.equals("solo_three") || matrixCase.equals("four_two"), "Unknown native party size case");
            fourTwoCase = matrixCase.equals("four_two");
            firstPartySize = fourTwoCase ? 4 : 1; secondPartySize = fourTwoCase ? 2 : 3;
            if (difficultyMatrix) {
                require(!fourTwoCase, "Difficulty matrix uses two fresh two-member parties");
                firstPartySize = 2; secondPartySize = 2; firstDifficulty = "standard"; secondDifficulty = "elite";
                report.put("difficulty_matrix", Map.of("first", firstDifficulty, "second", secondDifficulty));
            }
            report.put("party_size_matrix", Map.of("first", firstPartySize, "second", secondPartySize));
        }
        if (Boolean.getBoolean("saodg.packNativeExplorationMatrixAcceptance")) {
            require(Boolean.getBoolean("saodg.packNativeExplorationAcceptance"), "Exploration matrix requires the full exploration driver");
            firstExplorationSeed = seedForPuzzle(runtime, sizes ? "seals" : "runes", firstDifficulty);
            secondExplorationSeed = seedForPuzzle(runtime, "seals", secondDifficulty);
            report.put("exploration_seed_matrix", Map.of(difficultyMatrix ? "standard" : fourTwoCase ? "seals_four" : sizes ? "seals_solo" : "runes", firstExplorationSeed,
                    difficultyMatrix ? "elite" : fourTwoCase ? "seals_two" : sizes ? "seals_three" : "seals", secondExplorationSeed));
        }
        var first = new NativeTrialProbe(false); teams.add(first); first.prepareTeam(server, runtime, difficultyMatrix ? "dg_43std_a" : fourTwoCase ? "dg_42four_a" : "dg_dual_a", firstExplorationSeed, firstPartySize, firstDifficulty);
        if (fourTwoCase || difficultyMatrix) { requireCleanRoster(runtime, first); }
        report.put("scope", "native_embedded_parties_two_generated_main_routes_high_damage_teleport_not_remote_clients_or_balance");
        stage = 1; since = server.getTickCount();
    }

    private static void requireCleanRoster(InstanceService runtime, NativeTrialProbe team) {
        var party = runtime.profiles().party(team.actors.get(0).player().getUUID());
        require(party.known() && party.value().unresolvedMembers() == 0, "Fresh native test party must have no unresolved names");
        team.report.put("native_roster_has_no_unresolved_members", true);
    }

    private static void entered(InstanceService runtime, NativeTrialProbe team) {
        if (Boolean.getBoolean("saodg.packNativeRosterAcceptance")) {
            require(team.run.record.nativeEntities && !SaodgConfig.CUSTOM_ENCOUNTER_SKILLS.get(), "Native roster must be active with custom skills disabled");
            team.report.put("native_roster_active_custom_skills_disabled", true);
        }
        require(team.run.record.phase == RunPhase.EXPLORING && team.run.placer.remaining() == 0 && team.run.placer.ticketCount() > 0, "Native generation/entry incomplete");
        for (var actor : team.actors) { require(runtime.runForPlayer(actor.player().getUUID()) == team.run
                && actor.player().level().dimension().equals(InstanceServiceDimension.KEY), "Native member in wrong instance"); }
        team.report.put("actual_generation_and_entry", true);
    }

    private static void advance(InstanceService runtime, NativeTrialProbe team) throws Exception {
        require(runtime.run(team.run.record.id) == team.run && team.run.record.reason.isEmpty(), "Native run unexpectedly aborted");
        if (team.run.record.phase == RunPhase.BOSS_ACTIVE) { team.boss(runtime); }
        else if (team.run.record.phase == RunPhase.EXPLORING || team.run.record.phase == RunPhase.BOSS_READY) { team.explore(runtime); }
        else { require(team.run.record.phase == RunPhase.SETTLING, "Unexpected active native phase"); }
    }

    private void freeze(MinecraftServer server, NativeTrialProbe team) {
        if (team.run == null) { return; }
        for (UUID id : team.run.record.managed.keySet()) {
            if (tacticalProbe != null && tacticalProbe.controls(id)) { continue; }
            if (nativeAiProbe != null && nativeAiProbe.controls(id)) { continue; }
            if (nativeBossAiProbe != null && nativeBossAiProbe.controls(id)) { continue; }
            if (server.getLevel(InstanceServiceDimension.KEY).getEntity(id) instanceof Mob mob) { mob.setNoAi(true); }
        }
    }
    private void observeScaling(MinecraftServer server, NativeTrialProbe team) {
        var run = team.run; double factor = 1 + .55 * (run.record.members.size() - 1);
        for (var managed : run.record.managed.values()) {
            var entity = server.getLevel(InstanceServiceDimension.KEY).getEntity(managed.id());
            if (!(entity instanceof LivingEntity living) || !living.isAlive()) { continue; }
            require(!InstanceService.require(server).isInsertingEnemy(entity), "Insertion scope leaked after addFreshEntity returned");
            double base = 20;
            if (managed.boss()) {
                var placed = run.layout.rooms().get(managed.room()); var room = run.snapshot.rooms().get(placed.definitionId());
                base = run.snapshot.bosses().get(room.boss()).health();
            } else if (run.record.nativeEntities) {
                var placed = run.layout.rooms().get(managed.room()); var definition = run.snapshot.rooms().get(placed.definitionId());
                var tag = living.getPersistentData().getCompound("saodg");
                require(tag.contains("spawn_wave", net.minecraft.nbt.Tag.TAG_INT), "Native generated body must record its spawn wave");
                var wave = run.snapshot.encounters().get(definition.encounter()).waves().get(tag.getInt("spawn_wave"));
                base = managed.miniboss() ? wave.miniboss().health() : wave.health();
            } else if (managed.miniboss()) {
                var placed = run.layout.rooms().get(managed.room()); var definition = run.snapshot.rooms().get(placed.definitionId());
                var progress = InstanceService.require(server).encounters().rooms(run.record.id).get(managed.room()).encounter;
                var wave = run.snapshot.encounters().get(definition.encounter()).waves().get(progress.wave() - 1);
                require(wave.miniboss() != null, "Miniboss journal must match an explicit content definition");
                base = wave.miniboss().health();
            }
            double expected = base * factor;
            double actualBase = living.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).getBaseValue();
            if (Math.abs(actualBase - expected) >= .01 || Math.abs(living.getMaxHealth() - expected) >= .01) {
                var type = String.valueOf(net.minecraftforge.registries.ForgeRegistries.ENTITY_TYPES.getKey(living.getType()));
                report.put("scaling_mismatch", Map.of("party_size", run.record.members.size(), "type", type, "boss", managed.boss(), "expected", expected,
                        "actual_base", actualBase, "actual_max", living.getMaxHealth(), "factor", factor,
                        "modifiers", living.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).getModifiers().toString()));
                throw new IllegalStateException("Native party health mismatch: " + type + ", members=" + run.record.members.size() + ", expected=" + expected + ", base=" + actualBase + ", max=" + living.getMaxHealth());
            }
            scalingBodies.add(living.getUUID()); scalingChecks++;
        }
        team.report.put("party_health_multiplier", factor); team.report.put("ordinary_native_enemy_max_health", 20 * factor);
        report.put("scaling_bodies_observed", scalingBodies.size()); report.put("scaling_checks", scalingChecks);
    }

    private static List<LivingEntity> required(MinecraftServer server, NativeTrialProbe team) {
        return team.run.record.managed.values().stream().filter(registration -> registration.required())
                .map(registration -> server.getLevel(InstanceServiceDimension.KEY).getEntity(registration.id()))
                .filter(entity -> entity instanceof LivingEntity living && living.isAlive()).map(entity -> (LivingEntity) entity).toList();
    }

    private static void probeDamage(InstanceService runtime, NativeTrialProbe from, NativeTrialProbe to) {
        var player = from.actors.get(0).player(); var target = required(player.server, to).get(0); var home = player.position();
        var actions = Map.copyOf(to.run.record.actions); var deaths = Set.copyOf(to.run.record.confirmedEnemyDeaths);
        try {
            player.setPos(target.position()); float health = target.getHealth(), absorption = target.getAbsorptionAmount(); target.invulnerableTime = 0;
            require(runtime.runForPlayer(player.getUUID()) == from.run && player.distanceToSqr(target) < .001, "Colocated attacker must retain first-party identity");
            target.hurt(target.damageSources().playerAttack(player), 100000);
            require(target.isAlive() && target.getHealth() == health && target.getAbsorptionAmount() == absorption
                    && to.run.record.actions.equals(actions) && to.run.record.confirmedEnemyDeaths.equals(deaths), "Foreign actual native attack changed enemy, progression or credit");
            require(!SaodgApi.canHarm(player, target) && !SaodgApi.canSupport(player, to.actors.get(0).player()), "Native party separation must reach damage/support filters");
        } finally { player.setPos(home); }
    }

    private static BlockPos probeDoor(InstanceService runtime, NativeTrialProbe from, NativeTrialProbe to) throws Exception {
        var player = from.actors.get(0).player(); var route = to.run.bloodRoute.rooms();
        int gate = to.run.bloodRoute.keySources().entrySet().stream().filter(entry -> entry.getValue() == firstKeySource(to)).findFirst().orElseThrow().getKey();
        var link = to.run.layout.links().get(gate);
        var room = to.run.layout.rooms().get(route.indexOf(link.a()) < route.indexOf(link.b()) ? link.a() : link.b());
        require(runtime.encounters().isLinkLocked(to.run, link), "Second team's next door must still be locked");
        var port = RoomGeometry.doorway(Layout.port(room, link.a() == room.index() ? link.portA() : link.portB()), false);
        var origin = StructurePlacer.origin(to.run.record.slot, room);
        var marker = origin.offset((port.min().x() + port.max().x()) / 2, port.min().y() + 1, (port.min().z() + port.max().z()) / 2);
        var home = player.position(); long revision = to.run.record.revision; int keys = routeKeys(to), bossKeys = to.run.record.keys;
        try {
            player.setPos(marker.getX() + .5 - port.facing().dx * 2, origin.getY() + port.min().y(), marker.getZ() + .5 - port.facing().dz * 2);
            require(runtime.encounters().roomInteraction().reachable(player, marker) && !runtime.encounters().interact(player, marker)
                    && routeKeys(to) == keys && to.run.record.keys == bossKeys && to.run.record.revision == revision && runtime.encounters().isLinkLocked(to.run, link)
                    && player.level().getBlockState(marker).is(Blocks.COAL_BLOCK), "Reachable foreign interaction must not consume the legitimately earned second-party key");
        } finally { player.setPos(home); }
        return marker;
    }

    private static int firstKeySource(NativeTrialProbe team) {
        return team.run.bloodRoute.rooms().stream().filter(team.run.bloodRoute.keySources()::containsValue).findFirst().orElseThrow();
    }
    private static long seedForPuzzle(InstanceService runtime, String wanted, String difficulty) {
        var snapshot = runtime.content(); var definition = snapshot.dungeons().get("saodg:ruins_01");
        var generator = new cn.saodg.domain.layout.LayoutGenerator();
        for (long seed = 0; seed < 1000; seed++) {
            var layout = generator.generate(seed, snapshot.hash(), definition.sequences().get(difficulty), snapshot.pool(definition));
            boolean puzzle = layout.rooms().stream().anyMatch(room -> wanted.equals(snapshot.rooms().get(room.definitionId()).puzzle()));
            long inscriptions = layout.rooms().stream().map(room -> snapshot.rooms().get(room.definitionId()))
                    .flatMap(room -> room.secretScenes().stream()).filter(scene -> scene.kind() == cn.saodg.domain.exploration.SecretProgress.Kind.INSCRIPTION).count();
            if (puzzle && inscriptions > 0) { return seed; }
        }
        throw new IllegalStateException("No bounded generated " + difficulty + " seed for puzzle " + wanted);
    }

    private static int routeKeys(NativeTrialProbe team) {
        return team.run.bloodRoute.keys(team.run.record.completed, team.run.record.openedRouteDoors);
    }

    private static void settled(InstanceService runtime, NativeTrialProbe team, NativeTrialProbe other) {
        require(team.run.rewardChest != null && Boolean.TRUE.equals(team.report.get("blood_and_party_portal"))
                && team.run.record.completed.contains(team.run.layout.rooms().stream().filter(room -> room.kind() == Layout.Kind.BOSS).findFirst().orElseThrow().index()), "Missing own portal, boss clear or reward scene");
        for (var actor : team.actors) {
            var summaries = runtime.resultSummaries(actor.player().getUUID(), 100).stream().map(value -> (CompoundTag) value).toList();
            require(summaries.stream().anyMatch(value -> value.getUUID("id").equals(team.run.record.id) && value.getString("outcome").equals("COMPLETED"))
                    && summaries.stream().noneMatch(value -> value.getUUID("id").equals(other.run.record.id)), "Result history must contain own success and no foreign run");
            require(runtime.rewards().offers(actor.player().getUUID()).stream().noneMatch(offer -> offer.runId().equals(team.run.record.id)), "Disabled rewards unexpectedly enabled");
        }
        team.report.put("boss_and_own_history_only", true); team.report.put("success_rewards_disabled", true);
        if (Boolean.getBoolean("saodg.packNativeTacticalAcceptance") || Boolean.getBoolean("saodg.packNativeRosterAcceptance")) {
            var minibosses = team.run.record.managed.values().stream().filter(cn.saodg.infrastructure.persistence.RunRecord.ManagedEntity::miniboss).toList();
            require(!minibosses.isEmpty() && minibosses.stream().allMatch(entity -> entity.required() && !entity.boss()
                    && team.run.record.confirmedEnemyDeaths.contains(entity.id()) && team.run.record.nativeExperienceLinks.containsKey(entity.id())),
                    "Actual generated miniboss deaths must be required, confirmed and linked to native XP");
            team.report.put("minibosses_confirmed", minibosses.stream().map(entity -> entity.id().toString()).toList());
        }
        if (Boolean.getBoolean("saodg.packNativeRosterAcceptance")) {
            var types = team.run.record.managed.values().stream().map(cn.saodg.infrastructure.persistence.RunRecord.ManagedEntity::entityType).collect(java.util.stream.Collectors.toSet());
            require(types.stream().anyMatch(type -> type.startsWith("mod_1cab0b39:")) && types.stream().anyMatch(type -> type.startsWith("cataclysm:")), "Actual spawns must include both native mods");
            require(team.run.record.managed.values().stream().filter(cn.saodg.infrastructure.persistence.RunRecord.ManagedEntity::boss)
                    .allMatch(entity -> entity.entityType().equals(cn.saodg.domain.encounter.NativeEncounterIds.FINAL_BOSS)), "Final boss must use the actual native Prowler body");
            team.report.put("native_types_observed", types);
        }
    }

    private static void leave(InstanceService runtime, NativeTrialProbe team) throws Exception {
        for (var actor : team.actors) { runtime.leave(actor.player()); }
    }

    private static boolean quarantined(InstanceService runtime, NativeTrialProbe team) {
        if (team.run == null) { return false; }
        var lease = runtime.slots().get(team.run.record.slot);
        return lease != null && team.run.record.id.equals(lease.runId()) && lease.state() == SlotAllocator.State.QUARANTINED;
    }

    private void finish(MinecraftServer server, InstanceService runtime) {
        if (tacticalProbe != null) { tacticalProbe.close(); }
        if (nativeAiProbe != null) { nativeAiProbe.close(runtime, teams.get(0)); }
        if (nativeBossAiProbe != null) { nativeBossAiProbe.close(runtime, teams.get(0)); }
        if (done) { return; } done = true;
        if (initialSlots == null || !runtime.slots().equals(initialSlots) || runtime.pendingReturns() != 0
                || !runtime.runs().stream().map(run -> run.record.id).collect(java.util.stream.Collectors.toSet()).equals(retainedRuns.keySet())) {
            report.put("cleanup_error", "Instances, return markers or slots remain occupied");
            report.put("retained_runs", runtime.runs().stream().map(run -> Map.of(
                    "id", run.record.id.toString(), "phase", run.record.phase.name(), "reason", run.record.reason,
                    "slot", run.record.slot, "slot_state", runtime.slots().get(run.record.slot).state().name())).toList());
            report.put("pending_returns", runtime.pendingReturns());
        }
        if (retainedRuns.entrySet().stream().anyMatch(entry -> runtime.run(entry.getKey()) == null || !runtime.run(entry.getKey()).record.save().equals(entry.getValue()))) {
            report.put("cleanup_error", "Protected quarantine baseline record changed");
        } else if (!retainedRuns.isEmpty()) { report.put("existing_quarantine_record_preserved", true); }
        for (var team : teams) { team.closeActors(server); }
        if (oldKeep != null) { server.overworld().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(oldKeep, server); }
        report.put("teams", teams.stream().map(team -> team.report).toList());
        report.put("passed", failure == null && !report.containsKey("cleanup_error") && teams.stream().noneMatch(team -> team.report.containsKey("cleanup_error")));
        try {
            var file = Path.of("native-dual-trial-probe-" + UUID.randomUUID() + ".json");
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(report), StandardOpenOption.CREATE_NEW);
            LoggerFactory.getLogger("SAODG-Native-Dual-Trial").info("SAODG_NATIVE_DUAL_TRIAL_RESULT {} {}", file, report);
        } catch (Exception error) { LoggerFactory.getLogger("SAODG-Native-Dual-Trial").error("Private dual trial report write failed", error); }
    }

    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
