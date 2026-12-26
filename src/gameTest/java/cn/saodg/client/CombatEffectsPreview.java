package cn.saodg.client;

import cn.saodg.domain.encounter.AttackZone;
import cn.saodg.domain.encounter.SentinelCharge;
import cn.saodg.platform.forge.CombatEffects;
import cn.saodg.platform.forge.SaodgRegistries;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import cn.saodg.platform.forge.network.CombatEffect;
import cn.saodg.platform.forge.network.CombatEffect.Kind;
import cn.saodg.platform.forge.network.CombatEffect.Style;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Opt-in only: plays effects on a small stage, photographs them and exits. Scenes: combat (night, stone), bright (noon on
 * quartz, sand and snow, with clouds), poses (close-ups of attacking enemies), loot (chests, key, portals, locators) and
 * first or first-bright (what a player sees who stands in the middle of it and is struck), block or block-bright (the same behind
 * a raised shield, from inside and outside), levels or levels-bright (one crowded fight at each effect quality, with what it costs).
 * Cuts and cuts-bright record sweep and cleave at 60 fps from both angles. Frame 036 sends the impact.
 * With {@code saodg.combatEffectsPlain} everything is drawn the way it is under a shader pack.
 */
@Mod.EventBusSubscriber(modid = "saodg", value = Dist.CLIENT)
public final class CombatEffectsPreview {
    private static final int FLOOR = -60;
    private static final String SCENE = System.getProperty("saodg.combatEffectsScene", "combat");
    private static final boolean BRIGHT = SCENE.endsWith("bright"), FIRST = SCENE.startsWith("first") || SCENE.startsWith("block") || SCENE.startsWith("cuts");
    private static boolean locators;
    private record Step(int tick, Runnable server, String shot) {}
    private static final List<Step> STEPS = new ArrayList<>();
    private static final Map<String, Entity> ACTORS = new HashMap<>();
    private record Windup(CombatEffect cue, int start) {}
    private static final Map<String, Windup> CUES = new HashMap<>();
    private static int stage, waiting, ticks, next;
    private static ServerPlayer player;

    @SubscribeEvent public static void client(TickEvent.ClientTickEvent event) {
        String output = System.getProperty("saodg.combatEffectsPreview"); if (output == null || event.phase != TickEvent.Phase.END) { return; }
        var client = Minecraft.getInstance();
        try {
            // A fresh run directory opens on the first-launch screen and would wait there forever.
            if (stage == 0 && client.screen instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen) { client.options.onboardAccessibility = false; client.setScreen(new TitleScreen()); return; }
            if (stage == 0 && client.screen instanceof TitleScreen && client.getOverlay() == null) {
                stage = 1; client.options.hideGui = !FIRST; client.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE); client.options.gamma().set(.6); client.options.pauseOnLostFocus = false; client.options.bobView().set(false); client.options.fov().set(70);
                client.options.renderDistance().set(5); client.options.cloudStatus().set(BRIGHT ? net.minecraft.client.CloudStatus.FANCY : net.minecraft.client.CloudStatus.OFF);
                ShaderPacks.forced = Boolean.getBoolean("saodg.combatEffectsPlain"); if (Boolean.getBoolean("saodg.combatEffectsFabulous")) { client.options.graphicsMode().set(net.minecraft.client.GraphicsStatus.FABULOUS); client.levelRenderer.allChanged(); }
                // A slime spawned while the world was loading can reach the camera player during a survival take.
                var rules = new GameRules();
                rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
                client.createWorldOpenFlows().createFreshLevel("combat-effects-" + System.currentTimeMillis(),
                        new LevelSettings("combat effects", GameType.CREATIVE, false, Difficulty.NORMAL, true, rules, WorldDataConfiguration.DEFAULT), new WorldOptions(1, false, false),
                        access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
            }
            if (stage == 1 && client.level != null && client.player != null && client.screen == null && ++waiting == 60) {
                for (String choice : System.getProperty("saodg.combatEffectsSwitches", "").split(",")) {
                    if (!choice.isBlank()) { client.player.getPersistentData().putInt(choice.split("=")[0], choice.contains("=") ? Integer.parseInt(choice.split("=")[1]) : 1); }
                }
                var server = client.getSingleplayerServer(); switch (SCENE) { case "cuts", "cuts-bright" -> cuts(client); case "loot" -> loot(); case "poses" -> poses(); case "first", "first-bright" -> first(); case "block", "block-bright" -> block(); case "levels", "levels-bright" -> levels(); default -> script(); } stage = 2;
                server.execute(() -> { player = server.getPlayerList().getPlayers().get(0); build(player.serverLevel()); stage = 3; });
            }
            if (stage != 3) { return; }
            ticks++;
            // Use the script clock even when software rendering takes longer than a server tick.
            if (!CUES.isEmpty()) { client.getSingleplayerServer().submit(CombatEffectsPreview::repeatWindups).join(); }
            while (next < STEPS.size() && STEPS.get(next).tick() <= ticks) {
                var step = STEPS.get(next++);
                if (step.server() != null) { client.getSingleplayerServer().submit(step.server()).join(); continue; }
                var directory = Path.of(output); Files.createDirectories(directory);
                try (var image = Screenshot.takeScreenshot(client.getMainRenderTarget())) { image.writeToFile(directory.resolve(step.shot() + ".png")); }
            }
            if (next >= STEPS.size()) { client.stop(); stage = 4; }
        } catch (Exception error) { cn.saodg.bootstrap.Saodg.LOGGER.error("Combat effects preview failed", error); client.stop(); stage = 4; }
    }

    private static FilmClock film;
    private static long frame;
    private static float pace = 50;
    /**
     * Slows the client's clock to what this machine can draw, so every tick is on screen before it is photographed. A
     * software renderer would otherwise run several ticks per frame and the pictures would show the wrong moment.
     */
    @SubscribeEvent public static void pace(TickEvent.RenderTickEvent event) {
        if (stage != 3 || event.phase != TickEvent.Phase.END) { return; }
        if (film != null) {
            try { film.save(Minecraft.getInstance()); }
            catch (java.io.IOException error) { throw new java.io.UncheckedIOException(error); }
            return;
        }
        long now = System.nanoTime(); float took = Math.min(1500, (now - frame) / 1.0E6F); frame = now; pace += (Math.max(50, took * 2.5F) - pace) * .3F;
        try {
            var timer = Minecraft.class.getDeclaredField("timer"); timer.setAccessible(true); var rate = net.minecraft.client.Timer.class.getDeclaredField("msPerTick"); rate.setAccessible(true);
            rate.setFloat(timer.get(Minecraft.getInstance()), pace);
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }
    private static void build(ServerLevel level) {
        level.setDayTime(BRIGHT ? 5000 : 18000); level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer()); level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        for (int x = -26; x <= 26; x++) { for (int z = -26; z <= 26; z++) {
            int pick = Math.floorMod(x * 7 + z * 13 + x * z, 11);
            level.setBlock(new BlockPos(x, FLOOR - 1, z), BRIGHT ? (x < -2 ? Blocks.SMOOTH_QUARTZ : x < 3 ? Blocks.SAND : Blocks.SNOW_BLOCK).defaultBlockState() : (pick == 0 ? Blocks.CRACKED_STONE_BRICKS : pick == 1 ? Blocks.MOSSY_STONE_BRICKS : pick < 5 ? Blocks.POLISHED_ANDESITE : Blocks.STONE_BRICKS).defaultBlockState(), 2);
        } }
        // Steps, a slab strip and a ledge inside the zones prove the decals follow real floors.
        for (int z = 2; z <= 6; z++) { level.setBlock(new BlockPos(3, FLOOR, z), Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, net.minecraft.core.Direction.EAST), 2);
            for (int x = 4; x <= 6; x++) { level.setBlock(new BlockPos(x, FLOOR, z), Blocks.STONE_BRICKS.defaultBlockState(), 2); } }
        for (int x = -6; x <= -4; x++) { level.setBlock(new BlockPos(x, FLOOR, 5), Blocks.SMOOTH_STONE_SLAB.defaultBlockState(), 2); }
        for (int side = -1; side <= 1; side += 2) { for (int z = -12; z <= 12; z += 8) { for (int y = 0; y < 5; y++) { level.setBlock(new BlockPos(side * 11, FLOOR + y, z), Blocks.CHISELED_STONE_BRICKS.defaultBlockState(), 2); }
            level.setBlock(new BlockPos(side * 11, FLOOR + 5, z), Blocks.SOUL_LANTERN.defaultBlockState(), 2); level.setBlock(new BlockPos(side * 9, FLOOR, z), Blocks.LANTERN.defaultBlockState(), 2); } }
        player.setGameMode(GameType.SPECTATOR);
    }
    private static void actor(String name, EntityType<? extends DungeonEnemy> type, double x, double z, float yaw) {
        var level = player.serverLevel(); var enemy = type.create(level); enemy.moveTo(x, FLOOR, z, yaw, 0); enemy.setYBodyRot(yaw); enemy.setYHeadRot(yaw); enemy.setNoAi(true); enemy.setSilent(true);
        level.addFreshEntity(enemy); ACTORS.put(name, enemy);
    }
    private static void clear() { ACTORS.values().forEach(Entity::discard); ACTORS.clear(); }
    private static void camera(double x, double y, double z, double lookX, double lookY, double lookZ) {
        double dx = lookX - x, dy = lookY - y, dz = lookZ - z;
        player.connection.teleport(x, FLOOR + y - player.getEyeHeight(), z, (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90), (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
    }
    /** Synced state drives the poses; the cue alone would leave the attacker standing still. */
    private static void state(String actor, int role, int state) { ((DungeonEnemy) ACTORS.get(actor)).combatPresentation(role, state); }
    private static void attack(int attack) { ((DungeonEnemy) ACTORS.get("boss")).sentinelPresentation(2, attack); }
    private static void windup(String name, String actor, Style style, AttackZone zone, Vec3 center, Vec3 facing, int duration, int elapsed) {
        var unit = facing.normalize(); var cue = new CombatEffect(Kind.WINDUP, style, CombatEffects.nextId(), ACTORS.get(actor).getId(), center, (float) unit.x, (float) unit.z, zone, duration, elapsed);
        CUES.put(name, new Windup(cue, ticks - elapsed)); CombatEffects.send(List.of(player), cue);
    }
    /** Production sends fresh progress throughout the windup. A single cue stalls after eight ticks. */
    private static void repeatWindups() {
        CUES.values().forEach(windup -> {
            var cue = windup.cue();
            int elapsed = ticks - windup.start();
            if (elapsed < cue.duration()) { CombatEffects.send(List.of(player), cue.at(elapsed)); }
        });
    }
    private static void end(String name, Kind kind, int duration) {
        CombatEffects.send(List.of(player), CUES.remove(name).cue().as(kind, duration));
    }
    /** Like SentinelCombatService, take the first step on the impact tick. The first-person target stands six blocks away. */
    private static void charge(int impact, boolean hitPlayer) {
        for (int i = 1; i <= 12; i++) {
            double from = 9 * SentinelCharge.covered((i - 1) / 12D);
            double to = 9 * SentinelCharge.covered(i / 12D);
            at(impact + i - 1, () -> {
                ACTORS.get("boss").setPos(0, FLOOR, to);
                if (hitPlayer && from < 6 && to >= 6) { strike("boss"); }
            });
        }
        at(impact + 12, () -> attack(4));
    }
    private static void burst(String actor, Kind kind, Style style, double radius, int duration) {
        var entity = ACTORS.get(actor); CombatEffects.send(List.of(player), new CombatEffect(kind, style, CombatEffects.nextId(), entity.getId(), entity.position(), 0, 1, AttackZone.circle(radius), duration, 0));
    }
    private static void at(int tick, Runnable run) { STEPS.add(new Step(tick, run, null)); }
    private static void shot(int tick, String name) { STEPS.add(new Step(tick, null, name)); }
    private static Vec3 floor(double x, double z) { return new Vec3(x, FLOOR, z); }

    /** Film the same attack from inside and outside its cone, including the swing just before contact. */
    private static void cuts(Minecraft client) throws ReflectiveOperationException {
        var timer = Minecraft.class.getDeclaredField("timer");
        timer.setAccessible(true);
        film = new FilmClock();
        timer.set(client, film);
        for (int take = 0; take < 4; take++) {
            boolean boss = take < 2, first = take % 2 == 0;
            int start = 12 + take * 62;
            String name = (boss ? "cleave" : "sweep") + (first ? "-first" : "-side");
            var cone = new AttackZone(AttackZone.Shape.CONE, boss ? 6 : 3.5, boss ? Math.acos(.35) : Math.toRadians(50));
            at(start, () -> {
                clear();
                player.setGameMode(first ? GameType.SURVIVAL : GameType.SPECTATOR);
                player.getInventory().setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
                if (first) { camera(0, 1.62, boss ? 4 : 2.4, 0, boss ? 1.45 : 1.3, 0); }
                else if (boss) { camera(5.4, 3.5, 7.5, 0, 1.2, 2.4); }
                else { camera(3.2, 2.2, 4.6, 0, .95, 1.5); }
                actor("attacker", boss ? SaodgRegistries.SENTINEL.get() : SaodgRegistries.ENEMY.get(), 0, 0, 0);
            });
            at(start + 10, () -> {
                if (boss) { ((DungeonEnemy) ACTORS.get("attacker")).sentinelPresentation(2, 0); }
                else { state("attacker", 0, 1); }
                windup(name, "attacker", boss ? Style.BOSS : Style.HEAVY, cone, floor(0, 0), new Vec3(0, 0, 1), 30, 0);
            });
            at(start + 40, () -> {
                if (boss) { ((DungeonEnemy) ACTORS.get("attacker")).sentinelPresentation(2, 4); }
                else { state("attacker", 0, 2); }
                end(name, Kind.IMPACT, 0);
                if (first) { strike("attacker"); }
            });
        }
        at(12 + 4 * 62, CombatEffectsPreview::clear);
    }

    /** Three samples per game tick even on a software renderer. Skip intermediate frames outside each filmed interval. */
    private static final class FilmClock extends net.minecraft.client.Timer {
        private int part;
        FilmClock() { super(20, 0); }
        @Override public int advanceTime(long now) {
            int samples = recording() ? 3 : 1;
            part = (part + 1) % samples;
            partialTick = part / (float) samples;
            tickDelta = 1F / samples;
            return part == 0 ? 1 : 0;
        }
        private boolean recording() { return ticks >= 12 && (ticks - 12) % 62 >= 28 && (ticks - 12) % 62 < 56; }
        void save(Minecraft client) throws java.io.IOException {
            if (!recording()) { return; }
            int take = (ticks - 12) / 62;
            int index = ((ticks - 12) % 62 - 28) * 3 + part;
            String name = (take < 2 ? "cleave" : "sweep") + (take % 2 == 0 ? "-first" : "-side");
            var directory = Path.of(System.getProperty("saodg.combatEffectsPreview"), name);
            Files.createDirectories(directory);
            try (var image = Screenshot.takeScreenshot(client.getMainRenderTarget())) {
                image.writeToFile(directory.resolve(String.format("%03d.png", index)));
            }
        }
    }

    private static void script() {
        var cone = new AttackZone(AttackZone.Shape.CONE, 3.5, Math.toRadians(50)); var lane = new AttackZone(AttackZone.Shape.LANE, 5, .8); var circle = AttackZone.circle(2.75);
        at(1, () -> camera(0, 7.5, 10.5, 0, 0, 2.2));
        at(20, () -> { actor("vanguard", SaodgRegistries.ENEMY.get(), -5.5, 1, 0); actor("duelist", SaodgRegistries.DUELIST.get(), 0, 1, 0); actor("channeler", SaodgRegistries.CHANNELER.get(), 4.5, -1, 0);
            burst("vanguard", Kind.SPAWN, Style.NORMAL, 1.1, 24); burst("duelist", Kind.SPAWN, Style.STARRED, 1.1, 24); burst("channeler", Kind.SPAWN, Style.NORMAL, 1.1, 24); });
        shot(26, "01-arrival-early"); shot(33, "02-arrival-late");
        at(60, () -> { for (int i = 0; i < 3; i++) { state(new String[] {"vanguard", "duelist", "channeler"}[i], i, 1); } windup("cone", "vanguard", Style.HEAVY, cone, floor(-5.5, 1), new Vec3(0, 0, 1), 40, 0); windup("lane", "duelist", Style.HEAVY, lane, floor(0, 1), new Vec3(0, 0, 1), 40, 0);
            windup("circle", "channeler", Style.INTERRUPTIBLE, circle, floor(4.5, 4.5).add(0, 1, 0), new Vec3(0, 0, 1), 40, 0); });
        shot(74, "03-windup-early"); shot(90, "04-windup-mid"); shot(99, "05-windup-late");
        at(100, () -> { state("vanguard", 0, 2); state("duelist", 1, 2); state("channeler", 2, 3); end("cone", Kind.IMPACT, 0); end("lane", Kind.IMPACT, 0); end("circle", Kind.BREAK, 0); });
        // Several frames per outcome: a slow software renderer can run ahead of the integrated server.
        for (int i = 0; i < 9; i++) { shot(102 + i * 3, "06-outcome-" + (char) ('a' + i)); }
        at(130, () -> camera(0, 1.7, 8, 0, .9, 2));
        at(140, () -> { for (int i = 0; i < 3; i++) { state(new String[] {"vanguard", "duelist", "channeler"}[i], i, 1); } windup("cone", "vanguard", Style.HEAVY, cone, floor(-5.5, 1), new Vec3(1, 0, 1), 40, 0); windup("lane", "duelist", Style.HEAVY, lane, floor(0, 1), new Vec3(0, 0, 1), 40, 0);
            windup("circle", "channeler", Style.INTERRUPTIBLE, circle, floor(4.5, 4.5).add(0, 1, 0), new Vec3(0, 0, 1), 40, 0); });
        shot(168, "09-eye-level"); at(180, () -> { state("vanguard", 0, 3); state("duelist", 1, 3); state("channeler", 2, 2); end("cone", Kind.FADE, 0); end("lane", Kind.FADE, 0); end("circle", Kind.IMPACT, 0); }); shot(184, "10-eye-level-fade");
        at(200, () -> { burst("duelist", Kind.DEFEAT, Style.STARRED, 2.6, 18); ACTORS.remove("duelist").discard(); }); shot(205, "11-starred-defeat");
        at(225, () -> { clear(); camera(0, 8.5, 13, 0, .3, 2.2); });
        at(235, () -> { actor("boss", SaodgRegistries.SENTINEL.get(), 0, 0, 0); burst("boss", Kind.SPAWN, Style.BOSS, 2, 40); }); shot(243, "12-boss-arrival");
        at(290, () -> { attack(0); windup("cleave", "boss", Style.BOSS, new AttackZone(AttackZone.Shape.CONE, 6, Math.acos(.35)), floor(0, 0), new Vec3(0, 0, 1), 30, 0); });
        shot(308, "13-cleave-windup"); at(320, () -> { attack(4); end("cleave", Kind.IMPACT, 0); }); shot(324, "14-cleave-impact");
        at(350, () -> { attack(1); windup("slam", "boss", Style.BOSS, AttackZone.circle(5), floor(0, 4), new Vec3(0, 0, 1), 30, 0); });
        shot(372, "15-slam-windup"); at(380, () -> { attack(4); end("slam", Kind.IMPACT, 0); }); for (int i = 0; i < 12; i++) { shot(382 + i * 3, "16-slam-impact-" + (char) ('a' + i)); }
        // Announced while the dust of the slam still hangs there: from impact-i on, the lane has to stay readable through it.
        at(404, () -> { attack(2); windup("charge", "boss", Style.BOSS, new AttackZone(AttackZone.Shape.LANE, 9, 1.5), floor(0, 0), new Vec3(0, 0, 1), 46, 0); });
        shot(440, "18-charge-windup"); at(450, () -> { attack(3); end("charge", Kind.IMPACT, 12); }); charge(450, false);
        shot(458, "19-charge-dash"); STEPS.sort(java.util.Comparator.comparingInt(Step::tick));
        // A new interface scale throws the main picture away and builds one of the same size: everything after this must still be hidden by blocks.
        at(478, () -> Minecraft.getInstance().execute(Minecraft.getInstance()::resizeDisplay));
        at(480, () -> { ACTORS.get("boss").setPos(0, FLOOR, 0); camera(0, 3.6, 9.5, 0, 1.3, 0); });
        at(490, () -> { ((DungeonEnemy) ACTORS.get("boss")).sentinelPresentation(1, -1); burst("boss", Kind.PHASE, Style.SEAL, 9, 26); }); shot(498, "20-seal-burst"); shot(530, "21-seal-shield");
        at(540, () -> { ((DungeonEnemy) ACTORS.get("boss")).sentinelPresentation(2, -1); burst("boss", Kind.PHASE, Style.RESUME, 10, 26); }); shot(545, "22-shield-breaks");
        at(580, () -> { ((DungeonEnemy) ACTORS.get("boss")).sentinelPresentation(3, -1); burst("boss", Kind.PHASE, Style.ENRAGE, 12, 30); }); shot(587, "23-enrage"); shot(620, "24-enraged-embers");
        at(640, () -> { burst("boss", Kind.DEFEAT, Style.BOSS, 14, 40); ACTORS.remove("boss").discard(); }); shot(646, "25-boss-defeat-early"); shot(658, "26-boss-defeat-late");
        shot(700, "27-clean");
        if (BRIGHT) {
            // Seen from below against the sky: clouds must not cover the upright parts.
            at(702, () -> { actor("boss", SaodgRegistries.SENTINEL.get(), 0, 0, 0); camera(0, 1.2, 6, 0, 9, 0); }); at(712, () -> burst("boss", Kind.DEFEAT, Style.BOSS, 6, 40)); shot(718, "28-against-clouds");
        }
    }
    /** One attacker at a time, close up, with the frames a player reads: raised, held, struck, open and broken. */
    private static void poses() {
        var cone = new AttackZone(AttackZone.Shape.CONE, 3.5, Math.toRadians(50)); var lane = new AttackZone(AttackZone.Shape.LANE, 5, .8); var circle = AttackZone.circle(2.75); String[] names = {"vanguard", "duelist", "channeler"};
        at(1, () -> { player.serverLevel().setDayTime(13000); camera(4.6, 2.1, 5.2, 0, .95, 1.2); });
        for (int role = 0; role < 3; role++) { for (int broken = 0; broken < 2; broken++) {
            int start = 20 + (role * 2 + broken) * 90, kind = role; boolean stopped = broken == 1; String name = names[role], label = (char) ('a' + role) + (stopped ? "-broken-" : "-") + name;
            at(start, () -> { clear(); actor(name, new EntityType[] {SaodgRegistries.ENEMY.get(), SaodgRegistries.DUELIST.get(), SaodgRegistries.CHANNELER.get()}[kind], 0, 0, 0); });
            at(start + 12, () -> { state(name, kind, 1); windup("cue", name, stopped ? Style.INTERRUPTIBLE : Style.HEAVY, kind == 0 ? cone : kind == 1 ? lane : circle, kind == 2 ? floor(0, 3) : floor(0, 0), new Vec3(0, 0, 1), 30, 0); });
            if (!stopped) { shot(start + 16, label + "-1-raise"); shot(start + 36, label + "-2-hold"); }
            at(start + 42, () -> { state(name, kind, stopped ? 3 : 2); end("cue", stopped ? Kind.BREAK : Kind.IMPACT, 0); });
            for (int i = 0; i < 8; i++) { shot(start + 42 + i * 2, label + "-3-end-" + (char) ('a' + i)); } shot(start + 72, label + "-4-open");
        } }
        String[] attacks = {"cleave", "slam", "charge"};
        at(560, () -> camera(6.4, 2.8, 8.2, 0, 1.5, 1.8));
        for (int attack = 0; attack < 3; attack++) {
            int start = 562 + attack * 90, kind = attack; String label = (char) ('d' + attack) + "-" + attacks[attack];
            at(start, () -> { clear(); actor("boss", SaodgRegistries.SENTINEL.get(), 0, 0, 0); });
            at(start + 12, () -> { attack(kind); windup("cue", "boss", Style.BOSS, kind == 0 ? new AttackZone(AttackZone.Shape.CONE, 6, Math.acos(.35)) : kind == 1 ? AttackZone.circle(5) : new AttackZone(AttackZone.Shape.LANE, 9, 1.5), kind == 1 ? floor(0, 3) : floor(0, 0), new Vec3(0, 0, 1), 30, 0); });
            shot(start + 16, label + "-1-raise"); shot(start + 36, label + "-2-hold");
            at(start + 42, () -> { attack(kind == 2 ? 3 : 4); end("cue", Kind.IMPACT, kind == 2 ? 12 : 0); });
            if (kind == 2) { charge(start + 42, false); }
            for (int i = 0; i < 8; i++) { shot(start + 42 + i * 2, label + "-3-end-" + (char) ('a' + i)); } shot(start + 76, label + "-4-open");
        }
        STEPS.sort(java.util.Comparator.comparingInt(Step::tick));
    }
    private static void closing(cn.saodg.platform.forge.entity.DungeonRewardChest chest, long at) {
        try { var field = chest.getClass().getDeclaredField("closeAt"); field.setAccessible(true); field.setLong(chest, at); } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }
    private static void strike(String actor) { player.hurt(player.serverLevel().damageSources().mobAttack((net.minecraft.world.entity.LivingEntity) ACTORS.get(actor)), 1); }
    /** Through the eyes of whoever is hit: slam, cleave, charge and an ordinary sweep, each with real damage so the camera answers it. */
    private static void first() {
        at(1, () -> { player.setGameMode(GameType.SURVIVAL); player.getInventory().setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SWORD)); camera(0, 1.62, 4, 0, 1.45, 0); });
        at(20, () -> actor("boss", SaodgRegistries.SENTINEL.get(), 0, 0, 0));
        at(30, () -> { attack(1); windup("slam", "boss", Style.BOSS, AttackZone.circle(5), floor(0, 4), new Vec3(0, 0, 1), 30, 0); }); shot(46, "01-slam-windup"); shot(58, "02-slam-due");
        at(60, () -> { attack(4); end("slam", Kind.IMPACT, 0); strike("boss"); }); for (int i = 0; i < 8; i++) { shot(61 + i, "03-slam-" + (char) ('a' + i)); } for (int i = 0; i < 6; i++) { shot(70 + i * 3, "03-slam-" + (char) ('i' + i)); }
        at(120, () -> { camera(0, 1.62, 4, 0, 1.45, 0); attack(0); windup("cleave", "boss", Style.BOSS, new AttackZone(AttackZone.Shape.CONE, 6, Math.acos(.35)), floor(0, 0), new Vec3(0, 0, 1), 30, 0); }); shot(146, "04-cleave-windup");
        at(150, () -> { attack(4); end("cleave", Kind.IMPACT, 0); strike("boss"); }); for (int i = 0; i < 6; i++) { shot(151 + i * 2, "05-cleave-" + (char) ('a' + i)); }
        at(200, () -> { camera(0, 1.62, 6, 0, 1.45, 0); attack(2); windup("charge", "boss", Style.BOSS, new AttackZone(AttackZone.Shape.LANE, 9, 1.5), floor(0, 0), new Vec3(0, 0, 1), 46, 0); }); shot(240, "06-charge-windup");
        at(246, () -> { attack(3); end("charge", Kind.IMPACT, 12); }); charge(246, true); for (int i = 0; i < 9; i++) { shot(249 + i * 2, "07-charge-" + (char) ('a' + i)); }
        at(290, () -> { clear(); camera(0, 1.62, 2.4, 0, 1.3, 0); actor("vanguard", SaodgRegistries.ENEMY.get(), 0, 0, 0); });
        at(300, () -> { state("vanguard", 0, 1); windup("sweep", "vanguard", Style.HEAVY, new AttackZone(AttackZone.Shape.CONE, 3.5, Math.toRadians(50)), floor(0, 0), new Vec3(0, 0, 1), 30, 0); }); shot(324, "08-sweep-windup");
        at(330, () -> { state("vanguard", 0, 2); end("sweep", Kind.IMPACT, 0); strike("vanguard"); }); for (int i = 0; i < 7; i++) { shot(331 + i * 2, "09-sweep-" + (char) ('a' + i)); }
        STEPS.sort(java.util.Comparator.comparingInt(Step::tick));
    }
    /** Two blows into a raised shield: an ordinary sweep and a boss slam, each once from inside and once from outside. */
    private static void block() {
        var client = Minecraft.getInstance(); var sweep = new AttackZone(AttackZone.Shape.CONE, 3.5, Math.toRadians(50));
        at(1, () -> { player.setGameMode(GameType.SURVIVAL); player.getInventory().setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SWORD)); player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SHIELD)); camera(0, 1.62, 2.3, 0, 1.35, 0); });
        for (int turn = 0; turn < 4; turn++) {
            int from = 20 + turn * 80; boolean outside = turn % 2 == 1, boss = turn > 1; String name = (turn + 1) + (boss ? "-slam-" : "-sweep-") + (outside ? "outside-" : "inside-");
            at(from, () -> { clear(); player.setHealth(player.getMaxHealth()); com.google.common.collect.Lists.newArrayList(player.serverLevel().getAllEntities()).forEach(stray -> { if (stray instanceof net.minecraft.world.entity.Mob) { stray.discard(); } }); client.options.setCameraType(outside ? net.minecraft.client.CameraType.THIRD_PERSON_BACK : net.minecraft.client.CameraType.FIRST_PERSON); client.options.keyUse.setDown(true);
                double z = boss ? 3 : 2.3; if (outside) { camera(0, 1.62, z, -z * 1.35, 1.0, 0); } else { camera(0, 1.62, z, 0, boss ? 1.7 : 1.35, 0); }
                actor("attacker", boss ? SaodgRegistries.SENTINEL.get() : SaodgRegistries.ENEMY.get(), 0, 0, 0); });
            at(from + 20, () -> { if (boss) { ((DungeonEnemy) ACTORS.get("attacker")).sentinelPresentation(2, 1); windup("blow", "attacker", Style.BOSS, AttackZone.circle(5), floor(0, 0), new Vec3(0, 0, 1), 20, 0); }
                else { state("attacker", 0, 1); windup("blow", "attacker", Style.HEAVY, sweep, floor(0, 0), new Vec3(0, 0, 1), 20, 0); } });
            shot(from + 38, name + "0");
            at(from + 40, () -> { if (boss) { ((DungeonEnemy) ACTORS.get("attacker")).sentinelPresentation(2, 4); } else { state("attacker", 0, 2); } end("blow", Kind.IMPACT, 0); guarded("attacker", boss ? Style.BOSS : Style.HEAVY); });
            for (int i = 1; i <= 12; i++) { shot(from + 40 + (i < 8 ? i : i * 2 - 7), name + (char) ('a' + i - 1)); }
        }
        STEPS.sort(java.util.Comparator.comparingInt(Step::tick));
    }
    /** The same calls the attacks themselves make, so the picture also proves that the shield really stopped the blow. */
    private static void guarded(String attacker, Style style) {
        try {
            var type = Class.forName("cn.saodg.application.GuardedBlow"); var body = (net.minecraft.world.entity.LivingEntity) ACTORS.get(attacker); player.invulnerableTime = 0;
            var strike = type.getDeclaredMethod("strike", net.minecraft.world.entity.LivingEntity.class, ServerPlayer.class, float.class); strike.setAccessible(true); var outcome = String.valueOf(strike.invoke(null, body, player, 6F));
            if (!outcome.equals("BLOCKED")) { cn.saodg.bootstrap.Saodg.LOGGER.error("Combat effects preview failed: the raised shield returned {}", outcome); return; }
            var show = type.getDeclaredMethod("show", List.class, net.minecraft.world.entity.LivingEntity.class, ServerPlayer.class, Style.class); show.setAccessible(true); show.invoke(null, List.of(player), body, player, style);
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }
    /** The most crowded moment there is, once at each effect quality: a boss and three others strike together and the next attack is already announced. */
    private static void levels() {
        var cone = new AttackZone(AttackZone.Shape.CONE, 3.5, Math.toRadians(50)); var lane = new AttackZone(AttackZone.Shape.LANE, 5, .8); String[] names = {"0-light", "1-good", "2-maximum"};
        at(1, () -> camera(0, 5.2, 12, 0, .6, 2)); double z = BRIGHT ? 0 : 1;
        for (int turn = 0; turn < 3; turn++) {
            int level = 2 - turn, from = 20 + turn * 180; String name = names[level];
            at(from, () -> { clear(); Minecraft.getInstance().execute(() -> Minecraft.getInstance().player.getPersistentData().putInt("sao_fx_quality", level));
                actor("boss", SaodgRegistries.SENTINEL.get(), 0, 0, 0); actor("vanguard", SaodgRegistries.ENEMY.get(), -6.5, z, 0); actor("duelist", SaodgRegistries.DUELIST.get(), 7, z, 0); actor("channeler", SaodgRegistries.CHANNELER.get(), 3.6, -3, 0); });
            at(from + 20, () -> { ((DungeonEnemy) ACTORS.get("boss")).sentinelPresentation(3, 1); state("vanguard", 0, 1); state("duelist", 1, 1); state("channeler", 2, 1); windup("slam", "boss", Style.BOSS, AttackZone.circle(5), floor(0, 4), new Vec3(0, 0, 1), 30, 0);
                windup("cone", "vanguard", Style.HEAVY, cone, floor(-6.5, z), new Vec3(0, 0, 1), 30, 0); windup("lane", "duelist", Style.HEAVY, lane, floor(7, z), new Vec3(0, 0, 1), 30, 0); windup("cast", "channeler", Style.INTERRUPTIBLE, AttackZone.circle(2.4), floor(3.6, -5), new Vec3(0, 0, 1), 60, 0); });
            shot(from + 46, name + "-a-warning");
            at(from + 50, () -> { ((DungeonEnemy) ACTORS.get("boss")).sentinelPresentation(3, 4); state("vanguard", 0, 2); state("duelist", 1, 2); for (String cue : new String[] {"slam", "cone", "lane"}) { end(cue, Kind.IMPACT, 0); }
                CombatEffects.send(List.of(player), new CombatEffect(Kind.BLOCK, Style.BOSS, CombatEffects.nextId(), ACTORS.get("boss").getId(), floor(2.2, 5.5).add(0, CombatEffect.GUARD_HEIGHT, 0), 0, 1, AttackZone.circle(1), 0, 0)); });
            for (int i = 0; i < 4; i++) { shot(from + 52 + i * 2, name + "-b-hit-" + (char) ('a' + i)); }
            at(from + 60, () -> windup("charge", "boss", Style.BOSS, new AttackZone(AttackZone.Shape.LANE, 9, 1.5), floor(0, 0), new Vec3(0, 0, 1), 46, 0));
            at(from + 80, () -> { state("channeler", 2, 3); end("cast", Kind.FADE, 0); });
            shot(from + 66, name + "-c-next"); shot(from + 80, name + "-d-settled"); shot(from + 98, name + "-e-cooled");
            at(from + 51, () -> measured = name); at(from + 78, () -> report());
            at(from + 106, () -> end("charge", Kind.FADE, 0)); at(from + 110, () -> ((DungeonEnemy) ACTORS.get("boss")).sentinelPresentation(1, -1)); shot(from + 140, name + "-f-shield");
        }
        STEPS.sort(java.util.Comparator.comparingInt(Step::tick));
    }
    private static volatile String measured;
    private static final List<double[]> COSTS = new ArrayList<>();
    private static long began;
    /** Averages over the crowded second. Drawing time is what the render thread needs to build and hand over the effects; the second value waits until everything is on the picture. */
    private static synchronized void report() {
        double[] sum = new double[6], most = new double[6]; for (var cost : COSTS) { for (int i = 0; i < 6; i++) { sum[i] += cost[i]; most[i] = Math.max(most[i], cost[i]); } } int frames = Math.max(1, COSTS.size());
        cn.saodg.bootstrap.Saodg.LOGGER.info("LEVEL {} frames {} | quads {} most {} | clouds {} most {} | debris {} most {} | drawing {} ms most {} | with rasterizing {} ms most {} | offscreen megapixels {}", measured, COSTS.size(), Math.round(sum[0] / frames), Math.round(most[0]), Math.round(sum[1] / frames), Math.round(most[1]), Math.round(sum[2] / frames), Math.round(most[2]),
                String.format("%.2f", sum[3] / frames), String.format("%.2f", most[3]), String.format("%.1f", sum[4] / frames), String.format("%.1f", most[4]), String.format("%.2f", sum[5] / frames));
        measured = null; COSTS.clear();
    }
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.HIGHEST) public static void before(net.minecraftforge.client.event.RenderLevelStageEvent event) {
        if (measured != null && event.getStage() == net.minecraftforge.client.event.RenderLevelStageEvent.Stage.AFTER_LEVEL) { org.lwjgl.opengl.GL11.glFinish(); began = System.nanoTime(); }
    }
    @SubscribeEvent(priority = net.minecraftforge.eventbus.api.EventPriority.LOWEST) public static void after(net.minecraftforge.client.event.RenderLevelStageEvent event) {
        if (measured == null || began == 0 || event.getStage() != net.minecraftforge.client.event.RenderLevelStageEvent.Stage.AFTER_LEVEL) { return; }
        // Warnings are drawn by a listener of the same priority, so they count only when it ran first; that is the case because it was loaded first.
        long drawn = System.nanoTime(); org.lwjgl.opengl.GL11.glFinish(); long done = System.nanoTime();
        try {
            var cues = Class.forName("cn.saodg.client.combat.CombatEffectsClient").getDeclaredField("CUES"); cues.setAccessible(true); int clouds = 0;
            for (var cue : ((Map<?, ?>) cues.get(null)).values()) { var dust = cue.getClass().getDeclaredField("dust"); dust.setAccessible(true); clouds += ((List<?>) dust.get(cue)).size(); }
            var debris = Class.forName("cn.saodg.client.combat.BlastChip").getDeclaredField("ALIVE"); debris.setAccessible(true);
            synchronized (CombatEffectsPreview.class) { COSTS.add(new double[] {LightBrush.quads(), clouds, ((List<?>) debris.get(null)).size(), (drawn - began) / 1.0E6, (done - began) / 1.0E6, GlowPass.pixels() / 1.0E6}); }
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
        began = 0;
    }
    @SubscribeEvent public static void locators(net.minecraftforge.client.event.RenderLevelStageEvent event) {
        if (!locators) { return; } var matrix = WorldStage.begin(event); if (matrix == null) { return; }
        var boxes = new ArrayList<net.minecraft.world.phys.AABB>();
        for (double[] at : new double[][] {{-4, 2}, {0, -2}, {4, -8}, {9, -40}, {-30, -160}}) { boxes.add(new net.minecraft.world.phys.AABB(at[0] - .3, FLOOR, at[1] - .3, at[0] + .3, FLOOR + 1.95, at[1] + .3)); }
        var pose = new com.mojang.blaze3d.vertex.PoseStack(); pose.mulPoseMatrix(matrix); EnemyHighlightOverlay.brackets(pose.last(), event.getCamera().getPosition(), boxes);
    }
    private static <T extends Entity> T place(String name, EntityType<T> type, double x, double z) {
        var level = player.serverLevel(); var entity = type.create(level); entity.moveTo(x, FLOOR, z, 0, 0); level.addFreshEntity(entity); ACTORS.put(name, entity); return entity;
    }
    private static void loot() {
        var tiers = cn.saodg.platform.forge.block.RewardChestTier.values();
        at(1, () -> camera(0, 6, 9.5, 0, .4, -1.5));
        at(20, () -> { for (var tier : tiers) {
            var chest = SaodgRegistries.REWARD_CHEST_ENTITY.get().create(player.serverLevel()); chest.bind(java.util.UUID.randomUUID(), tier); chest.moveTo((tier.ordinal() - 2) * 4, FLOOR, -2, 0, 0);
            player.serverLevel().addFreshEntity(chest); ACTORS.put(tier.getSerializedName(), chest);
            try {
                var reveal = cn.saodg.platform.forge.RewardChestScene.class.getDeclaredMethod("reveal", ServerLevel.class, Vec3.class, cn.saodg.platform.forge.block.RewardChestTier.class);
                reveal.setAccessible(true); reveal.invoke(null, player.serverLevel(), chest.position(), tier);
            } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
        } });
        shot(25, "01-chests-arrive"); shot(32, "02-chests-settle"); shot(75, "03-chests-idle");
        // The film runs slower than the server, which would close the lids after a few frames.
        at(80, () -> { for (var tier : tiers) { var chest = (cn.saodg.platform.forge.entity.DungeonRewardChest) ACTORS.get(tier.getSerializedName()); chest.showOpen(); closing(chest, Long.MAX_VALUE); } });
        at(112, () -> { for (var tier : tiers) { closing((cn.saodg.platform.forge.entity.DungeonRewardChest) ACTORS.get(tier.getSerializedName()), 0); } });
        int[] moments = {81, 82, 83, 84, 85, 86, 88, 90, 93, 97, 102, 110}; for (int i = 0; i < moments.length; i++) { shot(moments[i], "04-chests-open-" + (char) ('a' + i)); }
        // From where a player stands who opens one.
        at(116, () -> camera(8, 1.62, 1.6, 8, .9, -2)); at(123, () -> { var chest = (cn.saodg.platform.forge.entity.DungeonRewardChest) ACTORS.get(tiers[tiers.length - 1].getSerializedName()); chest.showOpen(); closing(chest, Long.MAX_VALUE); });
        int[] near = {124, 125, 127, 130}; for (int i = 0; i < near.length; i++) { shot(near[i], "05-chest-near-" + (char) ('a' + i)); }
        at(132, () -> camera(0, 1.7, 4.5, 0, .7, -2)); shot(141, "06-chests-eye-level");
        at(142, () -> { clear(); camera(0, 2.4, 5, 0, .9, 0); });
        at(185, () -> { place("key", SaodgRegistries.DUNGEON_KEY.get(), 0, 0); place("marker-a", SaodgRegistries.MARKER.get(), -2, 0); place("marker-b", SaodgRegistries.MARKER.get(), 2, 0); });
        shot(193, "07-key-rise"); shot(200, "08-key-and-markers");
        at(205, () -> { clear(); for (int x = 0; x < 4; x++) { for (int y = 0; y < 4; y++) { player.serverLevel().setBlock(new BlockPos(x - 5, FLOOR + y, -1), SaodgRegistries.BLOOD_PORTAL.get().defaultBlockState(), 2); player.serverLevel().setBlock(new BlockPos(x + 1, FLOOR + y, -1), SaodgRegistries.EXIT_PORTAL.get().defaultBlockState(), 2); } } });
        shot(260, "09-portals"); shot(266, "09-portals-later");
        // The real sizes: a doorway of two by three and the pointed victory gate, five wide and eight high.
        // Moved well before the blocks change: vanilla re-sorts translucent quads after a camera jump, and a re-sort that overtakes a rebuild draws too few.
        at(268, () -> camera(0, 3, 9.5, 0, 3.2, -1));
        at(280, () -> { var level = player.serverLevel(); for (int x = -5; x <= 4; x++) { for (int y = 0; y < 4; y++) { level.setBlock(new BlockPos(x, FLOOR + y, -1), Blocks.AIR.defaultBlockState(), 2); } }
            for (int x = -5; x <= -2; x++) { for (int y = 0; y < 4; y++) { boolean gap = (x == -4 || x == -3) && y < 3; level.setBlock(new BlockPos(x, FLOOR + y, -1), gap ? SaodgRegistries.BLOOD_PORTAL.get().defaultBlockState() : Blocks.DEEPSLATE_BRICKS.defaultBlockState(), 2); } }
            for (int x = -2; x <= 2; x++) { for (int y = 0; y < 8 - Math.abs(x); y++) { level.setBlock(new BlockPos(x + 3, FLOOR + y, -2), SaodgRegistries.EXIT_PORTAL.get().defaultBlockState(), 2); } } });
        shot(320, "09-portals-real");
        // Walking past and up to it: the sheets behind the frame have to slide against each other.
        at(322, () -> camera(-6.4, 1.7, 2.6, -3, 1.5, -.5)); shot(334, "09-portals-walk-a"); at(335, () -> camera(-4.6, 1.7, 2.6, -3, 1.5, -.5)); shot(345, "09-portals-walk-b"); at(346, () -> camera(-3.3, 1.62, 1.1, -3, 1.5, -.5)); shot(356, "09-portals-close");
        at(360, () -> { for (int x = -5; x <= 5; x++) { for (int y = 0; y < 8; y++) { for (int z = -2; z < 0; z++) { player.serverLevel().setBlock(new BlockPos(x, FLOOR + y, z), Blocks.AIR.defaultBlockState(), 2); } } } locators = true; camera(0, 3.5, 10, 0, 1, -4); });
        shot(385, "10-locators");
        STEPS.sort(java.util.Comparator.comparingInt(Step::tick));
    }
    private CombatEffectsPreview() {}
}
