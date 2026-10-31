package cn.saodg.application;

import cn.saodg.domain.exploration.SecretProgress;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.content.DungeonContent;
import cn.saodg.platform.forge.InstanceServiceDimension;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;

/** Physical exploration only. No client-supplied answer/position, item grant, teleport or standalone reading credit. */
public final class SecretService {
    private record Key(UUID run, int room, int index) {}
    private final MinecraftServer server;
    private final InstanceService instances;
    private final EncounterService encounters;
    private final Map<Key, SecretProgress> progress = new HashMap<>();
    public SecretService(MinecraftServer server, InstanceService instances, EncounterService encounters) { this.server = server; this.instances = instances; this.encounters = encounters; }
    public void closed(UUID run) { progress.keySet().removeIf(key -> key.run().equals(run)); }
    private boolean allowed(InstanceService.RuntimeRun run, Layout.PlacedRoom room, ServerPlayer player) {
        return server.isSameThread() && instances.healthy() && player.server == server && server.getPlayerList().getPlayer(player.getUUID()) == player
                && run != null && instances.run(run.record.id) == run && room != null && run.record.phase.isCombatTimed() && run.record.phase != RunPhase.BOSS_ACTIVE
                && player.isAlive() && !player.isSpectator() && !player.hasDisconnected() && player.level().dimension().equals(InstanceServiceDimension.KEY)
                && run.record.members.contains(player.getUUID()) && !run.record.eliminated.contains(player.getUUID()) && instances.canAct(player.getUUID())
                && run.record.id.equals(instances.ownerOf(player)) && run.record.discovered.contains(room.index()) && encounters.legalPosition(run, player)
                && encounters.roomAt(run, player.blockPosition()) != null && encounters.roomAt(run, player.blockPosition()).equals(room);
    }
    private SecretProgress state(InstanceService.RuntimeRun run, int room, DungeonContent.SecretScene scene) {
        return progress.computeIfAbsent(new Key(run.record.id, room, scene.index()), ignored -> new SecretProgress(scene.kind(), new HashSet<>(run.record.members)));
    }
    private static String id(int room, int index) { return room + ":" + index; }
    public int found(InstanceService.RuntimeRun run, int room, int total) {
        int count = 0; for (int index = 0; index < total; index++) { if (run.record.secrets.contains(id(room, index))) { count++; } } return count;
    }
    public boolean interact(InstanceService.RuntimeRun run, Layout.PlacedRoom placed, DungeonContent.Room definition, ServerPlayer player, BlockPos position) throws IOException {
        if (!allowed(run, placed, player) || run.snapshot.rooms().get(placed.definitionId()) != definition || !encounters.roomInteraction().reachable(player, position)) { return false; }
        var actual = encounters.roomAt(run, position); if (actual == null || actual.index() != placed.index()) { return false; }
        for (var scene : definition.secretScenes()) {
            if (!position.equals(StructurePlacer.world(run.record.slot, placed, definition, scene.clue()))) { continue; }
            if (run.record.secrets.contains(id(placed.index(), scene.index()))) { player.sendSystemMessage(Component.translatable("saodg.secret.already")); return true; }
            if (!player.level().getBlockState(position).is(Blocks.GILDED_BLACKSTONE)) { player.sendSystemMessage(Component.translatable("saodg.secret.changed")); return true; }
            boolean advanced = state(run, placed.index(), scene).read(player.getUUID());
            player.sendSystemMessage(Component.translatable(scene.text()));
            player.sendSystemMessage(Component.translatable(scene.kind() == SecretProgress.Kind.INSCRIPTION ? advanced ? "saodg.secret.read_shared" : "saodg.secret.read_known" : "saodg.secret.read_hint"));
            return true;
        }
        for (int index = 0; index < definition.secrets().size(); index++) {
            if (!position.equals(StructurePlacer.world(run.record.slot, placed, definition, definition.secrets().get(index)))) { continue; }
            if (run.record.secrets.contains(id(placed.index(), index))) { player.sendSystemMessage(Component.translatable("saodg.secret.already")); return true; }
            int selected = index; var scene = definition.secretScenes().stream().filter(candidate -> candidate.index() == selected).findFirst().orElse(null);
            java.util.Set<UUID> contributors;
            if (scene != null) {
                if (!player.level().getBlockState(position).is(Blocks.LODESTONE)) { player.sendSystemMessage(Component.translatable("saodg.secret.changed")); return true; }
                var state = state(run, placed.index(), scene); var outcome = state.claim(player.getUUID());
                if (outcome != SecretProgress.Result.FOUND) {
                    player.sendSystemMessage(Component.translatable(outcome == SecretProgress.Result.NEED_CLUE ? "saodg.secret.need_clue" : "saodg.secret.already")); return true;
                }
                contributors = state.contributors();
            } else { contributors = java.util.Set.of(player.getUUID()); }
            if (run.record.secrets.add(id(placed.index(), index))) {
                for (UUID member : contributors) { run.record.recordAction(member, "secret:" + placed.index() + ":" + index); }
                instances.checkpoint(); // Seal the shared fact before presentation. No physical loot or extra currency.
                cn.saodg.platform.forge.DungeonSounds.party(server, run, cn.saodg.platform.forge.DungeonSounds.Cue.SECRET_FOUND);
                if (scene != null && player.level().getBlockState(position).is(Blocks.LODESTONE)) { player.serverLevel().setBlock(position, Blocks.CHISELED_STONE_BRICKS.defaultBlockState(), 2); }
                for (UUID member : run.record.members) {
                    var viewer = server.getPlayerList().getPlayer(member);
                    if (viewer != null) { viewer.sendSystemMessage(Component.translatable("saodg.secret.found", player.getDisplayName(), run.record.secrets.size())); }
                }
            }
            return true;
        }
        return false;
    }
    /** Only a block the sender is already looking at; never a list of hidden targets, clues or coordinates. */
    public CompoundTag focus(InstanceService.RuntimeRun run, Layout.PlacedRoom placed, DungeonContent.Room definition, ServerPlayer player, BlockPos position) {
        var tag = new CompoundTag(); if (!allowed(run, placed, player) || run.snapshot.rooms().get(placed.definitionId()) != definition) { return tag; }
        for (var scene : definition.secretScenes()) {
            if (position.equals(StructurePlacer.world(run.record.slot, placed, definition, scene.clue()))) { tag.putString("label", "saodg.focus.secret_clue"); return tag; }
        }
        for (int index = 0; index < definition.secrets().size(); index++) {
            if (!position.equals(StructurePlacer.world(run.record.slot, placed, definition, definition.secrets().get(index)))) { continue; }
            int selected = index; var scene = definition.secretScenes().stream().filter(candidate -> candidate.index() == selected).findFirst().orElse(null);
            tag.putString("label", run.record.secrets.contains(id(placed.index(), index)) ? "saodg.focus.secret_found"
                    : scene != null && !state(run, placed.index(), scene).ready() ? "saodg.focus.secret_locked" : "saodg.focus.secret_cache"); return tag;
        }
        return tag;
    }
}
