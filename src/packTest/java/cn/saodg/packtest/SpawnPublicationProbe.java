package cn.saodg.packtest;

import cn.saodg.application.EnemyCombatService;
import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.encounter.EnemyBehavior;
import cn.saodg.domain.layout.LayoutGenerator;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.persistence.RunRecord;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.SaodgRegistries;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import com.google.gson.GsonBuilder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Exact native insertion/register ordering, with no admission, players or generated structures. */
final class SpawnPublicationProbe {
    private int ticks, phase, wait;
    private boolean done, addedTicket;
    private ServerLevel world;
    // Refer to inherited Minecraft methods through a mapped vanilla owner in the separate fixture JAR.
    private net.minecraft.world.entity.monster.Zombie entity;
    private InstanceService.RuntimeRun run;
    private EnemyCombatService combat;
    private final Map<String, Object> report = new LinkedHashMap<>();
    private final EnemyBehavior behavior = new EnemyBehavior(EnemyBehavior.Role.VANGUARD, 20, 20, 5, 3, 1, 45, 1, .2, true);
    SpawnPublicationProbe() { MinecraftForge.EVENT_BUS.addListener(this::tick); }
    private void tick(TickEvent.ServerTickEvent event) {
        boolean cleanup = Boolean.getBoolean("saodg.packSpawnPublicationCleanup");
        if (done || event.phase != TickEvent.Phase.END || !Boolean.getBoolean("saodg.packSpawnPublicationAcceptance") && !cleanup) { return; }
        if (++ticks < 40) { return; }
        try {
            var server = event.getServer(); var service = InstanceService.require(server);
            if (cleanup) {
                require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private directory mismatch");
                require(server.getPlayerList().getPlayerCount() == 0 && service.runs().isEmpty(), "Private cleanup requires no real players or runs");
                world = Objects.requireNonNull(server.getLevel(InstanceServiceDimension.KEY));
                report.put("scope", "private_owned_forced_chunk_cleanup");
                report.put("chunk_3_3_forced_before", world.getForcedChunks().contains(ChunkPos.asLong(3, 3)));
                world.setChunkForced(3, 3, false);
                require(!world.getForcedChunks().contains(ChunkPos.asLong(3, 3)), "Owned test chunk must no longer be force loaded");
                report.put("chunk_3_3_forced_after", false); finish(server, null); return;
            }
            if (phase == 0) {
                require(Path.of("").toAbsolutePath().getFileName().toString().equals("pack-acceptance-20261028-081137-fd148a65"), "Private directory mismatch");
                require(server.getPlayerList().getPlayerCount() == 0 && service.runs().isEmpty(), "Private probe requires no real players or runs");
                world = Objects.requireNonNull(server.getLevel(InstanceServiceDimension.KEY));
                addedTicket = !world.getForcedChunks().contains(ChunkPos.asLong(3, 3)); if (addedTicket) { world.setChunkForced(3, 3, true); }
                world.getChunk(3, 3); phase = 1; return;
            }
            if (phase == 1) {
                if (++wait < 5) { return; } wait = 0;
                var content = Saodg.CONTENT.snapshot(); var definition = content.dungeons().get("saodg:ruins_01");
                var layout = new LayoutGenerator().generate(12345, content.hash(), definition.sequences().get("trial"), content.pool(definition));
                var record = new RunRecord(UUID.randomUUID(), 0, List.of(UUID.randomUUID()), layout, content, definition, "trial"); record.phase = RunPhase.EXPLORING;
                run = new InstanceService.RuntimeRun(record, null, null); combat = new EnemyCombatService(server, service, service.encounters());
                entity = Objects.requireNonNull(SaodgRegistries.ENEMY.get().create(world)); entity.setPos(50, 70, 50); entity.setNoGravity(true); entity.setNoAi(false);
                registered(service, () -> {
                    require(world.addFreshEntity(entity), "Native tactical enemy insertion must succeed");
                    report.put("immediate_lookup_same_object", world.getEntity(entity.getUUID()) == entity);
                    report.put("added_to_world", entity.isAddedToWorld());
                    try { combat.register(run, 0, (DungeonEnemy) entity, behavior); report.put("immediate_strict_register", "ACCEPTED"); }
                    catch (java.io.IOException expected) { report.put("immediate_strict_register", "REJECTED"); report.put("immediate_error", expected.getMessage()); }
                    combat.close(run.record.id);
                }); phase = 2; return;
            }
            if (world.getEntity(entity.getUUID()) != entity) { require(++wait < 20, "Native tactical enemy was not published within twenty ticks"); return; }
            report.put("next_tick_lookup_same_object", true); report.put("additional_wait_ticks", wait);
            registered(service, () -> { combat.register(run, 0, (DungeonEnemy) entity, behavior); require(((DungeonEnemy) entity).combatRole() == EnemyBehavior.Role.VANGUARD.ordinal(), "Published physical entity activates the native tactical role"); combat.close(run.record.id); });
            report.put("published_strict_register", "ACCEPTED"); report.put("entity", entity.getUUID().toString());
            report.put("scope", "native_insert_and_strict_controller_registration_only");
            finish(server, null);
        } catch (Throwable error) { finish(event.getServer(), error); }
    }
    private void registered(InstanceService service, Checked action) throws Exception {
        Map<UUID, InstanceService.RuntimeRun> runs = map(service, "runs"); Map<UUID, UUID> index = map(service, "entityRuns");
        require(runs.isEmpty(), "Synthetic registration may not overlap a real instance"); runs.put(run.record.id, run);
        try {
            var encounter = UUID.randomUUID();
            service.registerEnemy(run, new RunRecord.ManagedEntity(entity.getUUID(), encounter, 0, "saodg:ruins_enemy", false));
            var marker = new net.minecraft.nbt.CompoundTag(); marker.putInt("schema", 1); marker.putUUID("run_id", run.record.id); marker.putUUID("encounter_id", encounter);
            marker.putInt("room_id", 0); marker.putString("role", "required_enemy"); marker.putString("reward_policy", "managed_completion"); marker.putBoolean("starred", true);
            entity.getPersistentData().put("saodg", marker); action.run();
        } finally { index.remove(entity.getUUID(), run.record.id); run.record.managed.remove(entity.getUUID()); runs.remove(run.record.id, run); }
    }
    private void finish(MinecraftServer server, Throwable error) {
        done = true; var log = LoggerFactory.getLogger("SAODG-Pack-Spawn-Acceptance");
        report.put("passed", error == null); if (error != null) { report.put("error", error.toString()); log.error("SAODG_SPAWN_PROBE_FAILED", error); }
        try { if (combat != null) { combat.stop(); } if (entity != null) { entity.discard(); } if (addedTicket && world != null) { world.setChunkForced(3, 3, false); } }
        catch (Throwable cleanup) { report.put("passed", false); report.put("cleanup_error", cleanup.toString()); log.error("Private publication cleanup failed", cleanup); }
        try { var path = Path.of("spawn-publication-probe-" + UUID.randomUUID() + ".json"); Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(report), java.nio.file.StandardOpenOption.CREATE_NEW); log.info("SAODG_SPAWN_PROBE_RESULT {} {}", path, report); }
        catch (Exception failure) { log.error("Private spawn report could not be saved", failure); }
    }
    @FunctionalInterface private interface Checked { void run() throws Exception; }
    @SuppressWarnings("unchecked") private static <T> Map<UUID, T> map(InstanceService service, String name) throws Exception { var field = InstanceService.class.getDeclaredField(name); field.setAccessible(true); return (Map<UUID, T>) field.get(service); }
    private static void require(boolean value, String message) { if (!value) { throw new IllegalStateException(message); } }
}
