package cn.saodg.application;

import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.puzzle.MathChallenge;
import cn.saodg.domain.reward.RewardProfile;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.content.DungeonContent;
import cn.saodg.platform.forge.AssetGuard;
import cn.saodg.platform.forge.SaodgRegistries;
import cn.saodg.platform.forge.StructurePlacer;
import cn.saodg.platform.forge.entity.DungeonMathNpc;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.*;

/** NPC identity is held by this server service, never inferred from client/NBT tags. */
public final class MathChallengeService {
    private record RoomKey(UUID run, int room) {}
    private record Context(InstanceService.RuntimeRun run, Layout.PlacedRoom placed, MathChallenge state, DungeonMathNpc npc) {}
    private final MinecraftServer server;
    private final InstanceService instances;
    private final EncounterService encounters;
    private final Map<RoomKey, UUID> npcs = new HashMap<>();
    private final Map<UUID, Integer> lastTalk = new HashMap<>();
    private final SecureRandom random = new SecureRandom();
    public MathChallengeService(MinecraftServer server, InstanceService instances, EncounterService encounters) {
        this.server = server; this.instances = instances; this.encounters = encounters;
    }
    public void observe(InstanceService.RuntimeRun run, Layout.PlacedRoom placed, DungeonContent.Room definition) throws IOException {
        if (!run.record.mathChallenges.containsKey(placed.index())) {
            run.record.mathChallenges.put(placed.index(), new MathChallenge(random.nextLong())); instances.checkpoint();
        }
        var key = new RoomKey(run.record.id, placed.index());
        var level = Objects.requireNonNull(server.getLevel(cn.saodg.platform.forge.InstanceServiceDimension.KEY));
        if (npcs.containsKey(key) && level.getEntity(npcs.get(key)) instanceof DungeonMathNpc npc && owns(npc)) { return; }
        if (npcs.containsKey(key) && level.getEntity(npcs.get(key)) != null) { throw new IOException("math NPC ownership lost"); }
        var npc = SaodgRegistries.MATH_NPC.get().create(level);
        if (npc == null) { throw new IOException("math NPC factory failed"); }
        var at = StructurePlacer.world(run.record.slot, placed, definition, definition.mathNpc());
        npc.bind(run.record.id, placed.index()); npc.moveTo(at.getX()+.5, at.getY(), at.getZ()+.5, 180, 0);
        // The approved room currently declares 0 degrees; facing follows a rotated future definition.
        npc.setYRot(placed.rotation()*90F); npc.yHeadRot = npc.getYRot(); npc.yBodyRot = npc.getYRot();
        if (!cn.saodg.platform.forge.ReturnLocation.safe(level, npc.getX(), npc.getY(), npc.getZ()) || !level.noCollision(npc)) {
            throw new IOException("unsafe math NPC location");
        }
        npcs.put(key, npc.getUUID());
        if (!level.addFreshEntity(npc)) { npcs.remove(key); throw new IOException("math NPC insertion rejected"); }
    }
    public boolean owns(Entity entity) {
        if (!(entity instanceof DungeonMathNpc npc) || npc.runId() == null || !(entity.level() instanceof ServerLevel level)
                || level.getServer() != server || !entity.level().dimension().equals(cn.saodg.platform.forge.InstanceServiceDimension.KEY)
                || !npc.getUUID().equals(npcs.get(new RoomKey(npc.runId(), npc.roomId())))) { return false; }
        var run = instances.run(npc.runId());
        if (run == null || run.layout == null || npc.roomId() < 0 || npc.roomId() >= run.layout.rooms().size()) { return false; }
        var placed = run.layout.rooms().get(npc.roomId()); var definition = run.snapshot.rooms().get(placed.definitionId());
        if (!definition.puzzle().equals(MathChallenge.TYPE) || !run.record.mathChallenges.containsKey(placed.index())) { return false; }
        var at = StructurePlacer.world(run.record.slot, placed, definition, definition.mathNpc());
        return npc.distanceToSqr(at.getX()+.5, at.getY(), at.getZ()+.5) < .0001 && !npc.isPassenger() && !npc.isVehicle();
    }
    private Context context(ServerPlayer player) {
        var run = instances.runForPlayer(player.getUUID());
        if (!server.isSameThread() || player.server != server || server.getPlayerList().getPlayer(player.getUUID()) != player
                || !instances.healthy() || run == null || run.layout == null || !run.record.phase.isCombatTimed()
                || run.record.phase == RunPhase.BOSS_ACTIVE || !player.isAlive() || player.isSpectator() || player.hasDisconnected()
                || AssetGuard.frozen(player) || !instances.canAct(player.getUUID()) || !encounters.legalPosition(run, player)) { return null; }
        var placed = encounters.roomAt(run, player.blockPosition());
        if (placed == null || !run.record.discovered.contains(placed.index())) { return null; }
        var state = run.record.mathChallenges.get(placed.index()); var id = npcs.get(new RoomKey(run.record.id, placed.index()));
        if (state == null || id == null || !(player.serverLevel().getEntity(id) instanceof DungeonMathNpc npc) || !owns(npc)
                || player.distanceToSqr(npc) > Math.pow(cn.saodg.platform.forge.SaodgConfig.MATH_INTERACTION_DISTANCE.get(), 2) || !player.hasLineOfSight(npc)) { return null; }
        return new Context(run, placed, state, npc);
    }
    public boolean talk(ServerPlayer player, DungeonMathNpc npc) {
        var context = context(player);
        if (context == null || context.npc() != npc) { return false; }
        int tick = server.getTickCount();
        int cooldown = cn.saodg.platform.forge.SaodgConfig.MATH_TALK_COOLDOWN_TICKS.get();
        if (tick - lastTalk.getOrDefault(player.getUUID(), tick - cooldown) < cooldown) { return true; }
        lastTalk.put(player.getUUID(), tick); show(player, context); return true;
    }
    public void action(ServerPlayer player, UUID runId, int room, long revision, String choice) throws IOException {
        var context = context(player);
        if (context == null || !context.run().record.id.equals(runId) || context.placed().index() != room) { throw new IllegalStateException("saodg.math.approach"); }
        var state = context.state(); int question = state.question();
        if (choice.equals("continue")) { state.startBonus(revision); }
        else if (choice.equals("skip")) { state.skipBonus(revision); }
        else {
            if (!Set.of("0", "1", "2").contains(choice)) { throw new IllegalArgumentException("saodg.error.request"); }
            var result = state.answer(revision, Integer.parseInt(choice));
            if (result.correct()) { context.run().record.recordAction(player.getUUID(), "math_question:" + room + ":" + question); }
            player.sendSystemMessage(Component.translatable(result.correct() ? "saodg.math.correct" : question < 3 ? "saodg.math.wrong_retry" : "saodg.math.wrong_bonus"));
            if (result.cleared()) { encounters.completeRoom(context.run(), room); }
            if (result.bonus()) {
                instances.notifyRun(context.run(), "saodg.math.bonus", question+1, context.run().record.rewardTuning.mathBonus());
            }
        }
        var diagnostic = new net.minecraft.nbt.CompoundTag();
        diagnostic.putString("puzzle", MathChallenge.TYPE); diagnostic.putInt("progress", Math.min(3,state.question()));
        diagnostic.putLong("puzzle_revision", state.revision()); diagnostic.putInt("math_bonuses", state.bonuses());
        context.run().record.encounterDiagnostics.put(Integer.toString(room), diagnostic);
        instances.checkpoint(); show(player, context);
    }
    private Component link(Context context, String choice, Component label) {
        String command = "/saodg math " + context.run().record.id + " " + context.placed().index() + " " + context.state().revision() + " " + choice;
        return label.copy().withStyle(style -> style.withColor(net.minecraft.ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command)));
    }
    private void show(ServerPlayer player, Context context) {
        var state = context.state();
        if (state.finished()) {
            player.sendSystemMessage(Component.translatable("saodg.math.finished", state.bonuses(), state.bonuses()*context.run().record.rewardTuning.mathBonus())); return;
        }
        if (state.awaitingBonus()) {
            player.sendSystemMessage(Component.translatable("saodg.math.base_done", context.run().record.rewardTuning.mathBonus()));
            player.sendSystemMessage(link(context,"continue",Component.translatable("saodg.math.continue"))
                    .copy().append("  ").append(link(context,"skip",Component.translatable("saodg.math.skip")))); return;
        }
        var question = state.questions().get(state.question());
        player.sendSystemMessage(Component.translatable(state.question() < 3 ? "saodg.math.prompt" : "saodg.math.bonus_prompt",
                state.question()+1, Component.translatable(question.key(), question.arguments().toArray())));
        var options = Component.empty();
        for (int i=0;i<3;i++) { options.append(link(context,""+i,Component.literal("[" + (char)('A'+i) + "] " + question.options().get(i)))).append("  "); }
        player.sendSystemMessage(options);
        if (state.completed()) { player.sendSystemMessage(link(context,"skip",Component.translatable("saodg.math.skip"))); }
    }
    public void closed(UUID run) {
        var level = server.getLevel(cn.saodg.platform.forge.InstanceServiceDimension.KEY);
        npcs.entrySet().removeIf(entry -> {
            if (!entry.getKey().run().equals(run)) { return false; }
            if (level != null && level.getEntity(entry.getValue()) instanceof DungeonMathNpc npc) { npc.discard(); }
            return true;
        });
        var runtime = instances.run(run);
        if (runtime != null) { runtime.record.members.forEach(lastTalk::remove); }
    }
    public void stop() { new HashSet<>(npcs.keySet()).forEach(key -> closed(key.run())); lastTalk.clear(); }
}
