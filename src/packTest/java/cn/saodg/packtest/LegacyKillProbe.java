package cn.saodg.packtest;

import cn.saodg.api.SaodgApi;
import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.InstanceServiceDimension;
import com.google.gson.GsonBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.GameType;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Explicitly gated notification/kill-API fixture; no dungeon admission, generation or player teleport. */
final class LegacyKillProbe {
    private int ticks, phase, wait;
    private boolean done;
    private NativeOwnerProbe.Actor actor;
    private Zombie managed, wild;
    private CompoundTag managedMarker;
    private net.minecraft.server.level.ServerLevel chunkWorld;
    private boolean addedChunkTicket;
    private final Map<String, Object> report = new LinkedHashMap<>();
    LegacyKillProbe() { MinecraftForge.EVENT_BUS.addListener(this::tick); }
    private void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || done || !Boolean.getBoolean("saodg.packLegacyKillAcceptance")) { return; }
        if (++ticks < 40) { return; }
        try {
            if (phase == 0) {
                require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private fixture directory mismatch");
                require(event.getServer().getPlayerList().getPlayerCount() == 0 && InstanceService.require(event.getServer()).runs().isEmpty(), "Private warmup requires no real players or runs");
                chunkWorld = Objects.requireNonNull(event.getServer().getLevel(InstanceServiceDimension.KEY));
                addedChunkTicket = !chunkWorld.getForcedChunks().contains(net.minecraft.world.level.ChunkPos.asLong(3, 3));
                if (addedChunkTicket) { chunkWorld.setChunkForced(3, 3, true); }
                chunkWorld.getChunk(3, 3); phase = -1; return;
            }
            if (phase == -1) {
                if (++wait < 5) { return; } wait = 0;
                managed = zombie(chunkWorld, 50, 70, 50); phase = -2; return;
            }
            if (phase == -2) {
                report.put("managed_removed", managed.isRemoved()); report.put("managed_added_to_world", managed.isAddedToWorld());
                report.put("managed_removal_reason", String.valueOf(managed.getRemovalReason()));
                if (chunkWorld.getEntity(managed.getUUID()) != managed) { require(++wait < 20, "Native world did not publish the actual zombie within twenty ticks"); return; }
                report.put("managed_publication_wait_ticks", wait); wait = 0; start(event.getServer()); phase = 1; return;
            }
            if (++wait < 4) { return; } wait = 0;
            if (phase == 1) {
                require(balance() == 0, "Managed death notification must not pay legacy combat income");
                require(!kube(managed).getBoolean("saoKolDeathPaid") && !kube(managed).getBoolean("saoHistoryDeathCredited"), "Managed notifications must skip legacy wallet and history callbacks");
                report.put("managed_legacy_income", 0); report.put("managed_history_skipped", true);
                wild = zombie(event.getServer().overworld(), actor.player().getX() + 2, actor.player().getY(), actor.player().getZ());
                wild.getPersistentData().put("saodg", managedMarker.copy());
                require(!SaodgApi.isManaged(wild) && SaodgApi.countsForLegacyKills(wild), "A forged NBT marker cannot suppress ordinary-world behavior");
                wild.setHealth(0); require(!MinecraftForge.EVENT_BUS.post(new LivingDeathEvent(wild, actor.player().damageSources().playerAttack(actor.player()))), "Ordinary notification must not be canceled");
                phase = 2; return;
            }
            require(balance() > 0 && kube(wild).getBoolean("saoKolDeathPaid"), "Ordinary-world native zombie still earns actual legacy combat income");
            require(kube(wild).getBoolean("saoHistoryDeathCredited"), "Ordinary kill history still observes the native death notification");
            report.put("ordinary_legacy_income", balance()); report.put("ordinary_history_preserved", true); report.put("forged_nbt_ignored", true);
            require(InstanceService.require(event.getServer()).runs().isEmpty(), "No synthetic registration may survive its synchronous scope");
            finish(event.getServer(), null);
        } catch (Throwable error) { finish(event.getServer(), error); }
    }
    private void start(MinecraftServer server) throws Exception {
        require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private fixture directory mismatch");
        var service = InstanceService.require(server); require(server.getPlayerList().getPlayerCount() == 0 && service.runs().isEmpty(), "No real players or instances may be active");
        report.put("stage", "native_legacy_kill_policy"); actor = NativeOwnerProbe.prepareActor(server, "dg_legacy_probe");
        server.getPlayerList().placeNewPlayer(actor.connection(), actor.player()); actor.player().setGameMode(GameType.SURVIVAL);
        report.put("actor", actor.player().getUUID().toString()); require(balance() == 0, "Fresh private actor must start without currency");
        var content = Saodg.CONTENT.snapshot(); var definition = content.dungeons().get("saodg:ruins_01");
        var layout = new LayoutGenerator().generate(12345L, content.hash(), definition.sequences().get("trial"), content.pool(definition));
        var record = new RunRecord(UUID.randomUUID(), 0, List.of(actor.player().getUUID()), layout, content, definition, "trial");
        record.phase = RunPhase.EXPLORING; record.vanillaEnemies = true; record.legacyKillObjectives = false;
        var run = new InstanceService.RuntimeRun(record, null, null);
        Map<UUID, InstanceService.RuntimeRun> runs = map(service, "runs"); Map<UUID, UUID> entities = map(service, "entityRuns");
        require(managed != null && managed.level() == server.getLevel(InstanceServiceDimension.KEY), "Prewarmed native entity must remain in the private dungeon world");
        require(!SaodgApi.isManaged(managed), "Unregistered same-type entities are not managed");
        runs.put(record.id, run);
        try {
            var encounter = UUID.randomUUID();
            service.registerEnemy(run, new RunRecord.ManagedEntity(managed.getUUID(), encounter, 0, "minecraft:zombie", false));
            managedMarker = new CompoundTag(); managedMarker.putInt("schema", 1); managedMarker.putUUID("run_id", record.id);
            managedMarker.putUUID("encounter_id", encounter); managedMarker.putInt("room_id", 0); managedMarker.putString("role", "required_enemy");
            managedMarker.putString("reward_policy", "managed_completion"); managedMarker.putBoolean("starred", true);
            managed.getPersistentData().put("saodg", managedMarker.copy());
            report.put("marker_schema", "actual_saodg_compound_v1");
            report.put("managed_world_lookup_same_object", ((net.minecraft.server.level.ServerLevel) managed.level()).getEntity(managed.getUUID()) == managed);
            report.put("managed_actual_class", managed.getClass().getName());
            require(SaodgApi.isManaged(managed) && !SaodgApi.countsForLegacyKills(managed), "Actual object registration and frozen policy must control the victim");
            int before = actor.player().getStats().getValue(Stats.ENTITY_KILLED.get(EntityType.ZOMBIE)); int scoreBefore = actor.player().getScore();
            actor.player().killedEntity((net.minecraft.server.level.ServerLevel) managed.level(), managed);
            actor.player().awardKillScore(managed, 7, actor.player().damageSources().playerAttack(actor.player()));
            require(actor.player().getStats().getValue(Stats.ENTITY_KILLED.get(EntityType.ZOMBIE)) == before && actor.player().getScore() == scoreBefore, "Frozen false policy suppresses actual vanilla entity statistic and score APIs");
            Object task = zombieTask(), team = Class.forName("dev.ftb.mods.ftbquests.quest.TeamData").getMethod("get", net.minecraft.world.entity.player.Player.class).invoke(null, actor.player());
            var taskType = Class.forName("dev.ftb.mods.ftbquests.quest.task.Task"); var teamType = Class.forName("dev.ftb.mods.ftbquests.quest.TeamData");
            long progress = ((Number) teamType.getMethod("getProgress", taskType).invoke(team, task)).longValue(); require(progress == 0, "Fresh actor task must have no prior progress");
            task.getClass().getMethod("kill", teamType, net.minecraft.world.entity.LivingEntity.class).invoke(task, team, managed);
            require(((Number) teamType.getMethod("getProgress", taskType).invoke(team, task)).longValue() == 0, "Actual FTB KillTask injection must suppress the managed victim");
            record.legacyKillObjectives = true;
            actor.player().killedEntity((net.minecraft.server.level.ServerLevel) managed.level(), managed);
            actor.player().awardKillScore(managed, 7, actor.player().damageSources().playerAttack(actor.player()));
            task.getClass().getMethod("kill", teamType, net.minecraft.world.entity.LivingEntity.class).invoke(task, team, managed);
            require(actor.player().getStats().getValue(Stats.ENTITY_KILLED.get(EntityType.ZOMBIE)) == before + 1 && actor.player().getScore() == scoreBefore + 7
                    && ((Number) teamType.getMethod("getProgress", taskType).invoke(team, task)).longValue() == 1, "Frozen true policy retains the actual original vanilla and FTB APIs");
            report.put("native_stat_and_score_false_then_true", true); report.put("native_ftb_task_false_then_true", true);
            report.put("ftb_task_id", String.format("%016X", ((Number) Class.forName("dev.ftb.mods.ftbquests.quest.QuestObjectBase").getMethod("getId").invoke(task)).longValue()));
            record.legacyKillObjectives = false; managed.setHealth(0);
            require(!MinecraftForge.EVENT_BUS.post(new LivingDeathEvent(managed, actor.player().damageSources().playerAttack(actor.player()))), "Managed notification must remain an uncanceled event");
        } finally { entities.remove(managed.getUUID(), record.id); record.managed.remove(managed.getUUID()); runs.remove(record.id, run); }
    }
    private static Object zombieTask() throws Exception {
        var base = Class.forName("dev.ftb.mods.ftbquests.quest.BaseQuestFile"); Object file = Class.forName("dev.ftb.mods.ftbquests.quest.ServerQuestFile").getField("INSTANCE").get(null);
        Object task = base.getMethod("getTask", long.class).invoke(file, Long.parseUnsignedLong("5A0D6F1E00000003", 16));
        require(task != null && task.getClass().getName().equals("dev.ftb.mods.ftbquests.quest.task.KillTask"), "Private non-paying native KillTask fixture must be loaded");
        var tag = new CompoundTag(); task.getClass().getMethod("writeData", CompoundTag.class).invoke(task, tag);
        require(tag.getString("entity").equals("minecraft:zombie") && ((Number) task.getClass().getMethod("getMaxProgress").invoke(task)).longValue() == 100, "Private task target must match its audited definition");
        return task;
    }
    private static Zombie zombie(net.minecraft.server.level.ServerLevel level, double x, double y, double z) {
        Zombie entity = Objects.requireNonNull(EntityType.ZOMBIE.create(level)); entity.setNoAi(true); entity.setNoGravity(true); entity.setPos(x, y, z);
        require(level.addFreshEntity(entity), "Private zombie insertion rejected"); return entity;
    }
    private static CompoundTag kube(Object entity) throws Exception { return (CompoundTag) entity.getClass().getMethod("kjs$getPersistentData").invoke(entity); }
    private int balance() throws Exception { return kube(actor.player()).getCompound("PlayerPersisted").getInt("sao_kol_balance"); }
    @SuppressWarnings("unchecked") private static <T> Map<UUID, T> map(Object service, String name) throws Exception {
        var field = InstanceService.class.getDeclaredField(name); field.setAccessible(true); return (Map<UUID, T>) field.get(service);
    }
    private void finish(MinecraftServer server, Throwable failure) {
        done = true; var log = LoggerFactory.getLogger("SAODG-Pack-Legacy-Kill-Acceptance");
        report.put("passed", failure == null); if (failure != null) { report.put("error", failure.toString()); log.error("SAODG_LEGACY_KILL_PROBE_FAILED", failure); }
        if (managed != null) { managed.discard(); } if (wild != null) { wild.discard(); }
        if (addedChunkTicket && chunkWorld != null) { chunkWorld.setChunkForced(3, 3, false); }
        if (actor != null) {
            try { if (server.getPlayerList().getPlayer(actor.player().getUUID()) == actor.player()) { server.getPlayerList().remove(actor.player()); } }
            catch (Throwable error) { report.put("passed", false); report.put("cleanup_error", error.toString()); log.error("Private legacy actor removal failed", error); }
            finally { actor.channel().finishAndReleaseAll(); }
        }
        try { var file = Path.of("legacy-kill-probe-" + UUID.randomUUID() + ".json"); Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(report), java.nio.file.StandardOpenOption.CREATE_NEW); log.info("SAODG_LEGACY_KILL_PROBE_RESULT {} {}", file, report); }
        catch (Exception error) { log.error("Private legacy report could not be saved", error); }
    }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
