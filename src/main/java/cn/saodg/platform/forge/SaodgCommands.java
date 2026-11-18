package cn.saodg.platform.forge;

import cn.saodg.application.CompatibilityService;
import cn.saodg.application.InstanceService;
import cn.saodg.bootstrap.Saodg;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.fml.ModList;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.arguments.EntityArgument;
import java.util.UUID;

public final class SaodgCommands {
    @FunctionalInterface
    private interface Action { void execute(CommandContext<CommandSourceStack> context) throws Exception; }
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("saodg")
                .executes(context -> {
                    var player = context.getSource().getPlayer();
                    var service = InstanceService.find(context.getSource().getServer());
                    if (player != null && service != null) { service.ui().open(player); return 1; }
                    context.getSource().sendSuccess(() -> Component.translatable("saodg.command.intro"), false);
                    return 1;
                })
                .then(Commands.literal("guide").executes(c -> execute(c, ctx -> runtime(ctx).ui().openGuide(ctx.getSource().getPlayerOrException()))))
                .then(Commands.literal("event").executes(c -> execute(c, ctx -> runtime(ctx).encounters().roomEvents().interact(ctx.getSource().getPlayerOrException()))))
                .then(Commands.literal("secrets").executes(c -> execute(c, ctx -> runtime(ctx).encounters().secrets().recall(ctx.getSource().getPlayerOrException()))))
                .then(createCommand())
                .then(Commands.literal("party").executes(c -> execute(c, ctx -> runtime(ctx).ui().openParty(ctx.getSource().getPlayerOrException())))
                        .then(createCommand()).then(joinCommand()).then(unreadyCommand())
                        .then(Commands.literal("invite").then(Commands.argument("player", EntityArgument.player())
                                .executes(c -> execute(c, ctx -> runtime(ctx).invite(ctx.getSource().getPlayerOrException(), EntityArgument.getPlayer(ctx, "player"))))))
                        .then(Commands.literal("leave").executes(c -> execute(c, ctx -> runtime(ctx).leave(ctx.getSource().getPlayerOrException())))))
                .then(joinCommand())
                .then(Commands.literal("accept").then(Commands.argument("invitation", StringArgumentType.word())
                        .executes(c -> execute(c, ctx -> {
                            var player = ctx.getSource().getPlayerOrException();
                            runtime(ctx).acceptInvitation(player, UUID.fromString(StringArgumentType.getString(ctx, "invitation"))); runtime(ctx).ui().openParty(player);
                        }))))
                .then(Commands.literal("decline").then(Commands.argument("invitation", StringArgumentType.word())
                        .executes(c -> execute(c, ctx -> runtime(ctx).declineInvitation(ctx.getSource().getPlayerOrException(), UUID.fromString(StringArgumentType.getString(ctx, "invitation")))))))
                .then(Commands.literal("invite").then(Commands.argument("player", EntityArgument.player())
                        .executes(c -> execute(c, ctx -> runtime(ctx).invite(ctx.getSource().getPlayerOrException(), EntityArgument.getPlayer(ctx, "player"))))))
                .then(Commands.literal("difficulty").then(Commands.argument("difficulty", StringArgumentType.word())
                        .executes(c -> execute(c, ctx -> runtime(ctx).configure(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "difficulty"))))))
                .then(Commands.literal("ready").executes(c -> execute(c, ctx -> runtime(ctx).confirm(ctx.getSource().getPlayerOrException(), currentLobbyRevision(ctx))))
                        .then(Commands.literal("confirm_loss").executes(c -> execute(c, ctx -> runtime(ctx).confirm(ctx.getSource().getPlayerOrException(), currentLobbyRevision(ctx), true))))
                        .then(Commands.argument("revision", LongArgumentType.longArg(0))
                        .executes(c -> execute(c, ctx -> runtime(ctx).confirm(ctx.getSource().getPlayerOrException(), LongArgumentType.getLong(ctx, "revision"))))))
                .then(unreadyCommand())
                .then(Commands.literal("start")
                        .executes(c -> execute(c, ctx -> runtime(ctx).startLobby(ctx.getSource().getPlayerOrException(), currentLobbyRevision(ctx))))
                        .then(Commands.argument("revision", LongArgumentType.longArg(0))
                                .executes(c -> start(c))
                                .then(Commands.argument("seed", LongArgumentType.longArg()).executes(c -> start(c, LongArgumentType.getLong(c, "seed"))))))
                .then(Commands.literal("leave").executes(c -> execute(c, ctx -> runtime(ctx).leave(ctx.getSource().getPlayerOrException()))))
                .then(Commands.literal("bossready").executes(c -> execute(c, ctx -> {
                    var player = ctx.getSource().getPlayerOrException(); var run = runtime(ctx).runForPlayer(player.getUUID());
                    if (run == null) { throw new IllegalStateException("saodg.error.no_run"); }
                    runtime(ctx).encounters().readyBoss(player, run.record.revision);
                })).then(Commands.argument("revision", LongArgumentType.longArg(0))
                        .executes(c -> execute(c, ctx -> runtime(ctx).encounters().readyBoss(ctx.getSource().getPlayerOrException(), LongArgumentType.getLong(ctx, "revision"))))))
                .then(Commands.literal("puzzlereset").executes(c -> execute(c, ctx -> runtime(ctx).encounters().resetPuzzle(ctx.getSource().getPlayerOrException()))))
                .then(Commands.literal("puzzlehint").executes(c -> execute(c, ctx -> runtime(ctx).encounters().hintPuzzle(ctx.getSource().getPlayerOrException()))))
                .then(Commands.literal("math").then(Commands.argument("run", StringArgumentType.word())
                        .then(Commands.argument("room", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 35))
                        .then(Commands.argument("revision", LongArgumentType.longArg(0))
                        .then(Commands.argument("choice", StringArgumentType.word()).executes(c -> execute(c, ctx ->
                                runtime(ctx).encounters().math().action(ctx.getSource().getPlayerOrException(), UUID.fromString(StringArgumentType.getString(ctx,"run")),
                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx,"room"), LongArgumentType.getLong(ctx,"revision"), StringArgumentType.getString(ctx,"choice")))))))))
                .then(Commands.literal("rewards").executes(c -> execute(c, ctx -> showRewards(ctx.getSource()))))
                .then(Commands.literal("progression").executes(c -> execute(c, ctx -> showProgression(ctx.getSource()))))
                .then(Commands.literal("history").executes(c -> execute(c, ctx -> showHistory(ctx.getSource()))))
                .then(experienceCommand("experience")).then(experienceCommand("exp"))
                .then(Commands.literal("itemreturns").executes(c -> execute(c, ctx -> showItemReturns(ctx.getSource(), false)))
                        .then(Commands.literal("retry").executes(c -> execute(c, ctx -> showItemReturns(ctx.getSource(), true)))))
                .then(Commands.literal("claim").then(Commands.argument("operation", StringArgumentType.word())
                        .then(Commands.argument("choice", StringArgumentType.word()).then(Commands.argument("revision", LongArgumentType.longArg(0))
                                .executes(c -> execute(c, ctx -> {
                                    var result = runtime(ctx).rewards().claim(ctx.getSource().getPlayerOrException(), UUID.fromString(StringArgumentType.getString(ctx, "operation")),
                                            StringArgumentType.getString(ctx, "choice"), LongArgumentType.getLong(ctx, "revision"));
                                    ctx.getSource().sendSuccess(() -> Component.translatable(result.reason()), false);
                                }))))))
                .then(Commands.literal("admin").requires(source -> source.hasPermission(2))
                        .then(adminConfigCommand())
                        .then(Commands.literal("metrics").executes(c -> execute(c, ctx -> metrics(ctx.getSource()))))
                        .then(Commands.literal("member").then(Commands.argument("player", EntityArgument.player())
                                .executes(c -> execute(c, ctx -> memberStatus(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"))))))
                        .then(Commands.literal("watch").then(Commands.argument("player", EntityArgument.player())
                                .executes(c -> execute(c, ctx -> runtime(ctx).watch(ctx.getSource().getPlayerOrException(), EntityArgument.getPlayer(ctx, "player"))))))
                        .then(Commands.literal("unwatch")
                                .executes(c -> execute(c, ctx -> runtime(ctx).unwatch(ctx.getSource().getPlayerOrException()))))
                        .then(Commands.literal("recoverexperience").then(Commands.argument("operation", StringArgumentType.word()).executes(c -> execute(c, ctx -> {
                            var service = runtime(ctx).nativeExperience(); if (service == null || !service.healthy()) { throw new IllegalStateException("saodg.native_xp.unavailable"); }
                            UUID id = UUID.fromString(StringArgumentType.getString(ctx, "operation")); var entry = service.entry(id);
                            if (entry == null) { throw new IllegalStateException("saodg.reward.not_started"); }
                            var player = ctx.getSource().getServer().getPlayerList().getPlayer(entry.player);
                            if (player == null) { throw new IllegalStateException("saodg.reward.await_login"); }
                            Saodg.LOGGER.warn("SAODG administrator {} retries fixed native XP operation {}", actor(ctx.getSource()), id);
                            var result = service.claim(player, id); ctx.getSource().sendSuccess(() -> Component.translatable(result.reason()), false);
                        }))))
                        .then(Commands.literal("recoveritem").then(Commands.argument("return", StringArgumentType.word()).executes(c -> execute(c, ctx -> {
                            var service = runtime(ctx).itemReturns(); if (service == null) { throw new IllegalStateException("saodg.item_return.unavailable"); }
                            UUID id = UUID.fromString(StringArgumentType.getString(ctx, "return")); var entry = service.entry(id);
                            if (entry == null) { throw new IllegalStateException("saodg.reward.not_started"); }
                            var player = ctx.getSource().getServer().getPlayerList().getPlayer(entry.recipient);
                            if (player == null) { throw new IllegalStateException("saodg.reward.await_login"); }
                            Saodg.LOGGER.warn("SAODG administrator {} retries sealed item return {}", actor(ctx.getSource()), id);
                            var result = service.claim(player, id); ctx.getSource().sendSuccess(() -> Component.translatable(result.reason()), false);
                        }))))
                        .then(Commands.literal("preview").then(Commands.argument("room", StringArgumentType.word())
                                .suggests((context, builder) -> {
                                    var service = InstanceService.find(context.getSource().getServer());
                                    if (service != null) { service.catalog().snapshot().rooms().keySet().stream().sorted().forEach(builder::suggest); }
                                    return builder.buildFuture();
                                }).then(Commands.argument("rotation", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 270))
                                        .executes(c -> execute(c, ctx -> {
                                            UUID id = runtime(ctx).authoring().preview(actor(ctx.getSource()), StringArgumentType.getString(ctx, "room"),
                                                    com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "rotation"));
                                            ctx.getSource().sendSuccess(() -> Component.translatable("saodg.authoring.created", id.toString()), false);
                                        })))))
                        .then(Commands.literal("previews").executes(c -> execute(c, ctx -> {
                            var previews = runtime(ctx).authoring().views();
                            if (previews.isEmpty()) { ctx.getSource().sendSuccess(() -> Component.translatable("saodg.authoring.none"), false); }
                            previews.forEach(view -> ctx.getSource().sendSuccess(() -> Component.literal(view.toString()), false));
                        })))
                        .then(Commands.literal("previewvisit").then(Commands.argument("preview", StringArgumentType.word()).executes(c -> execute(c, ctx ->
                                runtime(ctx).authoring().visit(ctx.getSource().getPlayerOrException(), UUID.fromString(StringArgumentType.getString(ctx, "preview")))))))
                        .then(Commands.literal("previewclear").then(Commands.argument("preview", StringArgumentType.word())
                                .then(Commands.argument("reason", StringArgumentType.greedyString()).executes(c -> execute(c, ctx -> {
                                    UUID id = UUID.fromString(StringArgumentType.getString(ctx, "preview"));
                                    Saodg.LOGGER.warn("SAODG administrator {} requests preview cleanup {}: {}", ctx.getSource().getTextName(), id, StringArgumentType.getString(ctx, "reason"));
                                    runtime(ctx).authoring().clear(actor(ctx.getSource()), id);
                                    ctx.getSource().sendSuccess(() -> Component.translatable("saodg.authoring.cleanup_queued"), false);
                                })))))
                        .then(Commands.literal("rooms").executes(c -> execute(c, ctx -> listRooms(ctx.getSource(), "")))
                                .then(Commands.argument("filter", StringArgumentType.word())
                                        .suggests((context, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(java.util.List.of("selected", "single", "line_2", "line_3", "square", "l", "t", "cross", "dead_end", "straight", "corner", "junction", "portal", "forge", "tomb", "archive", "waterworks", "garden", "sacred", "guild", "crystal", "ruins", "runes", "safe", "outpost", "boss"), builder))
                                        .executes(c -> execute(c, ctx -> listRooms(ctx.getSource(), StringArgumentType.getString(ctx, "filter"))))))
                        .then(Commands.literal("roominfo").then(Commands.argument("room", StringArgumentType.word())
                                .suggests((context, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(InstanceService.require(context.getSource().getServer()).content().rooms().keySet(), builder))
                                .executes(c -> execute(c, ctx -> {
                            var definition = runtime(ctx).catalog().snapshot().rooms().get(StringArgumentType.getString(ctx, "room"));
                            if (definition == null) { throw new IllegalArgumentException("saodg.authoring.room_unavailable"); }
                            ctx.getSource().sendSuccess(() -> Component.literal(definition.json()), false);
                        }))))
                        .then(Commands.literal("cleanup").then(Commands.argument("run", StringArgumentType.word())
                                .then(Commands.argument("reason", StringArgumentType.greedyString()).executes(c -> execute(c, ctx ->
                                        runtime(ctx).retryCleanup(actor(ctx.getSource()), UUID.fromString(StringArgumentType.getString(ctx, "run")), StringArgumentType.getString(ctx, "reason")))))))
                        .then(Commands.literal("recover").then(Commands.argument("operation", StringArgumentType.word()).executes(c -> execute(c, ctx -> {
                            UUID id = UUID.fromString(StringArgumentType.getString(ctx, "operation"));
                            var operation = runtime(ctx).rewards().operation(id);
                            if (operation == null || operation.selected().isEmpty()) { throw new IllegalStateException("saodg.reward.not_started"); }
                            var player = ctx.getSource().getServer().getPlayerList().getPlayer(operation.playerId());
                            if (player == null) { throw new IllegalStateException("saodg.reward.await_login"); }
                            Saodg.LOGGER.warn("SAODG administrator {} retries existing reward operation {}", ctx.getSource().getTextName(), id);
                            var result = runtime(ctx).rewards().claim(player, id, operation.selected(), operation.revision());
                            ctx.getSource().sendSuccess(() -> Component.translatable(result.reason()), false);
                        }))))
                        .then(Commands.literal("status").executes(context -> status(context.getSource())))
                        .then(Commands.literal("validate").executes(c -> execute(c, ctx -> {
                            var catalog = runtime(ctx).catalog();
                            ctx.getSource().sendSuccess(() -> Component.translatable("saodg.command.content", catalog.snapshot().rooms().size(),
                                    catalog.snapshot().dungeons().size(), catalog.snapshot().hash(), catalog.lastError()), false);
                        })))
                        .then(Commands.literal("inspect").then(Commands.argument("run", StringArgumentType.word()).executes(c -> execute(c, ctx -> {
                            UUID id = UUID.fromString(StringArgumentType.getString(ctx, "run"));
                            var run = runtime(ctx).runs().stream().filter(r -> r.record.id.equals(id)).findFirst().orElseThrow(() -> new IllegalArgumentException("saodg.error.unknown_run"));
                            ctx.getSource().sendSuccess(() -> Component.literal(run.record.save().toString()), false);
                        }))))
                        .then(Commands.literal("abort").then(Commands.argument("run", StringArgumentType.word())
                                .then(Commands.argument("reason", StringArgumentType.greedyString()).executes(c -> execute(c, ctx -> {
                                    UUID id = UUID.fromString(StringArgumentType.getString(ctx, "run"));
                                    String reason = StringArgumentType.getString(ctx, "reason");
                                    Saodg.LOGGER.warn("SAODG administrator {} aborts {}: {}", ctx.getSource().getTextName(), id, reason);
                                    runtime(ctx).abort(id, reason);
                                })))))));
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> unreadyCommand() {
        return Commands.literal("unready").executes(c -> execute(c, ctx -> runtime(ctx).unconfirm(ctx.getSource().getPlayerOrException(), currentLobbyRevision(ctx))))
                .then(Commands.argument("revision", LongArgumentType.longArg(0))
                        .executes(c -> execute(c, ctx -> runtime(ctx).unconfirm(ctx.getSource().getPlayerOrException(), LongArgumentType.getLong(ctx, "revision")))));
    }
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> createCommand() {
        return Commands.literal("create").executes(c -> create(c, "trial"))
                .then(Commands.argument("difficulty", StringArgumentType.word()).suggests((c, b) -> {
                    b.suggest("trial").suggest("standard").suggest("elite").suggest("extreme"); return b.buildFuture();
                }).executes(c -> create(c, StringArgumentType.getString(c, "difficulty"))));
    }
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> adminConfigCommand() {
        return Commands.literal("config").executes(c -> execute(c, ctx -> runtime(ctx).adminConfig().open(ctx.getSource().getPlayerOrException())))
                .then(Commands.literal("list").executes(c -> execute(c, ctx -> {
                    var service = runtime(ctx).adminConfig(); service.revision(ctx.getSource());
                    for (var entry : AdminConfigCatalog.entries()) {
                        ctx.getSource().sendSuccess(() -> Component.translatable("saodg.config.command_entry", entry.key(), entry.text(), entry.defaultText()), false);
                    }
                })))
                .then(Commands.literal("set").then(Commands.argument("key", StringArgumentType.word()).suggests((c, b) -> {
                    AdminConfigCatalog.entries().forEach(entry -> b.suggest(entry.key())); return b.buildFuture();
                }).then(Commands.argument("value", StringArgumentType.greedyString()).executes(c -> execute(c, ctx -> {
                    var service = runtime(ctx).adminConfig();
                    String result = service.apply(ctx.getSource(), service.revision(ctx.getSource()), java.util.Map.of(
                            StringArgumentType.getString(ctx, "key"), StringArgumentType.getString(ctx, "value")));
                    ctx.getSource().sendSuccess(() -> Component.translatable(result), true);
                })))));
    }
    private static int create(CommandContext<CommandSourceStack> context, String difficulty) {
        return execute(context, ctx -> {
            var player = ctx.getSource().getPlayerOrException(); var lobby = runtime(ctx).createLobby(player, difficulty);
            ctx.getSource().sendSuccess(() -> Component.translatable("saodg.lobby.created", lobby.revision()), false);
            runtime(ctx).ui().openParty(player);
        });
    }
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> joinCommand() {
        return Commands.literal("join").then(Commands.argument("leader", EntityArgument.player()).executes(c -> execute(c, ctx -> {
            var player = ctx.getSource().getPlayerOrException();
            runtime(ctx).joinLobby(player, EntityArgument.getPlayer(ctx, "leader").getUUID()); runtime(ctx).ui().openParty(player);
        })));
    }

    private static void listRooms(CommandSourceStack source, String filter) {
        var rooms = InstanceService.require(source.getServer()).content().rooms().values().stream()
                .filter(room -> filter.isEmpty() || room.kind().name().equalsIgnoreCase(filter) || room.id().equals(filter)
                        || room.identity() != null && (filter.equals("selected") || room.identity().matches(filter)))
                .sorted(java.util.Comparator.comparing(cn.saodg.infrastructure.content.DungeonContent.Room::id)).toList();
        source.sendSuccess(() -> Component.translatable("saodg.authoring.room_count", rooms.size()), false);
        for (var room : rooms) {
            var identity = room.identity();
            Component name = identity == null ? Component.literal(room.id()) : Component.translatable(identity.displayName());
            Component tags = identity == null ? Component.translatable("saodg.room.kind." + room.kind().name().toLowerCase(java.util.Locale.ROOT))
                    : Component.translatable("saodg.authoring.room_tags", Component.translatable("saodg.room.shape." + identity.shape()),
                    Component.translatable("saodg.room.theme." + identity.theme()), Component.translatable("saodg.room.connections." + identity.connections()), identity.catalogIds().toString());
            source.sendSuccess(() -> Component.translatable("saodg.authoring.room_entry", name, tags, room.id())
                    .withStyle(style -> style.withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.SUGGEST_COMMAND,
                            "/saodg admin roominfo " + room.id()))), false);
        }
    }
    private static int status(CommandSourceStack source) {
        String version = ModList.get().getModContainerById(Saodg.MOD_ID)
                .orElseThrow().getModInfo().getVersion().toString();
        source.sendSuccess(() -> Component.translatable("saodg.command.status", version,
                SaodgNetwork.PROTOCOL_VERSION, SaodgConfig.PRESET.get().name(),
                SaodgConfig.MAX_PLAYERS.get(), SaodgConfig.MAX_CONCURRENT_RUNS.get()), false);
        var service = InstanceService.find(source.getServer());
        if (service != null) {
            source.sendSuccess(() -> Component.literal(service.status()), false);
            source.sendSuccess(() -> Component.literal("SAO: " + service.profiles().health()), false);
            source.sendSuccess(() -> Component.literal("TACZ: " + cn.saodg.integration.tacz.TaczMixinPlugin.health()), false);
            source.sendSuccess(() -> Component.translatable("saodg.integration.ftb_legacy_status", cn.saodg.integration.ftb.FtbMixinPlugin.health()), false);
            source.sendSuccess(() -> Component.literal("FTB server sync DTO: " + cn.saodg.integration.ftb.FtbMixinPlugin.serverDtoHealth()), false);
            source.sendSuccess(() -> Component.literal("KubeJS: " + cn.saodg.integration.kubejs.BridgeRegistry.health(source.getServer())), false);
        }
        for (String blocker : CompatibilityService.admissionBlockers()) {
            source.sendSuccess(() -> Component.translatable(blocker), false);
        }
        return 1;
    }

    private static void memberStatus(CommandSourceStack source, net.minecraft.server.level.ServerPlayer player) {
        var service = InstanceService.require(source.getServer());
        var profile = service.profiles().profile(player.getUUID());
        var party = service.profiles().party(player.getUUID());
        source.sendSuccess(() -> Component.translatable("saodg.admin.member.identity", player.getGameProfile().getName(), player.getUUID()), false);
        source.sendSuccess(() -> Component.translatable("saodg.admin.member.profile",
                queryValue(profile.level()), queryValue(profile.professionName()), queryValue(profile.downed())), false);
        if (party.known()) {
            source.sendSuccess(() -> Component.translatable("saodg.admin.member.party", party.value().socialId().isEmpty() ? "—" : party.value().socialId(),
                    party.value().onlineMembers().size(), party.value().unresolvedMembers()), false);
        } else { source.sendSuccess(() -> Component.translatable("saodg.admin.member.party_unknown", party.status().name(), party.reason()), false); }
        var run = service.runForPlayer(player.getUUID());
        if (run == null) { source.sendSuccess(() -> Component.translatable("saodg.admin.member.no_run"), false); }
        else {
            source.sendSuccess(() -> Component.translatable("saodg.admin.member.run", run.record.id, run.record.phase.name(),
                    run.record.eliminated.contains(player.getUUID()), run.record.members.size()), false);
            source.sendSuccess(() -> Component.translatable("saodg.admin.member.dimension", run.record.dimensionKey().location().toString()), false);
        }
        source.sendSuccess(() -> Component.translatable("saodg.admin.member.note"), false);
    }
    private static void metrics(CommandSourceStack source) {
        var service = InstanceService.require(source.getServer());
        source.sendSuccess(() -> Component.translatable("saodg.admin.metrics.note"), false);
        metricLine(source, Component.translatable("saodg.admin.metrics.server"), cn.saodg.domain.metrics.TickWindow.summarize(source.getServer().tickTimes, true));
        for (var run : service.runs()) {
            if (run.placer == null) { continue; }
            var s = run.placer.stats();
            source.sendSuccess(() -> Component.translatable("saodg.admin.metrics.placement_stages", run.record.id,
                    milliseconds(s.chunkNanos() / 1_000_000.0), milliseconds(s.checkingNanos() / 1_000_000.0), milliseconds(s.placingNanos() / 1_000_000.0),
                    s.inspected(), s.skippedAir(), s.changedBlocks(), s.chunkWaits(), s.entityWaits(), s.yields(),
                    milliseconds(s.maxSliceNanos() / 1_000_000.0), s.peakInFlight()), false);
        }
        for (var phase : InstanceService.TimingPhase.values()) {
            metricLine(source, Component.translatable("saodg.admin.metrics." + phase.name().toLowerCase(java.util.Locale.ROOT)), service.timing(phase));
        }
    }
    private static void metricLine(CommandSourceStack source, Component name, cn.saodg.domain.metrics.TickWindow.Summary value) {
        if (value.samples() == 0) { source.sendSuccess(() -> Component.translatable("saodg.admin.metrics.empty", name), false); return; }
        source.sendSuccess(() -> Component.translatable("saodg.admin.metrics.line", name, value.samples(), milliseconds(value.meanMs()),
                milliseconds(value.p50Ms()), milliseconds(value.p95Ms()), milliseconds(value.p99Ms()), milliseconds(value.maxMs())), false);
    }
    private static String milliseconds(double value) { return String.format(java.util.Locale.ROOT, "%.3f", value); }
    private static Object queryValue(cn.saodg.api.Query<?> value) {
        return value.known() ? String.valueOf(value.value()) : value.status().name() + " (" + value.reason() + ")";
    }

    private static int start(CommandContext<CommandSourceStack> context) {
        return execute(context, ctx -> runtime(ctx).startLobby(ctx.getSource().getPlayerOrException(), LongArgumentType.getLong(ctx, "revision")));
    }

    private static int start(CommandContext<CommandSourceStack> context, long seed) {
        return execute(context, ctx -> runtime(ctx).startLobby(ctx.getSource().getPlayerOrException(), LongArgumentType.getLong(ctx, "revision"), seed));
    }
    private static long currentLobbyRevision(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var lobby = runtime(context).lobbyFor(context.getSource().getPlayerOrException().getUUID());
        if (lobby == null) { throw new IllegalStateException("saodg.error.no_lobby"); }
        return lobby.revision();
    }
    private static UUID actor(CommandSourceStack source) { var player = source.getPlayer(); return player == null ? new UUID(0, 0) : player.getUUID(); }
    private static void showProgression(CommandSourceStack source) throws Exception {
        var player = source.getPlayerOrException(); var runtime = InstanceService.require(source.getServer()); var profile = runtime.progression().profile(player);
        if (!profile.known()) { source.sendFailure(Component.translatable(profile.reason())); return; }
        source.sendSuccess(() -> Component.translatable("saodg.progression.summary", profile.level().level(), profile.level().xp()), false);
        source.sendSuccess(() -> Component.translatable(profile.level().capped() ? "saodg.progression.capped" : "saodg.progression.next", profile.level().remaining()), false);
        for (var definition : runtime.content().dungeons().values().stream().sorted(java.util.Comparator.comparing(cn.saodg.infrastructure.content.DungeonContent.Definition::id)).toList()) {
            for (String difficulty : definition.access().keySet().stream().sorted().toList()) {
                int clears = runtime.progression().clears(player.getUUID(), new cn.saodg.domain.progression.AdmissionRequirements.Route(definition.id(), difficulty));
                String reason = runtime.progression().rejection(player, definition, difficulty);
                source.sendSuccess(() -> Component.translatable("saodg.progression.route", Component.translatable(definition.displayName()),
                        Component.translatable("saodg.difficulty." + difficulty), clears, Component.translatable(reason.isEmpty() ? "saodg.progression.unlocked" : reason)), false);
            }
        }
    }
    private static void showHistory(CommandSourceStack source) throws Exception {
        var player = source.getPlayerOrException(); var history = InstanceService.require(source.getServer()).resultSummaries(player.getUUID(), 10);
        if (history.isEmpty()) { source.sendSuccess(() -> Component.translatable("saodg.ui.no_results"), false); }
        for (var value : history) {
            var result = (net.minecraft.nbt.CompoundTag) value;
            boolean completed = result.getString("outcome").equals("COMPLETED");
            Component label = completed ? Component.translatable("saodg.ui.result_title", result.getInt("score"), result.getString("grade"))
                    : Component.translatable("saodg.review.outcome." + result.getString("outcome").toLowerCase(java.util.Locale.ROOT));
            source.sendSuccess(() -> Component.translatable("saodg.review.command", result.getUUID("id").toString().substring(0, 8), label,
                    result.getLong("elapsed") / 20, result.getInt("deaths")), false);
            if (!completed) { source.sendSuccess(() -> Component.translatable(result.getString("reason_key")), false); }
        }
    }
    private static void showRewards(CommandSourceStack source) throws Exception {
        InstanceService.require(source.getServer()).ui().openRewards(source.getPlayerOrException());
        var player = source.getPlayerOrException(); var service = InstanceService.require(source.getServer()).rewards();
        var offers = service.offers(player.getUUID()).stream().filter(o -> o.state() != cn.saodg.domain.reward.RewardOperation.State.CONFIRMED).toList();
        if (offers.isEmpty()) { source.sendSuccess(() -> Component.translatable("saodg.reward.none"), false); return; }
        source.sendSuccess(() -> Component.translatable("saodg.reward.pending_count", offers.size()), false);
        for (var operation : offers.stream().limit(20).toList()) {
            source.sendSuccess(() -> Component.translatable("saodg.reward.offer", operation.id().toString(), operation.kind().name(), operation.state().name(), operation.revision()), false);
            for (var payload : operation.choices().values().stream().sorted(java.util.Comparator.comparing(cn.saodg.domain.reward.RewardPayload::choice)).toList()) {
                String items = payload.items().stream().map(i -> i.id() + " x" + i.count() + (i.boundTo() == null ? "" : " · " + Component.translatable("saodg.ui.bound_reward").getString())
                        + (i.tag().isEmpty() ? "" : " " + i.tag())).collect(java.util.stream.Collectors.joining(", "));
                source.sendSuccess(() -> Component.translatable("saodg.reward.preview", payload.choice(), items, payload.dungeonXp(), payload.kolDelta())
                        .withStyle(style -> style.withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.SUGGEST_COMMAND,
                                "/saodg claim " + operation.id() + " " + payload.choice() + " " + operation.revision()))), false);
            }
        }
    }
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> experienceCommand(String name) {
        return Commands.literal(name).executes(c -> execute(c, ctx -> showNativeExperience(ctx.getSource(), false, false)))
                .then(Commands.literal("retry").executes(c -> execute(c, ctx -> showNativeExperience(ctx.getSource(), true, false))))
                .then(Commands.literal("details").executes(c -> execute(c, ctx -> showNativeExperience(ctx.getSource(), false, true))));
    }
    private static void showNativeExperience(CommandSourceStack source, boolean retry, boolean details) throws Exception {
        var player = source.getPlayerOrException(); var service = InstanceService.require(source.getServer()).nativeExperience();
        if (service == null || !service.healthy()) { throw new IllegalStateException("saodg.native_xp.unavailable"); }
        if (retry) { service.reconcile(player); }
        source.sendSuccess(() -> Component.translatable("saodg.native_xp.explanation"), false);
        source.sendSuccess(() -> Component.translatable("saodg.native_xp.pending_count", service.pending(player.getUUID())), false);
        String reason = service.pendingReason(player);
        source.sendSuccess(() -> Component.translatable(reason), false);
        if (service.pending(player.getUUID()) > 0) {
            source.sendSuccess(() -> Component.translatable("saodg.native_xp.auto_help"), false);
            if (reason.equals("saodg.native_xp.automatic")) {
                source.sendSuccess(() -> Component.translatable("saodg.native_xp.check_now").withStyle(style -> style
                        .withColor(net.minecraft.ChatFormatting.AQUA)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, "/saodg exp retry"))), false);
            }
            if (!details) { source.sendSuccess(() -> Component.translatable("saodg.native_xp.details_help").withStyle(style -> style
                    .withColor(net.minecraft.ChatFormatting.GRAY)
                    .withClickEvent(new net.minecraft.network.chat.ClickEvent(net.minecraft.network.chat.ClickEvent.Action.RUN_COMMAND, "/saodg exp details"))), false); }
        }
        if (details) {
            for (var entry : service.pendingEntries(player.getUUID()).stream().limit(10).toList()) {
                source.sendSuccess(() -> Component.translatable("saodg.native_xp.entry", entry.id.toString(),
                        cn.saodg.domain.reward.CompletionExperience.TYPE.equals(entry.type) ? Component.translatable(entry.name) : Component.literal(entry.name), entry.amount,
                        Component.translatable("saodg.native_xp.state." + entry.state.name().toLowerCase(java.util.Locale.ROOT))), false);
            }
        }
    }
    private static void showItemReturns(CommandSourceStack source, boolean retry) throws Exception {
        var player = source.getPlayerOrException(); var service = InstanceService.require(source.getServer()).itemReturns();
        if (service == null || !service.healthy()) { throw new IllegalStateException("saodg.item_return.unavailable"); }
        if (retry) { service.reconcile(player); }
        if (service.receiptConflict(player.getUUID())) { throw new IllegalStateException("saodg.item_return.conflict"); }
        int count = service.pending(player.getUUID());
        source.sendSuccess(() -> Component.translatable("saodg.item_return.pending_count", count), false);
        for (var entry : service.pendingEntries(player.getUUID()).stream().limit(10).toList()) {
            source.sendSuccess(() -> Component.translatable("saodg.item_return.entry", entry.id.toString(), entry.item().getString("id"),
                    Component.translatable("saodg.item_return.state." + entry.state.name().toLowerCase(java.util.Locale.ROOT))), false);
        }
    }
    private static InstanceService runtime(CommandContext<CommandSourceStack> context) { return InstanceService.require(context.getSource().getServer()); }
    private static int execute(CommandContext<CommandSourceStack> context, Action action) {
        try { action.execute(context); return 1; }
        catch (Exception error) {
            String key = error.getMessage();
            if (key == null || !key.startsWith("saodg.")) { key = "saodg.error.request"; }
            context.getSource().sendFailure(Component.translatable(key));
            Saodg.LOGGER.debug("SAODG command rejected", error);
            return 0;
        }
    }

    private SaodgCommands() {}
}
