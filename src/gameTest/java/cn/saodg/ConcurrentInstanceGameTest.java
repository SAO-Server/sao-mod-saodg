package cn.saodg;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.instance.SlotAllocator;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.layout.RoomGeometry;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.AtomicNbtStore;
import cn.saodg.platform.forge.ReturnLocation;
import cn.saodg.platform.forge.SaodgConfig;
import cn.saodg.platform.forge.StructurePlacer;
import cn.saodg.platform.forge.UiSyncService;
import cn.saodg.platform.forge.network.ClientAction;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@GameTestHolder("saodg_concurrent")
@PrefixGameTestTemplate(false)
public final class ConcurrentInstanceGameTest {
    @GameTest(template = "empty", batch = "concurrent_instances", timeoutTicks = 8000)
    public static void twoLivePartiesRemainIsolatedDuringCombatCleanupAndSlotReuse(GameTestHelper helper) {
        helper.startSequence().thenWaitUntil(() -> {
            var runtime = InstanceService.require(helper.getLevel().getServer());
            helper.assertTrue(runtime.runs().stream().allMatch(run -> runtime.slots().get(run.record.slot).state() == SlotAllocator.State.QUARANTINED),
                    "Waiting for other batches to release their active instances");
        }).thenExecute(() -> {
            try { new Fixture(helper).start(); }
            catch (Exception error) { throw new GameTestAssertException("Concurrent instance setup: " + error); }
        });
    }

    private static final class Fixture {
        final GameTestHelper helper;
        final InstanceService runtime;
        final List<Actor> actors = new ArrayList<>();
        final boolean oldEnabled = SaodgConfig.ENABLE_DEVELOPMENT_RUNS.get();
        final boolean oldUnrestricted = SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.get();
        final SaodgConfig.Preset oldPreset = SaodgConfig.PRESET.get();
        final boolean oldRewards = SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get();
        final boolean oldVanilla = SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.get();
        final int oldTimeout = SaodgConfig.GENERATION_TIMEOUT_TICKS.get();
        final boolean oldKeep;
        final int pendingBefore;
        InstanceService.RuntimeRun first, second, replacement;
        Actor observer;
        boolean observerOffline;
        LivingEntity staleEnemy;
        Arrow staleArrow;
        LivingEntity secondTarget;
        int secondRoom;
        int stage;
        boolean closed;
        boolean sawClosedStorageWithLease;

        Fixture(GameTestHelper helper) {
            this.helper = helper; runtime = InstanceService.require(helper.getLevel().getServer());
            oldKeep = helper.getLevel().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);
            pendingBefore = runtime.pendingReturns();
        }
        void start() throws Exception {
            var server = helper.getLevel().getServer();
            helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(true, server);
            SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(true); SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(false);
            SaodgConfig.PRESET.set(SaodgConfig.Preset.SAO_SERVER); SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(false);
            SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.set(true); SaodgConfig.GENERATION_TIMEOUT_TICKS.set(1800);
            try {
                for (int i = 0; i < 4; i++) { actors.add(Actor.join(helper, i)); }
                observer = Actor.join(helper, 4);
                first = open(0, 88413);
                check(runtime.pendingReturns() == pendingBefore + 2, "The first party's return markers must precede admission");
                helper.onEachTick(() -> {
                    if (closed) { return; }
                    try { tick(); }
                    catch (Exception error) { close(); throw new GameTestAssertException("Concurrent instance stage " + stage + ": " + error); }
                });
            } catch (Exception error) { close(); throw error; }
        }
        InstanceService.RuntimeRun open(int offset, long seed) throws Exception {
            var leader = actors.get(offset).player(); var member = actors.get(offset + 1).player();
            runtime.createLobby(leader, "trial"); var lobby = runtime.invite(leader, member);
            lobby = runtime.joinLobby(member, leader.getUUID());
            runtime.confirm(leader, lobby.revision()); runtime.confirm(member, lobby.revision());
            check(!leader.hasPermissions(2), "The two-person party leader must be a normal player");
            int started = leader.server.getCommands().getDispatcher().execute("saodg start " + lobby.revision() + " " + seed, leader.createCommandSourceStack());
            check(started == 1 && runtime.runForPlayer(leader.getUUID()) != null, "A fully ready non-operator leader must be able to start using the player command");
            return runtime.runForPlayer(leader.getUUID());
        }
        void tick() throws Exception {
            if (stage > 0 && stage < 6) { check(runtime.run(second.record.id) == second && second.record.phase == RunPhase.EXPLORING,
                    "The other live party must never be aborted or removed by the first party"); }
            switch (stage) {
                case 0 -> {
                    if (first.record.phase != RunPhase.EXPLORING) { return; }
                    if (second == null) {
                        second = open(2, 88414);
                        check(first.record.dimensionNumber > 0 && second.record.dimensionNumber > first.record.dimensionNumber
                                        && runtime.level(first) != runtime.level(second), "Each live run must own a different numbered dimension");
                        check(first.record.slot != second.record.slot && first.record.members.size() == 2 && second.record.members.size() == 2,
                                "Both actual two-member parties must reserve distinct slots while the first remains active");
                        check(runtime.pendingReturns() == pendingBefore + 4, "All four return markers must precede the second admission"); return;
                    }
                    if (first.record.phase != RunPhase.EXPLORING || second.record.phase != RunPhase.EXPLORING) { return; }
                    for (int i = 0; i < 4; i++) {
                        var run = i < 2 ? first : second; var player = actors.get(i).player();
                        check(player.level() == runtime.level(run) && player.gameMode.getGameModeForPlayer() == GameType.ADVENTURE, "Every real member must be admitted");
                        runtime.teleportToRoom(run, player, run.bloodRoute.rooms().get(1));
                    }
                    secondRoom = second.bloodRoute.rooms().get(1); stage++;
                }
                case 1 -> {
                    if (first.record.managed.size() < 4 || second.record.managed.size() < 4) { return; }
                    freeze(first); freeze(second);
                    verifyProjection(first, 0); verifyProjection(second, 2);
                    probeDamage(first, second, 0, 2); probeDamage(second, first, 2, 0);
                    watchFirst();
                    staleEnemy = required(first).get(0); staleArrow = arrow(actors.get(0).player());
                    var foreignActions = java.util.Map.copyOf(second.record.actions);
                    for (var target : required(first)) { kill(actors.get(0).player(), target); }
                    check(second.record.confirmedEnemyDeaths.isEmpty() && !second.record.completed.contains(secondRoom), "Killing the first party's stars must not clear the other party");
                    check(second.record.actions.equals(foreignActions), "Rejected foreign attacks must not create other-party contribution");
                    stage++;
                }
                case 2 -> {
                    if (!first.record.completed.contains(first.bloodRoute.rooms().get(1))) { return; }
                    // Clearing creates a physical team key; the production pickup/auto-pickup tick makes it spendable.
                    if (!first.record.availableKeyRooms().contains(first.bloodRoute.rooms().get(1))) { return; }
                    check(first.bloodRoute.keys(first.record.completed, first.record.openedRouteDoors) == 1
                            && second.bloodRoute.keys(second.record.completed, second.record.openedRouteDoors) == 0, "Clear keys must belong only to their own route");
                    openOwnCenteredDoor(first, second);
                    secondTarget = required(second).get(0);
                    runtime.leave(actors.get(0).player()); runtime.leave(actors.get(1).player());
                    check(runtime.pendingReturns() == pendingBefore + 3, "Returning one party must retain the other party's markers and the observer return");
                    actors.get(0).verifyReturned(helper); actors.get(1).verifyReturned(helper);
                    kill(actors.get(2).player(), secondTarget); stage++;
                }
                case 3 -> {
                    if (runtime.run(first.record.id) != null && first.record.dimensionDisposing && runtime.level(first) == null) {
                        check(runtime.slots().get(first.record.slot).state() == SlotAllocator.State.CLEANING,
                                "Closing the level must keep the slot leased across ticks until disk disposal is confirmed");
                        sawClosedStorageWithLease = true;
                    }
                    if (!second.record.confirmedEnemyDeaths.contains(secondTarget.getUUID()) || runtime.run(first.record.id) != null) { return; }
                    check(sawClosedStorageWithLease, "Disk disposal must yield a server tick after closing the level");
                    check(runtime.slots().get(first.record.slot).state() == SlotAllocator.State.FREE && first.placer.ticketCount() == 0 && first.cleanup.ticketCount() == 0,
                            "Only verified cleanup may release the first slot and all of its tickets");
                    verifyDisposed(first);
                    observer.verifyReturned(helper);
                    watch(actors.get(2).player());
                    observer.player().server.getPlayerList().remove(observer.player());
                    observer.channel().finishAndReleaseAll();
                    observerOffline = true;
                    check(SaodgApi.runId(staleArrow) == null && SaodgApi.runId(staleEnemy) == null,
                            "Old objects must lose combat authority when their run closes");
                    check(!second.record.completed.contains(secondRoom) && required(second).size() == 1, "The second party must keep its one remaining star while cleanup runs");
                    check(runtime.level(second).getBlockState(door(second, firstGate(second))).is(Blocks.COAL_BLOCK),
                            "Cleaning the first slot must preserve the other active party's centered coal door");
                    SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.set(false);
                    replacement = open(0, 88415);
                    check(replacement.record.dimensionNumber > second.record.dimensionNumber, "Reusing a slot must allocate a new dimension number");
                    check(replacement.record.slot == first.record.slot && !replacement.record.id.equals(first.record.id) && !replacement.record.vanillaEnemies && second.record.vanillaEnemies,
                            "A fresh run must reuse only the released slot, with a new identity and independently frozen enemy policy");
                    stage++;
                }
                case 4 -> {
                    if (replacement.record.phase != RunPhase.EXPLORING) { return; }
                    runtime.teleportToRoom(replacement, actors.get(0).player(), replacement.bloodRoute.rooms().get(1));
                    runtime.teleportToRoom(replacement, actors.get(1).player(), replacement.bloodRoute.rooms().get(1)); stage++;
                }
                case 5 -> {
                    if (replacement.record.managed.size() < 4) { return; }
                    freeze(replacement); var target = required(replacement).get(0);
                    rejectContext(actors.get(0).player(), first.record.id, first.record.revision, 2);
                    check(runtime.runForPlayer(actors.get(0).player().getUUID()) == replacement && replacement.record.phase == RunPhase.EXPLORING,
                            "An encoded leave request from the closed run cannot leave the new run that reused its slot");
                    check(SaodgApi.runId(staleEnemy) == null && !SaodgApi.canHarm(staleEnemy, target) && !runtime.projectiles().canHit(staleArrow, target),
                            "Old run objects must not be reauthorized by slot reuse");
                    var level = runtime.level(replacement);
                    var forged = (LivingEntity) target.getType().create(level); forged.setUUID(target.getUUID()); forged.setPos(target.position());
                    forged.getPersistentData().merge(target.getPersistentData().copy());
                    check(SaodgApi.runId(forged) == null && !runtime.isRegisteredEnemy(replacement, forged), "A duplicate UUID/NBT object must not impersonate an actual custom managed enemy");
                    unchanged(target, () -> target.hurt(level.damageSources().mobAttack(forged), 3), "Forged managed identity cannot apply damage");
                    kill(actors.get(2).player(), required(second).get(0)); stage++;
                }
                case 6 -> {
                    if (!second.record.completed.contains(secondRoom)) { return; }
                    check(second.bloodRoute.keys(second.record.completed, second.record.openedRouteDoors) == 1
                            && !replacement.record.completed.contains(replacement.bloodRoute.rooms().get(1)), "The surviving party must continue and earn its own key after slot reuse");
                    verifyProjection(replacement, 0); verifyProjection(second, 2);
                    for (Actor actor : actors) { runtime.leave(actor.player()); actor.verifyReturned(helper); }
                    check(runtime.pendingReturns() == pendingBefore + 1, "All four members must return while the offline observer keeps a return record"); stage++;
                }
                case 7 -> {
                    if (runtime.run(replacement.record.id) != null || runtime.run(second.record.id) != null) { return; }
                    for (var run : List.of(first, second, replacement)) {
                        check(runtime.slots().get(run.record.slot).state() == SlotAllocator.State.FREE && run.placer.ticketCount() == 0 && run.cleanup.ticketCount() == 0,
                                "Both parties and the reused slot must end with no tickets or active lease");
                        verifyDisposed(run);
                    }
                    var rejoined = ProcessRecoveryGameTest.login(observer.player().server, observer.player().getUUID());
                    observer = new Actor(rejoined.player(), rejoined.channel(), observer.home(), observer.item(), observer.wallet());
                    observerOffline = false;
                    observer.verifyReturned(helper);
                    check(runtime.pendingReturns() == pendingBefore, "Login must settle the offline observer's return after the target world is gone");
                    close(); helper.succeed();
                }
                default -> throw new IllegalStateException("Unknown concurrent fixture stage");
            }
        }
        void watchFirst() throws Exception {
            var player = observer.player();
            var target = actors.get(0).player();
            var dispatcher = player.server.getCommands().getDispatcher();
            String watch = "saodg admin watch " + target.getGameProfile().getName();
            try {
                dispatcher.execute(watch, player.createCommandSourceStack());
                throw new IllegalStateException("A non-operator must not start watching");
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException expected) {
                check(player.level() == helper.getLevel(), "Rejected watch must not move the player");
            }
            var source = player.createCommandSourceStack().withPermission(2);
            try {
                SaodgConfig.ADMIN_WATCH_ENABLED.set(false);
                check(dispatcher.execute(watch, source) == 0 && player.level() == helper.getLevel(), "The server setting must disable watch");
            } finally { SaodgConfig.ADMIN_WATCH_ENABLED.set(true); }
            watch(target);
            check(player.level() == runtime.level(first)
                    && player.isSpectator() && player.distanceToSqr(target) <= 4 && SaodgApi.runId(player) == null,
                    "OP watch must land beside the target without adding an instance member");
            check(dispatcher.execute("saodg admin unwatch", source) == 1, "OP unwatch must succeed");
            observer.verifyReturned(helper);
            check(dispatcher.execute(watch, source) == 1, "The observer must be able to watch again until automatic return");
        }
        void watch(ServerPlayer target) throws Exception {
            var player = observer.player();
            int result = player.server.getCommands().getDispatcher().execute("saodg admin watch " + target.getGameProfile().getName(),
                    player.createCommandSourceStack().withPermission(2));
            check(result == 1, "The administrator must be able to watch the target");
        }
        void verifyDisposed(InstanceService.RuntimeRun run) {
            var root = helper.getLevel().getServer().getWorldPath(LevelResource.ROOT);
            check(runtime.level(run) == null && !Files.exists(root.resolve("dimensions/saodg").resolve(run.record.dimensionKey().location().getPath())),
                    "Temporary dimension must be unloaded and its directory removed");
        }
        void probeDamage(InstanceService.RuntimeRun from, InstanceService.RuntimeRun to, int sourceIndex, int targetIndex) throws Exception {
            var level = runtime.level(from);
            var foreign = runtime.level(to);
            var player = actors.get(sourceIndex).player(); var ally = actors.get(sourceIndex + 1).player();
            var other = actors.get(targetIndex).player(); var ownEnemy = required(from).get(0); var foreignEnemy = required(to).get(0);
            Vec3 home = player.position(); Vec3 monsterHome = ownEnemy.position();
            check(SaodgApi.canSupport(player, ally) && SaodgApi.canHarm(player, ownEnemy), "Legal same-instance support and combat must remain permitted");
            check(cn.saodg.integration.sao.SaoBalancedDamageHooks.allowed(ownEnemy, level.damageSources().playerAttack(player)), "The owner guard must retain legal source-attributed same-instance damage");
            check(!cn.saodg.integration.sao.SaoBalancedDamageHooks.allowed(ownEnemy, level.damageSources().generic()), "Unattributed damage cannot borrow a nearby caster for a managed target");
            unchanged(ally, () -> ally.hurt(level.damageSources().playerAttack(player), 3), "Friendly fire remains disabled within each party");
            var shot = arrow(player);
            check(from.record.id.equals(SaodgApi.runId(shot)) && runtime.projectiles().canHit(shot, ownEnemy), "The control projectile must have a real observed birth and valid own target");
            player.setPos(foreignEnemy.position());
            check(player.distanceToSqr(foreignEnemy) < .001 && from.record.id.equals(SaodgApi.runId(player)), "The foreign attacker is physically colocated but must retain original ownership");
            unchanged(foreignEnemy, () -> foreignEnemy.hurt(level.damageSources().playerAttack(player), 3), "Cross-instance melee must fail even when physically colocated");
            check(!cn.saodg.integration.sao.SaoBalancedDamageHooks.allowed(foreignEnemy, level.damageSources().playerAttack(player)), "The balance-owner guard must reject the physically colocated other-party source");
            check(!SaodgApi.canSupport(player, other) && !SaodgApi.canHarm(player, foreignEnemy), "Cross-instance support and skill filters must reject the colocated actor");
            var placedOpt = to.layout.rooms().stream().filter(room -> !to.snapshot.rooms().get(room.definitionId()).secrets().isEmpty()).findFirst();
            if (placedOpt.isPresent()) {
                var placed = placedOpt.get();
                var definition = to.snapshot.rooms().get(placed.definitionId());
                BlockPos secret = StructurePlacer.world(to.record.slot, placed, definition, definition.secrets().get(0));
                player.setPos(Vec3.atCenterOf(secret));
                check(!runtime.encounters().interact(player, secret), "Matching coordinates in another world must not reveal a secret");
                check(to.record.secrets.isEmpty(), "Foreign interaction cannot reveal or award another party's secret");
            }
            int gate = firstGate(to); BlockPos door = door(to, gate);
            check(foreign.getBlockState(door).is(Blocks.COAL_BLOCK), "The foreign key door must actually occupy its centered gap plane");
            player.setPos(Vec3.atCenterOf(door));
            var opened = Set.copyOf(to.record.openedRouteDoors); long revision = to.record.revision;
            check(!runtime.encounters().interact(player, door)
                            && to.record.openedRouteDoors.equals(opened) && to.record.revision == revision && foreign.getBlockState(door).is(Blocks.COAL_BLOCK),
                    "A door in another dimension cannot consume a key, open blocks or change its journal revision");
            rejectContext(player, to.record.id, to.record.revision, 1);
            check(runtime.runForPlayer(player.getUUID()) == from && runtime.run(to.record.id) == to,
                    "A serialized foreign-context leave intent cannot remove either party");
            player.setPos(home);
            shot.setPos(foreignEnemy.position());
            unchanged(foreignEnemy, () -> foreignEnemy.hurt(level.damageSources().arrow(shot, player), 3), "A valid own projectile moved into another instance cannot damage its enemy");
            check(!runtime.projectiles().canHit(shot, foreignEnemy), "Projectile ownership and path checks must reject the foreign impact"); shot.discard();
            ownEnemy.setPos(other.position());
            unchanged(other, () -> other.hurt(level.damageSources().mobAttack(ownEnemy), 3), "A moved foreign monster cannot damage the other party"); ownEnemy.setPos(monsterHome);
            float health = ownEnemy.getHealth(); ownEnemy.invulnerableTime = 0; ownEnemy.hurt(level.damageSources().playerAttack(player), 1);
            check(ownEnemy.getHealth() < health, "A real legal hit must still lower health, proving rejection did not disable all combat");
        }
        int firstGate(InstanceService.RuntimeRun run) {
            int source = run.bloodRoute.rooms().get(1);
            return run.bloodRoute.keySources().entrySet().stream().filter(entry -> entry.getValue() == source).mapToInt(java.util.Map.Entry::getKey).findFirst().orElseThrow();
        }
        BlockPos door(InstanceService.RuntimeRun run, int gate) {
            var link = run.layout.links().get(gate); int source = run.bloodRoute.keySources().get(gate); var room = run.layout.rooms().get(source);
            var port = RoomGeometry.doorway(Layout.port(room, link.a() == source ? link.portA() : link.portB()), false);
            return StructurePlacer.origin(run.record.slot, room).offset((port.min().x() + port.max().x()) / 2, port.min().y(), (port.min().z() + port.max().z()) / 2);
        }
        void openOwnCenteredDoor(InstanceService.RuntimeRun run, InstanceService.RuntimeRun other) throws Exception {
            int gate = firstGate(run); var link = run.layout.links().get(gate); int source = run.bloodRoute.keySources().get(gate);
            check(link.a() == source || link.b() == source, "The first trial key door must border its cleared source room");
            var room = run.layout.rooms().get(source); var port = RoomGeometry.doorway(Layout.port(room, link.a() == source ? link.portA() : link.portB()), false);
            BlockPos marker = door(run, gate); var player = actors.get(0).player();
            player.setPos(Vec3.atBottomCenterOf(marker).add(-port.facing().dx * 1.75, 0, -port.facing().dz * 1.75));
            check(ReturnLocation.safe(player.serverLevel(), player.getX(), player.getY(), player.getZ())
                            && runtime.encounters().legalPosition(run, player) && runtime.encounters().roomInteraction().reachable(player, marker),
                    "The valid key click must come from a safe legal point inside its discovered source room");
            var otherOpened = Set.copyOf(other.record.openedRouteDoors); long otherRevision = other.record.revision;
            boolean interacted = runtime.encounters().interact(player, marker);
            check(interacted && run.record.openedRouteDoors.contains(gate)
                            && player.level().getBlockState(marker).isAir() && run.bloodRoute.keys(run.record.completed, run.record.openedRouteDoors) == 0,
                    "An earned key must open its own centered coal door: accepted=" + interacted + ", opened=" + run.record.openedRouteDoors.contains(gate)
                            + ", keys=" + run.bloodRoute.keys(run.record.completed, run.record.openedRouteDoors) + ", block=" + player.level().getBlockState(marker)
                            + ", canAct=" + runtime.canAct(player.getUUID()) + ", tick=" + player.server.getTickCount());
            long revision = run.record.revision;
            runtime.encounters().interact(player, marker);
            check(run.record.revision == revision
                            && run.bloodRoute.keys(run.record.completed, run.record.openedRouteDoors) == 0,
                    "A repeated same-tick door click cannot consume a second key or advance the revision");
            check(other.record.openedRouteDoors.equals(otherOpened) && other.record.revision == otherRevision
                            && runtime.level(other).getBlockState(door(other, firstGate(other))).is(Blocks.COAL_BLOCK),
                    "Opening one party's door must preserve the other party's actual coal door and route journal");
        }
        void rejectContext(ServerPlayer player, UUID context, long revision, long sequence) throws Exception {
            var bytes = new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
            try {
                var field = UiSyncService.class.getDeclaredField("sessions"); field.setAccessible(true);
                var previous = ((java.util.Map<?, ?>) field.get(runtime.ui())).get(player.getUUID());
                if (previous != null) {
                    var lastAction = previous.getClass().getDeclaredField("lastAction"); lastAction.setAccessible(true);
                    var request = previous.getClass().getDeclaredField("request"); request.setAccessible(true);
                    check(player.server.getTickCount() - lastAction.getLong(previous) >= 4 && sequence > request.getLong(previous),
                            "A stale-context probe must pass rate and sequence guards so it exercises context validation");
                }
                new ClientAction(ClientAction.Kind.LEAVE, context, revision, sequence, "").encode(bytes);
                runtime.ui().action(player, ClientAction.decode(bytes));
                check(!bytes.isReadable(), "The complete serialized intent must be consumed by its real decoder");
                var session = ((java.util.Map<?, ?>) field.get(runtime.ui())).get(player.getUUID());
                var notice = session.getClass().getDeclaredField("notice"); notice.setAccessible(true);
                check("saodg.ui.stale_context".equals(notice.get(session)), "The actual intent handler must explicitly reject the foreign/closed context, rather than merely skip a throttled request");
            } finally { bytes.release(); }
        }
        void verifyProjection(InstanceService.RuntimeRun run, int offset) throws Exception {
            var method = UiSyncService.class.getDeclaredMethod("snapshot", ServerPlayer.class, String.class); method.setAccessible(true);
            for (int i = offset; i < offset + 2; i++) {
                var payload = (CompoundTag) method.invoke(runtime.ui(), actors.get(i).player(), ""); var view = payload.getCompound("run");
                var ids = new HashSet<UUID>();
                for (Tag value : view.getList("team", Tag.TAG_COMPOUND)) {
                    var member = (CompoundTag) value; var actual = helper.getLevel().getServer().getPlayerList().getPlayer(member.getUUID("id"));
                    ids.add(member.getUUID("id"));
                    check(actual != null && member.contains("health", Tag.TAG_FLOAT) && member.contains("max_health", Tag.TAG_FLOAT)
                                    && member.getFloat("health") == actual.getHealth() && member.getFloat("max_health") == actual.getMaxHealth(),
                            "Same-run roster vitals must come from the actual online bodies, not cached or other-instance health");
                }
                check(view.getUUID("id").equals(run.record.id) && ids.equals(Set.copyOf(run.record.members)), "Each actual player's projection must contain only their own run and frozen roster");
                var player = actors.get(i).player(); var home = player.position();
                check(cn.saodg.application.SkillMovementPolicy.allows(player, home, false), "A legal body must retain ordinary stationary movement permission");
                check(cn.saodg.application.SkillMovementPolicy.allows(player, new Vec3(home.x, 109, home.z), false),
                        "A native airborne destination with its whole body inside the room must remain legal");
                check(!cn.saodg.application.SkillMovementPolicy.allows(player, new Vec3(home.x, 111, home.z), false)
                                && !cn.saodg.application.SkillMovementPolicy.allows(player, new Vec3(home.x, 111, home.z), true),
                        "Both velocity and teleport must reject a body above the instance ceiling even when its feet are inside");
                check(player.position().equals(home) && runtime.runForPlayer(player.getUUID()) == run,
                        "Movement permission queries must not move the body or change its run");
            }
        }
        Arrow arrow(ServerPlayer player) {
            var level = player.serverLevel(); var arrow = new Arrow(level, player);
            arrow.pickup = net.minecraft.world.entity.projectile.AbstractArrow.Pickup.DISALLOWED; arrow.setNoGravity(true);
            check(level.addFreshEntity(arrow), "A fixture projectile must actually join the level"); return arrow;
        }
        void freeze(InstanceService.RuntimeRun run) {
            var level = runtime.level(run);
            for (UUID id : run.record.managed.keySet()) { if (level.getEntity(id) instanceof Mob mob) { mob.setNoAi(true); mob.setDeltaMovement(Vec3.ZERO); } }
        }
        List<LivingEntity> required(InstanceService.RuntimeRun run) {
            var level = runtime.level(run);
            return run.record.managed.values().stream().filter(value -> value.required() && !run.record.confirmedEnemyDeaths.contains(value.id()))
                    .map(value -> (LivingEntity) level.getEntity(value.id())).filter(java.util.Objects::nonNull).filter(LivingEntity::isAlive).toList();
        }
        void kill(ServerPlayer player, LivingEntity target) { target.invulnerableTime = 0; check(target.hurt(player.damageSources().playerAttack(player), 100000), "Legal own-party lethal damage must be accepted"); }
        void unchanged(LivingEntity target, Runnable attack, String message) { float health = target.getHealth(); target.invulnerableTime = 0; attack.run(); check(target.getHealth() == health, message); }
        void check(boolean value, String message) { helper.assertTrue(value, message); }
        void close() {
            if (closed) { return; } closed = true;
            try {
                for (var run : new InstanceService.RuntimeRun[] {first, second, replacement}) {
                    if (run != null && runtime.run(run.record.id) == run) { runtime.abort(run.record.id, "concurrent_fixture_cleanup"); }
                }
                for (Actor actor : actors) { runtime.returnPlayer(actor.player()); }
                if (observer != null && !observerOffline) { runtime.returnPlayer(observer.player()); }
            } catch (Exception error) { Saodg.LOGGER.error("Concurrent fixture return remains pending", error); }
            SaodgConfig.ENABLE_DEVELOPMENT_RUNS.set(oldEnabled); SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.set(oldRewards);
            SaodgConfig.UNRESTRICTED_DEVELOPMENT_ENTRY.set(oldUnrestricted); SaodgConfig.PRESET.set(oldPreset);
            SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.set(oldVanilla); SaodgConfig.GENERATION_TIMEOUT_TICKS.set(oldTimeout);
            helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY).set(oldKeep, helper.getLevel().getServer());
            for (Actor actor : actors) { actor.player().server.getPlayerList().remove(actor.player()); actor.channel().finishAndReleaseAll(); }
            if (observer != null && !observerOffline) { observer.player().server.getPlayerList().remove(observer.player()); observer.channel().finishAndReleaseAll(); }
        }
    }

    private record Actor(ServerPlayer player, io.netty.channel.embedded.EmbeddedChannel channel, BlockPos home, CompoundTag item, long wallet) {
        static Actor join(GameTestHelper helper, int index) throws Exception {
            var server = helper.getLevel().getServer();
            var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
            var channel = new io.netty.channel.embedded.EmbeddedChannel(); channel.pipeline().addLast("packet_handler", connection);
            connection.channelActive(channel.pipeline().context(connection)); connection.setProtocol(net.minecraft.network.ConnectionProtocol.PLAY);
            net.minecraftforge.network.NetworkHooks.registerServerLoginChannel(connection,
                    new net.minecraft.network.protocol.handshake.ClientIntentionPacket("concurrent-test", 0, net.minecraft.network.ConnectionProtocol.LOGIN));
            var player = new ServerPlayer(server, helper.getLevel(), new com.mojang.authlib.GameProfile(UUID.randomUUID(), "dg_pair_" + index));
            server.getPlayerList().placeNewPlayer(connection, player);
            var home = helper.absolutePos(new BlockPos(1, 1, 1)); helper.getLevel().setBlock(home.below(), Blocks.STONE.defaultBlockState(), 2);
            helper.getLevel().setBlock(home, Blocks.AIR.defaultBlockState(), 2); helper.getLevel().setBlock(home.above(), Blocks.AIR.defaultBlockState(), 2);
            player.teleportTo(helper.getLevel(), home.getX() + .5, home.getY(), home.getZ() + .5, 37, 11); player.setGameMode(GameType.CREATIVE);
            player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(2000); player.setHealth(2000);
            var stack = new ItemStack(Items.DIAMOND, index + 1); stack.getOrCreateTag().putInt("saodg_concurrent_fixture", index); player.getInventory().items.set(0, stack);
            long wallet = 700000L + index; var persisted = player.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
            persisted.putLong("sao_kol_balance", wallet); player.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG, persisted);
            return new Actor(player, channel, home, stack.save(new CompoundTag()), wallet);
        }
        void verifyReturned(GameTestHelper helper) throws Exception {
            helper.assertTrue(player.level() == helper.getLevel() && player.blockPosition().equals(home) && player.gameMode.getGameModeForPlayer() == GameType.CREATIVE,
                    "Each member must return to their exact original world, safe position and mode");
            helper.assertTrue(player.getInventory().items.get(0).save(new CompoundTag()).equals(item) && player.getInventory().items.stream().skip(1).allMatch(ItemStack::isEmpty)
                            && player.getPersistentData().getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG).getLong("sao_kol_balance") == wallet,
                    "Return and cleanup must preserve each player's exact item NBT/count and native wallet");
            var file = player.server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(player.getUUID() + ".dat"); var saved = AtomicNbtStore.decode(Files.readAllBytes(file));
            helper.assertTrue(saved.getString("Dimension").equals(helper.getLevel().dimension().location().toString()) && saved.getInt("playerGameType") == GameType.CREATIVE.getId(),
                    "The native player file must durably confirm the return");
        }
    }
}
