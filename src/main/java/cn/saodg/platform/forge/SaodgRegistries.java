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
    public static final RegistryObject<net.minecraft.world.level.block.Block> REWARD_CHEST = BLOCKS.register("reward_chest", () -> new net.minecraft.world.level.block.Block(
            net.minecraft.world.level.block.state.BlockBehaviour.Properties.of().strength(-1, 3600000).noLootTable()));
    public static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, Saodg.MOD_ID);
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(ForgeRegistries.ENTITY_TYPES, Saodg.MOD_ID);
    public static final RegistryObject<Item> RUINS_FRAGMENT = ITEMS.register("ruins_fragment", () -> new BoundMaterialItem(new Item.Properties()));
    public static final RegistryObject<Item> SEAL_CORE = ITEMS.register("seal_core", () -> new BoundMaterialItem(new Item.Properties().rarity(net.minecraft.world.item.Rarity.UNCOMMON)));
    public static final RegistryObject<Item> TRIAL_TOKEN = ITEMS.register("trial_token", () -> new Item(new Item.Properties()));
    public static final RegistryObject<EntityType<DungeonEnemy>> ENEMY = ENTITIES.register("ruins_enemy", () ->
            EntityType.Builder.of(DungeonEnemy::new, MobCategory.MONSTER).sized(0.6F, 1.95F)
                    .clientTrackingRange(8).build("saodg:ruins_enemy"));
    public static final RegistryObject<EntityType<DungeonEnemy>> SENTINEL = ENTITIES.register("ruin_sentinel", () ->
            EntityType.Builder.of(DungeonEnemy::new, MobCategory.MONSTER).sized(0.9F, 2.4F)
                    .clientTrackingRange(10).build("saodg:ruin_sentinel"));

    public static void register(IEventBus bus) {
        BLOCKS.register(bus); ITEMS.register(bus); ENTITIES.register(bus);
        bus.addListener(SaodgRegistries::attributes);
    }
    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(ENEMY.get(), DungeonEnemy.createAttributes().build());
        event.put(SENTINEL.get(), DungeonEnemy.createAttributes().add(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE, 1).build());
    }
    private SaodgRegistries() {}
}
