package cn.saodg.platform.forge;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.platform.forge.entity.DungeonEnemy;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraftforge.event.entity.EntityAttributeCreationEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class SaodgRegistries {
    public static final DeferredRegister<net.minecraft.world.level.block.Block> BLOCKS = DeferredRegister.create(ForgeRegistries.BLOCKS, Saodg.MOD_ID);
    public static final RegistryObject<net.minecraft.world.level.block.Block> BLOOD_PORTAL = BLOCKS.register("blood_portal", cn.saodg.platform.forge.block.BloodPortalBlock::new);
    public static final RegistryObject<net.minecraft.world.level.block.Block> EXIT_PORTAL = BLOCKS.register("exit_portal", cn.saodg.platform.forge.block.ExitPortalBlock::new);
    public static final RegistryObject<net.minecraft.world.level.block.Block> REWARD_CHEST = BLOCKS.register("reward_chest", cn.saodg.platform.forge.block.RewardChestBlock::new);
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, Saodg.MOD_ID);
    public static final RegistryObject<Item> REWARD_CHEST_ITEM = ITEMS.register("reward_chest", () -> new net.minecraft.world.item.BlockItem(REWARD_CHEST.get(), new Item.Properties()));
    public static final RegistryObject<Item> FINE_CHEST_ITEM = ITEMS.register("reward_chest_fine", () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.UNCOMMON)));
    public static final RegistryObject<Item> TREASURED_CHEST_ITEM = ITEMS.register("reward_chest_treasured", () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final RegistryObject<Item> CRIMSON_CHEST_ITEM = ITEMS.register("reward_chest_crimson", () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC)));
    public static final RegistryObject<Item> AZURE_CHEST_ITEM = ITEMS.register("reward_chest_azure", () -> new Item(new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC)));
    // Authoring items place vanilla markers, so saved structures remain portable.
    public static final RegistryObject<Item> MARKER_SPAWN = marker("marker_spawn", net.minecraft.world.level.block.Blocks.RED_CONCRETE);
    public static final RegistryObject<Item> MARKER_ELITE = marker("marker_elite", net.minecraft.world.level.block.Blocks.ORANGE_CONCRETE);
    public static final RegistryObject<Item> MARKER_BOSS = marker("marker_boss", net.minecraft.world.level.block.Blocks.PURPLE_CONCRETE);
    public static final RegistryObject<Item> MARKER_SECRET = marker("marker_secret", net.minecraft.world.level.block.Blocks.LIME_CONCRETE);
    public static final RegistryObject<Item> MARKER_CONTROL = marker("marker_control", net.minecraft.world.level.block.Blocks.CYAN_CONCRETE);
    public static final RegistryObject<Item> MARKER_ARRIVAL = marker("marker_arrival", net.minecraft.world.level.block.Blocks.BLUE_CONCRETE);
    public static final RegistryObject<Item> MARKER_CLUE = marker("marker_clue", net.minecraft.world.level.block.Blocks.PINK_CONCRETE);
    public static final RegistryObject<Item> MARKER_LOOT = marker("marker_loot", net.minecraft.world.level.block.Blocks.BROWN_CONCRETE);
    private static RegistryObject<Item> marker(String id, net.minecraft.world.level.block.Block block) {
        return ITEMS.register(id, () -> new net.minecraft.world.item.BlockItem(block, new Item.Properties()) {
            @Override public String getDescriptionId() { return "item.saodg." + id; }
            @Override public void registerBlocks(java.util.Map<net.minecraft.world.level.block.Block, Item> map, Item item) { /* Preserve vanilla block-to-item mappings. */ }
            @Override public net.minecraft.world.InteractionResult useOn(net.minecraft.world.item.context.UseOnContext context) {
                if (context.getPlayer() == null || !context.getPlayer().isCreative() || context.getLevel().dimension().equals(InstanceServiceDimension.KEY)) { return net.minecraft.world.InteractionResult.FAIL; }
                return super.useOn(context);
            }
        });
    }
    public static Item rewardChestIcon(String choice) {
        return switch (choice) {
            case "fine" -> FINE_CHEST_ITEM.get(); case "treasured" -> TREASURED_CHEST_ITEM.get();
            case "crimson" -> CRIMSON_CHEST_ITEM.get(); case "azure" -> AZURE_CHEST_ITEM.get();
            default -> REWARD_CHEST_ITEM.get();
        };
    }
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, Saodg.MOD_ID);
    public static final RegistryObject<EntityType<cn.saodg.platform.forge.entity.DungeonMarker>> MARKER = ENTITIES.register("dungeon_marker", () ->
            EntityType.Builder.<cn.saodg.platform.forge.entity.DungeonMarker>of(cn.saodg.platform.forge.entity.DungeonMarker::new, MobCategory.MISC)
                    .sized(.7F, .9F).clientTrackingRange(10).updateInterval(5).noSave().noSummon().fireImmune().build("saodg:dungeon_marker"));
    public static final RegistryObject<EntityType<cn.saodg.platform.forge.entity.DungeonMathNpc>> MATH_NPC = ENTITIES.register("math_npc", () ->
            EntityType.Builder.<cn.saodg.platform.forge.entity.DungeonMathNpc>of(cn.saodg.platform.forge.entity.DungeonMathNpc::new, MobCategory.MISC)
                    .sized(.6F, 1.95F).clientTrackingRange(10).updateInterval(20).fireImmune().noSave().noSummon().build("saodg:math_npc"));
    public static final RegistryObject<EntityType<cn.saodg.platform.forge.entity.DungeonRewardChest>> REWARD_CHEST_ENTITY = ENTITIES.register("reward_chest", () ->
            EntityType.Builder.<cn.saodg.platform.forge.entity.DungeonRewardChest>of(cn.saodg.platform.forge.entity.DungeonRewardChest::new, MobCategory.MISC)
                    .sized(cn.saodg.platform.forge.entity.DungeonRewardChest.WIDTH, cn.saodg.platform.forge.entity.DungeonRewardChest.HEIGHT)
                    .clientTrackingRange(12).updateInterval(20).fireImmune().noSave().noSummon().build("saodg:reward_chest"));
    public static final RegistryObject<Item> RUINS_FRAGMENT = ITEMS.register("ruins_fragment", () -> new BoundMaterialItem(new Item.Properties()));
    public static final RegistryObject<Item> SEAL_CORE = ITEMS.register("seal_core", () -> new BoundMaterialItem(new Item.Properties().rarity(net.minecraft.world.item.Rarity.UNCOMMON)));
    public static final RegistryObject<Item> LEVEL_MEMENTO = ITEMS.register("level_memento", () -> new Item(new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.UNCOMMON)));
    public static final RegistryObject<Item> TRIAL_TOKEN = ITEMS.register("trial_token", () -> new Item(new Item.Properties()));
    public static final RegistryObject<Item> DUNGEON_KEY_ITEM = ITEMS.register("dungeon_key", () -> new Item(new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final RegistryObject<EntityType<cn.saodg.platform.forge.entity.DungeonKey>> DUNGEON_KEY = ENTITIES.register("dungeon_key", () ->
            EntityType.Builder.<cn.saodg.platform.forge.entity.DungeonKey>of(cn.saodg.platform.forge.entity.DungeonKey::new, MobCategory.MISC)
                    .sized(.5F, .5F).clientTrackingRange(8).updateInterval(10).noSave().noSummon().build("saodg:dungeon_key"));
    public static final RegistryObject<EntityType<DungeonEnemy>> DUELIST = enemy("ruins_duelist");
    public static final RegistryObject<EntityType<DungeonEnemy>> CHANNELER = enemy("ruins_channeler");
    public static final RegistryObject<EntityType<cn.saodg.platform.forge.entity.DungeonArcher>> ARCHER = ENTITIES.register("ruins_archer", () ->
            EntityType.Builder.of(cn.saodg.platform.forge.entity.DungeonArcher::new, MobCategory.MONSTER)
                    .sized(.6F, 1.99F).clientTrackingRange(10).build("saodg:ruins_archer"));
    public static final RegistryObject<EntityType<cn.saodg.platform.forge.entity.DungeonBrute>> BRUTE = ENTITIES.register("ruins_brute", () ->
            EntityType.Builder.of(cn.saodg.platform.forge.entity.DungeonBrute::new, MobCategory.MONSTER)
                    .sized(1.95F, 2.2F).clientTrackingRange(10).build("saodg:ruins_brute"));
    private static RegistryObject<EntityType<DungeonEnemy>> enemy(String id) {
        return ENTITIES.register(id, () -> EntityType.Builder.of(DungeonEnemy::new, MobCategory.MONSTER)
                .sized(.6F, 1.95F).clientTrackingRange(8).build("saodg:" + id));
    }
    public static final RegistryObject<EntityType<DungeonEnemy>> ENEMY = ENTITIES.register("ruins_enemy", () ->
            EntityType.Builder.of(DungeonEnemy::new, MobCategory.MONSTER).sized(0.6F, 1.95F)
                    .clientTrackingRange(8).build("saodg:ruins_enemy"));
    public static final RegistryObject<EntityType<DungeonEnemy>> WARDEN = enemy("ruins_warden");
    public static final RegistryObject<EntityType<DungeonEnemy>> END_GOLEM = ENTITIES.register("end_golem", () ->
            EntityType.Builder.of(DungeonEnemy::new, MobCategory.MONSTER).sized(2.4F, 6.0F)
                    .clientTrackingRange(12).fireImmune().build("saodg:end_golem"));
    public static final RegistryObject<EntityType<DungeonEnemy>> SENTINEL = ENTITIES.register("ruin_sentinel", () ->
            EntityType.Builder.of(DungeonEnemy::new, MobCategory.MONSTER).sized(0.9F, 2.4F)
                    .clientTrackingRange(10).build("saodg:ruin_sentinel"));

    public static void register(IEventBus bus) {
        BLOCKS.register(bus); ITEMS.register(bus); ENTITIES.register(bus);
        bus.addListener(SaodgRegistries::attributes);
    }
    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(MATH_NPC.get(), net.minecraft.world.entity.Mob.createMobAttributes()
                .add(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED, 0).build());
        event.put(ARCHER.get(), net.minecraft.world.entity.monster.Skeleton.createAttributes()
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE, 3)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE, 40).build());
        event.put(BRUTE.get(), net.minecraft.world.entity.monster.Ravager.createAttributes().build());
        event.put(WARDEN.get(), DungeonEnemy.createAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR, 12).build());
        event.put(END_GOLEM.get(), DungeonEnemy.createAttributes()
                .add(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH, 240)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE, 14)
                .add(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE, 1).build());
        event.put(ENEMY.get(), DungeonEnemy.createAttributes().build());
        event.put(DUELIST.get(), DungeonEnemy.createAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED, .27).build());
        event.put(CHANNELER.get(), DungeonEnemy.createAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED, .18).build());
        event.put(SENTINEL.get(), DungeonEnemy.createAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE, 1).build());
    }
    private SaodgRegistries() {}
}
