package cn.saodg.application;

import cn.saodg.domain.exploration.SecretProgress;
import cn.saodg.domain.layout.Layout;
import cn.saodg.domain.run.RunPhase;
import cn.saodg.infrastructure.content.DungeonContent;
import cn.saodg.platform.forge.StructurePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

import java.io.IOException;
import java.util.HashSet;
import java.util.UUID;

/** Physical exploration only. No client-supplied answer/position, item grant, teleport or standalone reading credit. */
public final class SecretService {
    private static final String CHEST_OWNER = "saodg_secret_run";
    private final MinecraftServer server;
    private final InstanceService instances;
    private final EncounterService encounters;
    public SecretService(MinecraftServer server, InstanceService instances, EncounterService encounters) { this.server = server; this.instances = instances; this.encounters = encounters; }
    public void closed(UUID run) {
        var roomGuides = guides.remove(run); if (roomGuides != null) { roomGuides.values().forEach(net.minecraft.world.entity.Entity::discard); }
        var clueMarkers = clues.remove(run); if (clueMarkers != null) { clueMarkers.values().forEach(net.minecraft.world.entity.Entity::discard); }
        var markers = props.remove(run); if (markers != null) { markers.values().forEach(net.minecraft.world.entity.Entity::discard); }
    }
    /** A narrow cleanup capability; never adopt unmarked, relocated or filled containers. */
    public boolean ownsLootChest(InstanceService.RuntimeRun run, net.minecraft.world.level.block.entity.BlockEntity blockEntity) {
        if (!server.isSameThread()) { throw new IllegalStateException("secret ownership must be checked on the server thread"); }
        if (!(blockEntity instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest)
                || chest.getLevel() != instances.level(run)
                || !chest.getPersistentData().hasUUID(CHEST_OWNER)
                || !run.record.id.equals(chest.getPersistentData().getUUID(CHEST_OWNER))
                || chest.saveWithoutMetadata().contains("LootTable")) { return false; }
        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
            var stack = chest.getItem(slot);
            if (!stack.isEmpty() && !cn.saodg.platform.forge.SecretLootPolicy.owned(stack, run.record.id)) { return false; }
        }
        if (run.layout == null) {
            // Restart recovery has the frozen footprint and a run-owned world, even if the catalog changed.
            return run.record.dimensionNumber > 0 && instances.inside(run, chest.getBlockPos());
        }
        return run.layout.rooms().stream().anyMatch(placed -> run.snapshot.rooms().get(placed.definitionId()).secrets().stream()
                .anyMatch(local -> chest.getBlockPos().equals(StructurePlacer.world(run.record.slot, placed, run.snapshot.rooms().get(placed.definitionId()), local))));
    }
    private boolean allowed(InstanceService.RuntimeRun run, Layout.PlacedRoom room, ServerPlayer player) {
        return server.isSameThread() && instances.healthy() && player.server == server && server.getPlayerList().getPlayer(player.getUUID()) == player
                && run != null && instances.run(run.record.id) == run && room != null && run.record.phase.isCombatTimed() && run.record.phase != RunPhase.BOSS_ACTIVE
                && player.isAlive() && !player.isSpectator() && !player.hasDisconnected() && instances.inWorld(run, player)
                && run.record.members.contains(player.getUUID()) && !run.record.eliminated.contains(player.getUUID()) && instances.canAct(player.getUUID())
                && run.record.id.equals(instances.ownerOf(player)) && run.record.discovered.contains(room.index()) && encounters.legalPosition(run, player)
                && encounters.roomAt(run, player.blockPosition()) != null && encounters.roomAt(run, player.blockPosition()).equals(room);
    }
    private SecretProgress state(InstanceService.RuntimeRun run, int room, DungeonContent.SecretScene scene) {
        var state = new SecretProgress(scene.kind(), new HashSet<>(run.record.members));
        state.read(run.record.secretReaders.get(id(room, scene.index())));
        return state;
    }
    private static String id(int room, int index) { return room + ":" + index; }
    public int found(InstanceService.RuntimeRun run, int room, int total) {
        int count = 0; for (int index = 0; index < total; index++) { if (run.record.secrets.contains(id(room, index))) { count++; } } return count;
    }
    private final java.util.Map<UUID, java.util.Map<String, cn.saodg.platform.forge.entity.DungeonMarker>> props = new java.util.HashMap<>();
    private final java.util.Map<UUID, java.util.Map<Integer, cn.saodg.platform.forge.entity.DungeonMarker>> guides = new java.util.HashMap<>();
    private final java.util.Map<UUID, java.util.Map<String, cn.saodg.platform.forge.entity.DungeonMarker>> clues = new java.util.HashMap<>();
    public void tick(InstanceService.RuntimeRun run) {
        if (server.getTickCount() % 20 != 0 || run.layout == null) { return; }
        var level = instances.level(run);
        if (level == null) { return; }
        var active = guides.computeIfAbsent(run.record.id, ignored -> new java.util.HashMap<>());
        for (int room : run.record.discovered) {
            var placed = run.layout.rooms().stream().filter(candidate -> candidate.index() == room).findFirst().orElse(null);
            if (placed == null) { continue; }
            var definition = run.snapshot.rooms().get(placed.definitionId());
            for (int index = 0; index < definition.secrets().size(); index++) {
                var target = StructurePlacer.world(run.record.slot, placed, definition, definition.secrets().get(index));
                boolean found = run.record.secrets.contains(id(room, index));
                if (level.getBlockState(target).is(Blocks.LODESTONE)) {
                    level.setBlock(target, Blocks.CHEST.defaultBlockState(), 2);
                    if (level.getBlockEntity(target) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest) {
                        chest.getPersistentData().putUUID(CHEST_OWNER, run.record.id);
                        chest.setChanged();
                    }
                }
                prop(run, placed, target, "secret:" + index, found ? "saodg.marker.opened" : "saodg.marker.treasure");
            }
            for (int index = 0; index < definition.controls().size(); index++) {
                prop(run, placed, StructurePlacer.world(run.record.slot, placed, definition, definition.controls().get(index)), "control:" + index, "saodg.marker.control");
            }
            if (definition.puzzleScene() != null) {
                prop(run, placed, StructurePlacer.world(run.record.slot, placed, definition, definition.puzzleScene().clue()), "puzzle", "saodg.marker.puzzle");
                prop(run, placed, StructurePlacer.world(run.record.slot, placed, definition, definition.puzzleScene().reset()), "reset", "saodg.marker.reset");
            }
            for (var scene : definition.secretScenes()) {
                var target = StructurePlacer.world(run.record.slot, placed, definition, scene.clue());
                clue(run, placed, target, scene);
            }
            if (!cn.saodg.domain.exploration.RoomGuidance.hasRoomGuide(placed.kind())) {
                var stale = active.remove(room);
                if (stale != null) { stale.discard(); }
                discardGuides(level, run, room, StructurePlacer.world(run.record.slot, placed, definition, definition.arrival()));
                continue;
            }
            var at = guidePosition(run, placed, definition);
            var guide = active.get(room);
            if (guide == null || guide.isRemoved()) {
                discardGuides(level, run, room, at, StructurePlacer.world(run.record.slot, placed, definition, definition.arrival()));
                guide = cn.saodg.platform.forge.SaodgRegistries.MARKER.get().create(level);
                guide.setPos(at.getX() + .5, at.getY() + .3, at.getZ() + .5);
                guide.appearance("saodg.room.guide");
                guide.setCustomName(Component.translatable("saodg.room.guide")); guide.setCustomNameVisible(true);
                guide.addTag("saodg_secret_guide");
                guide.getPersistentData().putUUID("run", run.record.id); guide.getPersistentData().putInt("room", room);
                level.addFreshEntity(guide); active.put(room, guide);
            }
            guide.setPos(at.getX() + .5, at.getY() + .3, at.getZ() + .5);
            guide.setYRot((server.getTickCount() * 3) % 360);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.ENCHANT, guide.getX(), guide.getY() + 1, guide.getZ(), 6, 0.3, 0.2, 0.3, 0.02);
        }
    }
    private static net.minecraft.core.BlockPos guidePosition(InstanceService.RuntimeRun run, Layout.PlacedRoom placed,
                                                             DungeonContent.Room definition) {
        var local = placed.kind() == Layout.Kind.ENTRANCE
                ? cn.saodg.domain.exploration.RoomGuidance.entranceDoor(run.layout) : definition.arrival();
        return StructurePlacer.world(run.record.slot, placed, definition, local);
    }
    private static void discardGuides(net.minecraft.server.level.ServerLevel level, InstanceService.RuntimeRun run, int room,
                                      net.minecraft.core.BlockPos... positions) {
        for (var position : positions) {
            for (var old : level.getEntitiesOfClass(cn.saodg.platform.forge.entity.DungeonMarker.class,
                    new net.minecraft.world.phys.AABB(position).inflate(3), entity -> entity.getTags().contains("saodg_secret_guide")
                            && entity.getPersistentData().hasUUID("run") && run.record.id.equals(entity.getPersistentData().getUUID("run"))
                            && entity.getPersistentData().getInt("room") == room)) {
                old.discard();
            }
        }
    }
    private void clue(InstanceService.RuntimeRun run, Layout.PlacedRoom placed, BlockPos at, DungeonContent.SecretScene scene) {
        var level = instances.level(run);
        if (level == null) { return; }
        var markers = clues.computeIfAbsent(run.record.id, ignored -> new java.util.HashMap<>());
        String identity = id(placed.index(), scene.index());
        var entity = markers.get(identity);
        if (run.record.secrets.contains(identity)) {
            if (entity != null) { entity.discard(); markers.remove(identity); }
            return;
        }
        if (entity == null || entity.isRemoved()) {
            for (var old : level.getEntitiesOfClass(cn.saodg.platform.forge.entity.DungeonMarker.class,
                    new net.minecraft.world.phys.AABB(at).inflate(2), candidate -> candidate.getTags().contains("saodg_secret_clue")
                            && candidate.getPersistentData().hasUUID("run") && run.record.id.equals(candidate.getPersistentData().getUUID("run"))
                            && identity.equals(candidate.getPersistentData().getString("clue")))) {
                old.discard();
            }
            entity = cn.saodg.platform.forge.SaodgRegistries.MARKER.get().create(level);
            entity.setPos(at.getX() + .5, at.getY() + .8, at.getZ() + .5);
            entity.appearance("saodg.marker.clue");
            entity.setCustomName(Component.translatable("saodg.marker.clue")); entity.setCustomNameVisible(true);
            entity.addTag("saodg_secret_clue");
            entity.getPersistentData().putUUID("run", run.record.id);
            entity.getPersistentData().putInt("room", placed.index());
            entity.getPersistentData().putInt("scene", scene.index());
            entity.getPersistentData().putString("clue", identity);
            level.addFreshEntity(entity); markers.put(identity, entity);
        }
        if (level.getBlockState(at).is(Blocks.GILDED_BLACKSTONE)) { level.setBlock(at, Blocks.AIR.defaultBlockState(), 2); }
        entity.setPos(at.getX() + .5, at.getY() + .8, at.getZ() + .5);
        entity.setYRot((server.getTickCount() * 4) % 360);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.ENCHANT, entity.getX(), entity.getY() + .8, entity.getZ(),
                4, .25, .2, .25, .02);
    }
    private void prop(InstanceService.RuntimeRun run, Layout.PlacedRoom placed, BlockPos at, String key,
                      String label) {
        var level = instances.level(run);
        var markers = props.computeIfAbsent(run.record.id, ignored -> new java.util.HashMap<>());
        String identity = placed.index() + ":" + key;
        var entity = markers.get(identity);
        if (entity == null || entity.isRemoved()) {
            for (var old : level.getEntitiesOfClass(cn.saodg.platform.forge.entity.DungeonMarker.class, new net.minecraft.world.phys.AABB(at).inflate(2), e -> e.getTags().contains("saodg_room_prop") && identity.equals(e.getPersistentData().getString("identity")))) { old.discard(); }
            entity = cn.saodg.platform.forge.SaodgRegistries.MARKER.get().create(level);
            entity.setPos(at.getX() + .5, at.getY() + .8, at.getZ() + .5);
            entity.addTag("saodg_room_prop"); entity.getPersistentData().putUUID("run", run.record.id);
            entity.getPersistentData().putInt("room", placed.index()); entity.getPersistentData().putLong("target", at.asLong());
            entity.getPersistentData().putString("identity", identity); level.addFreshEntity(entity); markers.put(identity, entity);
        }
        entity.appearance(label);
        entity.setCustomName(Component.translatable(label)); entity.setCustomNameVisible(true);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD, at.getX() + .5, at.getY() + 1.5, at.getZ() + .5, 2, .15, .2, .15, 0);
    }
    public boolean prop(ServerPlayer player, net.minecraft.world.entity.Entity entity) throws IOException {
        var run = instances.runForPlayer(player.getUUID());
        var placed = run == null ? null : encounters.roomAt(run, player.blockPosition());
        if (!allowed(run, placed, player) || !entity.getTags().contains("saodg_room_prop")
                || !entity.getPersistentData().hasUUID("run") || !run.record.id.equals(entity.getPersistentData().getUUID("run"))
                || placed.index() != entity.getPersistentData().getInt("room") || player.distanceToSqr(entity) > 36) { return false; }
        return encounters.interact(player, BlockPos.of(entity.getPersistentData().getLong("target")));
    }
    private void openChest(ServerPlayer player, BlockPos position) throws IOException {
        var run = instances.runForPlayer(player.getUUID());
        if (run != null && player.serverLevel().getBlockEntity(position) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest) {
            long receipt = position.asLong();
            if (!run.record.openedLootChests.contains(receipt)) {
                run.record.openedLootChests.add(receipt);
                try { instances.checkpoint(); } catch (IOException error) { run.record.openedLootChests.remove(receipt); throw error; }
                chest.setLootTable(new net.minecraft.resources.ResourceLocation("saodg", "chests/secret"), run.record.id.getLeastSignificantBits() ^ position.asLong());
                chest.unpackLootTable(player);
                for (int slot = 0; slot < chest.getContainerSize(); slot++) { cn.saodg.platform.forge.SecretLootPolicy.markGenerated(chest.getItem(slot), run.record.id); }
                chest.setChanged();
            }
            var placed = encounters.roomAt(run, position);
            player.openMenu(new net.minecraft.world.SimpleMenuProvider((id, inventory, actor) ->
                    new cn.saodg.platform.forge.SecretLootMenu(id, inventory, chest, run.record.id,
                            viewer -> viewer instanceof ServerPlayer member && allowed(run, placed, member)),
                    Component.translatable("saodg.secret.loot_take_only")));

        }
    }
    public boolean guide(ServerPlayer player, net.minecraft.world.entity.Entity entity) throws IOException {
        var run = instances.runForPlayer(player.getUUID());
        var placed = run == null ? null : encounters.roomAt(run, player.blockPosition());
        if (!allowed(run, placed, player) || !cn.saodg.domain.exploration.RoomGuidance.hasRoomGuide(placed.kind())
                || !entity.getTags().contains("saodg_secret_guide")
                || !entity.getPersistentData().hasUUID("run") || !run.record.id.equals(entity.getPersistentData().getUUID("run"))
                || placed.index() != entity.getPersistentData().getInt("room") || player.distanceToSqr(entity) > 25 || !player.hasLineOfSight(entity)) { return false; }
        var definition = run.snapshot.rooms().get(placed.definitionId());
        var view = encounters.roomInteraction().view(player);
        player.sendSystemMessage(Component.translatable("saodg.room.guide.header", placed.index() + 1,
                Component.translatable("saodg.room.kind." + placed.kind().name().toLowerCase(java.util.Locale.ROOT))));
        player.sendSystemMessage(Component.translatable(cn.saodg.domain.exploration.RoomGuidance.next(placed.kind(),
                run.record.completed.contains(placed.index()), view.getBoolean("event_pending") && view.getBoolean("event_required"),
                run.record.phase == RunPhase.BOSS_READY, definition.puzzle().equals("math"))));
        if (view.contains("wave")) {
            player.sendSystemMessage(Component.translatable("saodg.room.guide.wave", view.getInt("wave"), view.getInt("waves"), view.getInt("remaining")));
        }
        if (placed.kind() == Layout.Kind.PUZZLE && !definition.puzzle().isEmpty()) {
            player.sendSystemMessage(Component.translatable("saodg.room.guide.puzzle_type", Component.translatable("saodg.puzzle.type." + definition.puzzle())));
        }
        player.sendSystemMessage(Component.translatable("saodg.room.guide.legend"));
        return true;
    }
    /** One authored clue cube: it lists the shared mechanism once, then the clue and how to recall it. */
    public boolean clue(ServerPlayer player, net.minecraft.world.entity.Entity entity) throws IOException {
        var run = instances.runForPlayer(player.getUUID());
        var placed = run == null ? null : encounters.roomAt(run, player.blockPosition());
        if (!allowed(run, placed, player) || !entity.getTags().contains("saodg_secret_clue")
                || !entity.getPersistentData().hasUUID("run") || !run.record.id.equals(entity.getPersistentData().getUUID("run"))
                || placed.index() != entity.getPersistentData().getInt("room") || player.distanceToSqr(entity) > 25
                || !player.hasLineOfSight(entity)) { return false; }
        int sceneIndex = entity.getPersistentData().getInt("scene");
        var definition = run.snapshot.rooms().get(placed.definitionId());
        var scene = definition.secretScenes().stream().filter(candidate -> candidate.index() == sceneIndex).findFirst().orElse(null);
        if (scene == null) { return false; }
        String key = id(placed.index(), scene.index());
        if (run.record.secrets.contains(key)) { player.sendSystemMessage(Component.translatable("saodg.secret.already")); return true; }
        if (!run.record.secretReaders.containsKey(key)) {
            run.record.secretReaders.put(key, player.getUUID());
            try { instances.checkpoint(); } catch (IOException error) { run.record.secretReaders.remove(key); throw error; }
        }
        player.sendSystemMessage(Component.translatable("saodg.secret.clue_header", placed.index() + 1));
        player.sendSystemMessage(Component.translatable(scene.text()));
        player.sendSystemMessage(Component.translatable("saodg.secret.read_hint"));
        player.sendSystemMessage(Component.translatable("saodg.secret.mechanics"));
        player.sendSystemMessage(Component.translatable("saodg.secret.recall_tip"));
        return true;
    }
    public boolean interact(InstanceService.RuntimeRun run, Layout.PlacedRoom placed, DungeonContent.Room definition, ServerPlayer player, BlockPos position) throws IOException {
        if (!allowed(run, placed, player) || run.snapshot.rooms().get(placed.definitionId()) != definition || !encounters.roomInteraction().reachable(player, position)) { return false; }
        var actual = encounters.roomAt(run, position); if (actual == null || actual.index() != placed.index()) { return false; }
        for (var scene : definition.secretScenes()) {
            if (!position.equals(StructurePlacer.world(run.record.slot, placed, definition, scene.clue()))) { continue; }
            if (run.record.secrets.contains(id(placed.index(), scene.index()))) { player.sendSystemMessage(Component.translatable("saodg.secret.already")); return true; }
            if (!player.level().getBlockState(position).is(Blocks.GILDED_BLACKSTONE)) { player.sendSystemMessage(Component.translatable("saodg.secret.changed")); return true; }
            boolean advanced = state(run, placed.index(), scene).read(player.getUUID());
            if (advanced || scene.kind() == SecretProgress.Kind.CACHE && !run.record.secretReaders.containsKey(id(placed.index(), scene.index()))) {
                String key = id(placed.index(), scene.index());
                run.record.secretReaders.put(key, player.getUUID());
                try { instances.checkpoint(); }
                catch (IOException error) { run.record.secretReaders.remove(key); throw error; }
            }
            player.sendSystemMessage(Component.translatable(scene.text()));
            player.sendSystemMessage(Component.translatable("saodg.secret.read_hint"));
            player.sendSystemMessage(Component.translatable("saodg.secret.recall_tip"));
            return true;
        }
        for (int index = 0; index < definition.secrets().size(); index++) {
            if (!position.equals(StructurePlacer.world(run.record.slot, placed, definition, definition.secrets().get(index)))) { continue; }
            if (run.record.secrets.contains(id(placed.index(), index))) { openChest(player, position); player.sendSystemMessage(Component.translatable("saodg.secret.already")); return true; }
            int selected = index; var scene = definition.secretScenes().stream().filter(candidate -> candidate.index() == selected).findFirst().orElse(null);
            java.util.Set<UUID> contributors;
            if (scene != null) {
                if (!player.level().getBlockState(position).is(Blocks.LODESTONE) && !player.level().getBlockState(position).is(Blocks.CHEST)) { player.sendSystemMessage(Component.translatable("saodg.secret.changed")); return true; }
                var state = state(run, placed.index(), scene); var outcome = state.claim(player.getUUID());
                if (outcome != SecretProgress.Result.FOUND) {
                    player.sendSystemMessage(Component.translatable(outcome == SecretProgress.Result.NEED_CLUE ? "saodg.secret.need_clue" : "saodg.secret.already")); return true;
                }
                contributors = state.contributors();
            } else { contributors = java.util.Set.of(player.getUUID()); }
            if (run.record.secrets.add(id(placed.index(), index))) {
                for (UUID member : contributors) { run.record.recordAction(member, "secret:" + placed.index() + ":" + index); }
                instances.checkpoint(); // Seal the shared fact before presentation. No physical loot or extra currency.
                openChest(player, position);
                encounters.roomEvents().secretFound(run, placed.index(), player);
                cn.saodg.platform.forge.DungeonSounds.party(server, run, cn.saodg.platform.forge.DungeonSounds.Cue.SECRET_FOUND);
                if (scene != null && player.level().getBlockState(position).is(Blocks.LODESTONE)) { player.serverLevel().setBlock(position, Blocks.CHISELED_STONE_BRICKS.defaultBlockState(), 2); }
                instances.notifyRun(run, "saodg.secret.found", player.getDisplayName(), run.record.secrets.size());
                if (found(run, placed.index(), definition.secrets().size()) == definition.secrets().size()) {
                    instances.notifyRun(run, "saodg.secret.room_complete", placed.index() + 1, definition.secrets().size());
                }
            }
            return true;
        }
        if (player.serverLevel().getBlockEntity(position) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity) { openChest(player, position); return true; }
        return false;
    }
    /** Recall only read clues in the actor's current discovered room; no hidden coordinates. */
    public void recall(ServerPlayer player) {
        var run = instances.runForPlayer(player.getUUID());
        var placed = run == null || run.layout == null ? null : encounters.roomAt(run, player.blockPosition());
        if (!allowed(run, placed, player)) { throw new IllegalStateException("saodg.secret.recall_unavailable"); }
        var definition = run.snapshot.rooms().get(placed.definitionId());
        player.sendSystemMessage(Component.translatable("saodg.secret.recall_header", placed.index() + 1,
                found(run, placed.index(), definition.secrets().size()), definition.secrets().size()));
        int shown = 0;
        for (var scene : definition.secretScenes()) {
            if (!run.record.secretReaders.containsKey(id(placed.index(), scene.index()))) { continue; }
            player.sendSystemMessage(Component.translatable(scene.text())); shown++;
        }
        if (shown == 0) { player.sendSystemMessage(Component.translatable("saodg.secret.recall_empty")); }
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
