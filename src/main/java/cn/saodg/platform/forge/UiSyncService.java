package cn.saodg.platform.forge;

import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.reward.RewardOperation;
import cn.saodg.platform.forge.network.ClientAction;
import cn.saodg.platform.forge.network.StateUpdate;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

/** Per-player projections: only a one-step unexplored outline; puzzle answers and reward RNG stay on the server. */
public final class UiSyncService {
    private static final UUID EMPTY = new UUID(0, 0);
    private final MinecraftServer server;
    private final InstanceService instances;
    private final Map<UUID, Session> sessions = new HashMap<>();
    private static final class Session {
        UUID stream = UUID.randomUUID(); long revision; long request; long lastAction = -100;
        long acknowledged;
        boolean fullRequested;
        CompoundTag sent = new CompoundTag(); String notice = "";
    }
    public UiSyncService(MinecraftServer server, InstanceService instances) { this.server = server; this.instances = instances; }
    public void remove(UUID player) { sessions.remove(player); }
    public void tick() {
        if (server.getTickCount() % SaodgConfig.UI_SYNC_INTERVAL_TICKS.get() != 0) { return; }
        for (var player : server.getPlayerList().getPlayers()) {
            if (SaodgNetwork.remotePresent(player)) {
                var session = sessions.computeIfAbsent(player.getUUID(), ignored -> new Session());
                send(player, session.fullRequested, false); session.fullRequested = false;
            }
        }
    }
    public void open(ServerPlayer player) { send(player, true, true); }
    private final Set<UUID> guideOpen = new HashSet<>();
    public void openGuide(ServerPlayer player) {
        guideOpen.add(player.getUUID()); try { send(player, true, true); } finally { guideOpen.remove(player.getUUID()); }
    }
    public void openParty(ServerPlayer player) {
        partyOpen.add(player.getUUID()); try { send(player, true, true); } finally { partyOpen.remove(player.getUUID()); }
    }
    private final Set<UUID> partyOpen = new HashSet<>();
    public void openRewards(ServerPlayer player) {
        rewardOpen.add(player.getUUID()); try { send(player, true, true); } finally { rewardOpen.remove(player.getUUID()); }
    }
    public void openSettlement(ServerPlayer player) {
        settlementOpen.add(player.getUUID());
        try { openRewards(player); } finally { settlementOpen.remove(player.getUUID()); }
    }
    private final Set<UUID> chestOpen = new HashSet<>();
    private record ChestView(UUID run, cn.saodg.platform.forge.block.RewardChestTier tier) {}
    private final Map<UUID, ChestView> chestViews = new HashMap<>();
    public void openRewardChest(ServerPlayer player, UUID run, cn.saodg.platform.forge.block.RewardChestTier tier) {
        sessions.computeIfAbsent(player.getUUID(), ignored -> new Session()).notice = "";
        chestOpen.add(player.getUUID());
        chestViews.put(player.getUUID(), new ChestView(run, tier));
        try { openSettlement(player); } finally { chestOpen.remove(player.getUUID()); chestViews.remove(player.getUUID()); }
    }
    private final java.util.Set<UUID> rewardOpen = new java.util.HashSet<>();
    private final Set<UUID> settlementOpen = new HashSet<>();

    public void action(ServerPlayer player, ClientAction action) {
        Session session = sessions.computeIfAbsent(player.getUUID(), ignored -> new Session());
        if (action.sequence() <= session.request) { session.fullRequested = true; return; }
        session.request = action.sequence();
        // A fresh full snapshot reconciles all earlier requests. The sequence fence above
        // rejects any late mutation it overtakes; refreshing never retries that mutation.
        session.acknowledged = action.sequence();
        if (action.kind() == ClientAction.Kind.SNAPSHOT) { session.fullRequested = true; return; }
        if (server.getTickCount() - session.lastAction < 4) {
            session.notice = "saodg.ui.action_throttled"; send(player, false, false); return;
        }
        session.lastAction = server.getTickCount();
        try {
            var lobby = instances.lobbyFor(player.getUUID());
            var run = instances.runForPlayer(player.getUUID());
            UUID context = run != null ? run.record.id : lobby != null ? lobby.id() : EMPTY;
            if (action.kind() != ClientAction.Kind.SNAPSHOT && action.kind() != ClientAction.Kind.CREATE && action.kind() != ClientAction.Kind.CLAIM
                    && action.kind() != ClientAction.Kind.ACCEPT_INVITE && action.kind() != ClientAction.Kind.DECLINE_INVITE
                    && !action.context().equals(context)) { throw new IllegalStateException("saodg.ui.stale_context"); }
            session.notice = "";
            switch (action.kind()) {
                case SNAPSHOT -> { send(player, true, false); return; }
                case CREATE -> instances.createLobby(player, action.choice());
                case ACCEPT_INVITE -> instances.acceptInvitation(player, action.context());
                case DECLINE_INVITE -> instances.declineInvitation(player, action.context());
                case DIFFICULTY -> {
                    if (lobby == null || lobby.revision() != action.revision()) { throw new IllegalStateException("saodg.ui.stale_context"); }
                    instances.configure(player, action.choice());
                }
                case INVITE -> {
                    if (lobby == null || lobby.revision() != action.revision()) { throw new IllegalStateException("saodg.ui.stale_context"); }
                    ServerPlayer invited = server.getPlayerList().getPlayer(UUID.fromString(action.choice()));
                    if (invited == null) { throw new IllegalStateException("saodg.error.busy"); }
                    instances.invite(player, invited);
                }
                case REMOVE_MEMBER -> instances.removeLobbyMember(player, UUID.fromString(action.choice()), action.revision());
                case READY -> instances.confirm(player, action.revision(), action.choice().equals("accept_death_risk"));
                case UNREADY -> instances.unconfirm(player, action.revision());
                case START -> instances.startLobby(player, action.revision());
                case BOSS_READY -> instances.encounters().readyBoss(player, action.revision());
                case LEAVE -> {
                    long revision = run != null ? run.record.revision : lobby != null ? lobby.revision() : 0;
                    if (action.revision() != revision) { throw new IllegalStateException("saodg.ui.stale_context"); }
                    instances.leave(player);
                }
                case CLAIM -> session.notice = instances.rewards().claim(player, action.context(), action.choice(), action.revision()).reason();
                case ROOM_ACTION -> instances.encounters().roomInteraction().action(player, action.context(), action.revision(), action.choice());
            }
        } catch (Exception error) {
            session.notice = error.getMessage() != null && error.getMessage().startsWith("saodg.") ? error.getMessage() : "saodg.error.request";
            if (session.notice.equals("saodg.error.request")) {
                Saodg.LOGGER.warn("SAODG UI action {} failed for {}", action.kind(), player.getUUID(), error);
            } else { Saodg.LOGGER.debug("SAODG UI request rejected for {}", player.getUUID(), error); }
        }
        send(player, false, false);
    }

    private void send(ServerPlayer player, boolean full, boolean open) {
        if (!SaodgNetwork.remotePresent(player)) { return; }
        Session session = sessions.computeIfAbsent(player.getUUID(), ignored -> new Session());
        CompoundTag now = snapshot(player, session.notice);
        now.putLong("action_ack", session.acknowledged);
        StateUpdate update = StateUpdate.diff(session.stream, session.revision, full, open, session.sent, now);
        if (update == null) { return; }
        SaodgNetwork.send(player, update); session.revision = update.revision();
        session.sent = now;
    }

    /** Items of this payload's chest that only drop by chance, looked up in the profile the payload was rolled from (by its version). */
    private static java.util.Set<String> chanceItems(cn.saodg.infrastructure.content.DungeonContent.Snapshot content, cn.saodg.domain.reward.RewardPayload payload) {
        if (content == null) { return java.util.Set.of(); }
        for (var profile : content.rewards().values()) { if (profile.version().equals(payload.version())) { return profile.chanceItems(payload.choice()); } }
        return java.util.Set.of();
    }
    private CompoundTag snapshot(ServerPlayer player, String notice) {
        boolean showRewards = rewardOpen.contains(player.getUUID());
        CompoundTag root = new CompoundTag(); root.putBoolean("open_rewards", showRewards); root.putString("notice", notice); root.putBoolean("operator", player.hasPermissions(2));
        root.putBoolean("open_reward_chest", chestOpen.contains(player.getUUID()));
        var chestView = chestViews.get(player.getUUID());
        if (chestView != null) {
            root.putUUID("reward_chest_run", chestView.run());
            root.putString("reward_chest_tier", chestView.tier().getSerializedName());
        }
        root.putBoolean("open_party", partyOpen.contains(player.getUUID()));
        root.putBoolean("open_guide", guideOpen.contains(player.getUUID()));
        root.putBoolean("focus_current_run", settlementOpen.contains(player.getUUID()));
        var invitation = instances.invitationFor(player.getUUID());
        if (invitation != null) {
            CompoundTag view = new CompoundTag(); view.putUUID("id", invitation.id());
            view.putString("owner", member(invitation.owner()).getString("name")); root.put("invitation", view);
        }
        root.putBoolean("development_enabled", SaodgConfig.developmentEntryEnabled());
        root.putString("entry_blocker", instances.startEnvironmentBlocker());
        var lobby = instances.lobbyFor(player.getUUID());
        var admitted = instances.runForPlayer(player.getUUID());
        if (admitted != null) { root.putUUID("notification_context", admitted.record.id); }
        else if (lobby != null) { root.putUUID("notification_context", lobby.id()); }
        if (lobby != null) {
            CompoundTag view = new CompoundTag(); view.putUUID("id", lobby.id()); view.putLong("revision", lobby.revision());
            view.putBoolean("owner", lobby.owner().equals(player.getUUID())); view.putString("difficulty", lobby.selection().difficulty());
            view.putBoolean("death_risk", instances.deathRisk(player));
            view.putBoolean("death_risk_confirmed", instances.deathRiskConfirmed(player, lobby));
            boolean contentCurrent = lobby.selection().contentVersion().equals(instances.content().hash()); view.putBoolean("content_current", contentCurrent);
            if (!contentCurrent) { root.putString("notice", "saodg.ui.content_changed_guide"); }
            var definition = instances.content().dungeons().get(lobby.selection().dungeonId());
            boolean progressionReady = definition != null;
            ListTag members = new ListTag();
            for (UUID id : lobby.members()) {
                CompoundTag entry = member(id); entry.putBoolean("owner", lobby.owner().equals(id));
                var online = server.getPlayerList().getPlayer(id);
                entry.putBoolean("ready", lobby.ready().contains(id) && (online == null || !instances.deathRisk(online) || instances.deathRiskConfirmed(online, lobby)));
                String rejection = definition == null ? "saodg.error.content" : online == null ? "saodg.integration.member_unavailable"
                        : instances.progression().rejection(online, definition, lobby.selection().difficulty());
                entry.putString("admission", rejection); progressionReady &= rejection.isEmpty(); members.add(entry);
            }
            view.putBoolean("progression_ready", progressionReady); view.putBoolean("all_ready", members.stream().allMatch(value -> ((CompoundTag) value).getBoolean("ready")));
            view.put("members", members); root.put("lobby", view);
            root.putLong("lobby_remaining", instances.lobbyRemaining(lobby.id()));
            if (lobby.owner().equals(player.getUUID())) {
                ListTag nearby = new ListTag();
                Set<UUID> candidates = new LinkedHashSet<>(); var party = instances.profiles().party(player.getUUID());
                if (party.known()) { candidates.addAll(party.value().onlineMembers()); }
                server.getPlayerList().getPlayers().stream().filter(p -> p != player && p.level() == player.level() && p.distanceToSqr(player) <= 64 * 64)
                        .forEach(p -> candidates.add(p.getUUID()));
                for (UUID candidate : candidates.stream().filter(id -> !lobby.members().contains(id)).limit(12).toList()) {
                    if (server.getPlayerList().getPlayer(candidate) != null) { nearby.add(member(candidate)); }
                }
                root.put("nearby", nearby);
            }
        }
        var run = instances.viewingRunForPlayer(player.getUUID());
        if (run != null && run.layout != null) {
            boolean readOnly = run.record.eliminated.contains(player.getUUID());
            CompoundTag view = new CompoundTag(); view.putUUID("id", run.record.id); view.putString("phase", run.record.phase.name()); view.putLong("revision", run.record.revision);
            view.putBoolean("read_only", readOnly);
            view.put("enemy_highlights", EnemyHighlights.project(instances, run, player));
            if (run.record.phase == cn.saodg.domain.run.RunPhase.GENERATING && run.placer != null) {
                view.putInt("generation_progress", run.placer.progressPercent());
                view.putString("generation_stage", run.placer.stage());
            }
            view.putInt("cell_stride", cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE);
            view.putLong("elapsed", run.record.elapsed); view.putLong("limit", run.record.limitTicks); view.putInt("keys", run.record.keys);
            if (run.record.phase == cn.saodg.domain.run.RunPhase.SETTLING) { view.putLong("settlement_remaining", Math.max(0, run.rewardUntil - server.getTickCount())); }
            view.putInt("route_keys", run.record.routePolicy == 1 ? run.bloodRoute.keys(run.record.availableKeyRooms(), run.record.openedRouteDoors) : 0);
            view.putInt("completed", run.record.completed.size()); view.putInt("total", run.layout.rooms().size());
            view.putInt("secrets", run.record.secrets.size()); view.putInt("deaths", run.record.deaths);
            view.put("participation", instances.participation(player.getUUID()));
            var current = !readOnly && player.level().dimension().equals(InstanceServiceDimension.KEY) ? instances.encounters().roomAt(run, player.blockPosition()) : null;
            view.putInt("current_room", current == null ? -1 : current.index());
            boolean bossArena = readOnly ? run.record.phase == cn.saodg.domain.run.RunPhase.BOSS_ACTIVE || run.record.phase == cn.saodg.domain.run.RunPhase.SETTLING
                    : current != null && current.kind() == cn.saodg.domain.layout.Layout.Kind.BOSS && current.origin().equals(cn.saodg.domain.layout.Layout.BOSS_ARENA_ORIGIN);
            view.putBoolean("boss_arena", bossArena);
            if (!readOnly) { view.put("room_objective", instances.encounters().roomInteraction().view(player)); }
            if (!readOnly && run.record.phase == cn.saodg.domain.run.RunPhase.SETTLING) {
                CompoundTag objective = new CompoundTag(); objective.putString("objective", "saodg.objective.settlement"); view.put("room_objective", objective);
            }
            ListTag rooms = new ListTag();
            var visibleRooms = cn.saodg.domain.layout.MapVisibility.visible(run.layout, run.record.discovered);
            Map<Integer, cn.saodg.domain.layout.Cell> outlines = new HashMap<>();
            for (int index : visibleRooms) {
                if (!run.record.discovered.contains(index)) { outlines.put(index, cn.saodg.domain.layout.MapVisibility.outlineCell(run.layout, index, run.record.discovered)); }
            }
            for (var placed : run.layout.rooms()) {
                if (!visibleRooms.contains(placed.index())) { continue; }
                if (bossArena != (placed.kind() == cn.saodg.domain.layout.Layout.Kind.BOSS && placed.origin().equals(cn.saodg.domain.layout.Layout.BOSS_ARENA_ORIGIN))) { continue; }
                boolean discovered = run.record.discovered.contains(placed.index());
                CompoundTag room = new CompoundTag(); room.putInt("id", placed.index()); room.putString("kind", discovered ? placed.kind().name() : "UNKNOWN");
                room.putBoolean("discovered", discovered); room.putBoolean("completed", discovered && run.record.completed.contains(placed.index()));
                room.putBoolean("failed", discovered && run.record.failedPuzzles.contains(placed.index()));
                room.putBoolean("main_route", run.bloodRoute.rooms().contains(placed.index()));
                ListTag cells = new ListTag();
                var shownCells = discovered ? placed.occupied() : Set.of(outlines.get(placed.index()));
                for (var cell : shownCells.stream().sorted(Comparator.comparingInt(cn.saodg.domain.layout.Cell::x).thenComparingInt(cn.saodg.domain.layout.Cell::z)).toList()) {
                    CompoundTag c = new CompoundTag(); c.putInt("x", bossArena ? 2 + cell.x() - placed.origin().x() : cell.x()); c.putInt("z", bossArena ? 2 + cell.z() - placed.origin().z() : cell.z()); cells.add(c);
                }
                room.put("cells", cells); rooms.add(room);
            }
            view.put("rooms", rooms);
            ListTag links = new ListTag();
            for (var link : run.layout.links()) {
                if (link.portal() || bossArena) { continue; }
                if (!visibleRooms.contains(link.a()) || !visibleRooms.contains(link.b())
                        || !run.record.discovered.contains(link.a()) && !run.record.discovered.contains(link.b())) { continue; }
                if (outlines.containsKey(link.a()) && !outlines.get(link.a()).equals(cn.saodg.domain.layout.MapVisibility.portCell(run.layout, link.a(), link.portA()))
                        || outlines.containsKey(link.b()) && !outlines.get(link.b()).equals(cn.saodg.domain.layout.MapVisibility.portCell(run.layout, link.b(), link.portB()))) { continue; }
                CompoundTag edge = new CompoundTag(); edge.putInt("a", link.a()); edge.putInt("b", link.b());
                edge.putBoolean("main_route", run.bloodRoute.rooms().contains(link.a()) && run.bloodRoute.rooms().contains(link.b()));
                boolean known = run.record.discovered.contains(link.a()) && run.record.discovered.contains(link.b()); edge.putBoolean("known", known);
                var placed = run.layout.rooms().get(link.a()); var port = cn.saodg.domain.layout.RoomGeometry.doorway(cn.saodg.domain.layout.Layout.port(placed, link.portA()), link.portal());
                edge.putInt("x", placed.origin().x() * cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE + (port.min().x() + port.max().x()) / 2);
                edge.putInt("z", placed.origin().z() * cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE + (port.min().z() + port.max().z()) / 2);
                edge.putBoolean("east_west", port.facing() == cn.saodg.domain.layout.Facing.EAST || port.facing() == cn.saodg.domain.layout.Facing.WEST);
                edge.putBoolean("locked", known && instances.encounters().isLinkLocked(run, link)); links.add(edge);
            }
            view.put("links", links);
            ListTag team = new ListTag();
            for (UUID id : run.record.members) {
                CompoundTag entry = member(id); var online = server.getPlayerList().getPlayer(id);
                entry.putString("name", run.record.displayNames.getOrDefault(id, entry.getString("name")));
                if (run.record.memberProfiles.containsKey(id)) { entry.putString("entry_role", run.record.memberProfiles.get(id).getString("role_name")); }
                entry.putBoolean("eliminated", run.record.eliminated.contains(id));
                entry.putBoolean("self", id.equals(player.getUUID()));
                if (online != null && !run.record.eliminated.contains(id) && instances.runForPlayer(id) == run
                        && online.level().dimension().equals(InstanceServiceDimension.KEY)) {
                    float health = online.getHealth(), maximum = online.getMaxHealth();
                    if (!online.hasDisconnected() && online.isAlive() && Float.isFinite(health) && Float.isFinite(maximum) && maximum > 0) {
                        entry.putFloat("health", Math.max(0, Math.min(health, maximum)));
                        entry.putFloat("max_health", maximum);
                    }
                    var room = instances.encounters().roomAt(run, online.blockPosition()); entry.putInt("room", room == null ? -1 : room.index());
                    if (room != null && run.record.discovered.contains(room.index()) && bossArena == (room.kind() == cn.saodg.domain.layout.Layout.Kind.BOSS && room.origin().equals(cn.saodg.domain.layout.Layout.BOSS_ARENA_ORIGIN))) {
                        entry.putInt("cell_x", Math.floorDiv(online.blockPosition().getX() - run.record.slot * 1024, cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE) + (bossArena ? 2 - room.origin().x() : 0));
                        entry.putInt("cell_z", Math.floorDiv(online.blockPosition().getZ(), cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE) + (bossArena ? 2 - room.origin().z() : 0));
                        double mapX = online.getX() - run.record.slot * 1024, mapZ = online.getZ();
                        if (bossArena) { mapX += (2 - room.origin().x()) * cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE; mapZ += (2 - room.origin().z()) * cn.saodg.domain.layout.RoomGeometry.CELL_STRIDE; }
                        entry.putFloat("map_x", Math.round(mapX * 4) / 4f); entry.putFloat("map_z", Math.round(mapZ * 4) / 4f);
                        entry.putFloat("yaw", net.minecraft.util.Mth.wrapDegrees(online.getYRot()));
                    }
                }
                team.add(entry);
            }
            view.put("team", team); root.put("run", view);
        }
        ListTag rewards = new ListTag();
        for (RewardOperation operation : instances.rewards().offers(player.getUUID()).stream().filter(o -> o.state() != RewardOperation.State.CONFIRMED)
                .sorted(Comparator.comparing((RewardOperation o) -> run == null || !o.runId().equals(run.record.id))).limit(20).toList()) {
            CompoundTag offer = new CompoundTag(); offer.putUUID("id", operation.id()); offer.putUUID("run", operation.runId());
            offer.putString("kind", operation.kind().name()); offer.putString("state", operation.state().name()); offer.putLong("revision", operation.revision());
            offer.putString("selected", operation.selected()); ListTag choices = new ListTag();
            var offerContent = run != null && run.snapshot != null && operation.runId().equals(run.record.id) ? run.snapshot : instances.content();
            for (var payload : operation.choices().values().stream().sorted(Comparator
                    .comparingInt((cn.saodg.domain.reward.RewardPayload p) -> cn.saodg.platform.forge.block.RewardChestTier.forChoice(p.choice()).ordinal())
                    .thenComparing(cn.saodg.domain.reward.RewardPayload::choice)).toList()) {
                var rare = chanceItems(offerContent, payload);
                CompoundTag choice = new CompoundTag(); choice.putString("id", payload.choice()); choice.putLong("xp", payload.dungeonXp()); choice.putLong("kol", payload.kolDelta());
                ListTag items = new ListTag();
                for (var item : payload.items()) {
                    CompoundTag entry = new CompoundTag(); entry.putString("item", item.id()); entry.putInt("count", item.count());
                    entry.putBoolean("bound", item.boundTo() != null);
                    if (rare.contains(item.id())) { entry.putBoolean("rare", true); } // display only: came from a chance roll
                    if (item.tag().length() > 1024) { choice.putBoolean("requires_command_preview", true); }
                    else { entry.putString("tag", item.tag()); }
                    items.add(entry);
                }
                choice.put("items", items); choices.add(choice);
            }
            offer.put("choices", choices); rewards.add(offer);
        }
        root.put("rewards", rewards);
        root.put("profile", progressionProfile(player)); root.put("guide", guide(player));
        root.put("results", instances.resultSummaries(player.getUUID(), 10));
        root.put("sao_profile", instances.profiles().profileTag(player.getUUID()));
        int pendingCompanions = instances.companions().pendingFor(player.getUUID());
        root.putInt("pending_companions", pendingCompanions);
        if (pendingCompanions > 0) { root.putString("notice", "saodg.companion.return_pending"); }
        int heldProjectiles = instances.projectiles().heldFor(player.getUUID()); root.putInt("held_projectiles", heldProjectiles);
        if (heldProjectiles > 0 && pendingCompanions == 0) { root.putString("notice", "saodg.projectile.held"); }
        int pendingItems = instances.itemReturns() == null ? 0 : instances.itemReturns().pending(player.getUUID());
        root.putInt("pending_item_returns", pendingItems); root.putBoolean("item_returns_available", instances.itemReturnsAvailable());
        if (pendingItems > 0 && pendingCompanions == 0) { root.putString("notice", "saodg.item_return.pending"); }
        int pendingXp = instances.nativeExperience() == null ? 0 : instances.nativeExperience().pending(player.getUUID());
        root.putInt("pending_native_xp", pendingXp); root.putBoolean("native_xp_available", instances.nativeExperienceAvailable());
        if (pendingXp > 0) { root.putString("native_xp_status", instances.nativeExperience().pendingReason(player)); }
        if (StateUpdate.size(root) > 192 * 1024) { root.remove("rewards"); root.putString("notice", "saodg.ui.use_command_preview"); }
        return root;
    }
    private CompoundTag progressionProfile(ServerPlayer player) {
        var value = instances.progression().profile(player); CompoundTag tag = new CompoundTag(); tag.putBoolean("known", value.known()); tag.putString("reason", value.reason());
        if (value.known()) {
            var level = value.level(); tag.putLong("xp", level.xp()); tag.putInt("level", level.level()); tag.putBoolean("capped", level.capped());
            tag.putLong("remaining", level.remaining()); tag.putLong("within", level.withinLevel()); tag.putLong("span", level.span());
        }
        return tag;
    }
    private CompoundTag guide(ServerPlayer player) {
        var run = instances.runForPlayer(player.getUUID()); var lobby = instances.lobbyFor(player.getUUID());
        var snapshot = run != null && run.snapshot != null ? run.snapshot : instances.content();
        String dungeonId = run != null ? run.record.dungeonId : lobby != null ? lobby.selection().dungeonId() : "saodg:ruins_01";
        var definition = snapshot.dungeons().get(dungeonId); CompoundTag guide = new CompoundTag(); if (definition == null) { return guide; }
        guide.putString("dungeon", definition.id()); guide.putString("name", definition.displayName());
        guide.putInt("minimum_players", definition.minimumPlayers()); guide.putInt("maximum_players", definition.maximumPlayers());
        guide.putInt("server_maximum_players", SaodgConfig.MAX_PLAYERS.get());
        guide.putString("selected", run != null ? run.record.difficulty : lobby != null ? lobby.selection().difficulty() : "trial");
        guide.putBoolean("rewards_enabled", run != null ? run.record.rewardsEnabled : SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get());
        guide.putBoolean("vanilla_enemies", run != null ? run.record.vanillaEnemies : SaodgConfig.DEVELOPMENT_VANILLA_ENEMIES.get());
        String selectedReward = run != null ? run.record.rewardProfile.isEmpty() ? definition.rewardProfile() : run.record.rewardProfile
                : SaodgConfig.ENABLE_DEVELOPMENT_REWARDS.get() && SaodgConfig.DEVELOPMENT_MATERIAL_REWARDS.get() ? definition.developmentMaterialRewardProfile() : definition.rewardProfile();
        guide.putBoolean("reward_profile_available", !selectedReward.isEmpty() && snapshot.rewards().containsKey(selectedReward));
        guide.putBoolean("material_rewards", !definition.developmentMaterialRewardProfile().isEmpty() && selectedReward.equals(definition.developmentMaterialRewardProfile()));
        ListTag difficulties = new ListTag();
        for (String id : definition.sequences().keySet().stream().sorted(Comparator.comparingInt((String value) -> switch (value) {
            case "trial" -> 0; case "standard" -> 1; case "elite" -> 2; default -> 3;
        }).thenComparing(value -> value)).toList()) {
            var access = definition.access().get(id); CompoundTag difficulty = new CompoundTag(); difficulty.putString("id", id);
            difficulty.putLong("target", definition.targets().get(id)); difficulty.putLong("limit", definition.limits().get(id));
            difficulty.putString("overview", access.overview()); difficulty.putString("preparation", access.preparation()); difficulty.putString("rewards", access.rewards());
            String rejection = instances.progression().rejection(player, definition, id); difficulty.putBoolean("unlocked", rejection.isEmpty()); difficulty.putString("reason", rejection);
            difficulty.putInt("minimum_level", access.requirements().minimumLevel());
            var settings = SaodgConfig.DIFFICULTY.get(id);
            difficulty.putInt("required_floor", settings == null ? 0 : settings.requiredFloor().get());
            difficulty.putInt("clear_count", instances.progression().clears(player.getUUID(), new cn.saodg.domain.progression.AdmissionRequirements.Route(definition.id(), id)));
            ListTag requirements = new ListTag();
            for (var clear : access.requirements().clears()) {
                CompoundTag requirement = new CompoundTag(); requirement.putString("dungeon", clear.route().dungeon()); requirement.putString("difficulty", clear.route().difficulty());
                var requiredDungeon = snapshot.dungeons().get(clear.route().dungeon());
                requirement.putString("name", requiredDungeon == null ? "saodg.guide.unknown" : requiredDungeon.displayName());
                requirement.putInt("required", clear.count()); requirement.putInt("completed", instances.progression().clears(player.getUUID(), clear.route())); requirements.add(requirement);
            }
            difficulty.put("requires_clears", requirements); difficulties.add(difficulty);
        }
        guide.put("difficulties", difficulties); return guide;
    }
    private CompoundTag member(UUID id) {
        CompoundTag tag = new CompoundTag(); tag.putUUID("id", id); var player = server.getPlayerList().getPlayer(id);
        tag.putBoolean("online", player != null); tag.putString("name", player == null ? id.toString().substring(0, 8) : player.getGameProfile().getName());
        if (player != null) {
            var state = instances.profiles().downed(id); tag.putBoolean("downed_known", state.known());
            if (state.known()) { tag.putBoolean("downed", state.value()); }
        }
        return tag;
    }
}
