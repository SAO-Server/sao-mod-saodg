package cn.saodg;

import cn.saodg.platform.forge.AssetGuard;
import com.mojang.authlib.GameProfile;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegisterEvent;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

@GameTestHolder("saodg_reward_boundary")
@PrefixGameTestTemplate(false)
@Mod.EventBusSubscriber(modid = "saodg", bus = Mod.EventBusSubscriber.Bus.MOD)
public final class InventoryAssetTickGameTest {
    private static final ResourceLocation PROBE_ID = new ResourceLocation("saodg", "asset_tick_probe");
    private static final Map<Player, int[]> CALLS = new IdentityHashMap<>();

    @SubscribeEvent
    public static void registerProbe(RegisterEvent event) {
        event.register(Registries.ITEM, PROBE_ID, () -> new Item(new Item.Properties()) {
            @Override public void inventoryTick(ItemStack stack, Level level, Entity owner, int slot, boolean selected) {
                if (owner instanceof Player player) { count(player, 0); }
            }
            @Override public void onArmorTick(ItemStack stack, Level level, Player owner) { count(owner, 1); }
        });
    }

    private static void count(Player owner, int callback) {
        var calls = CALLS.get(owner);
        if (calls == null) { return; }
        calls[callback]++;
        if (AssetGuard.writing(owner)) { calls[2]++; }
    }

    @GameTest(template = "empty")
    public static void inventoryArmorAndOffhandTicksRespectAssetLease(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var player = new ServerPlayer(server, helper.getLevel(), new GameProfile(UUID.randomUUID(), "asset_tick"));
        int[] calls = new int[3];
        var item = java.util.Objects.requireNonNull(ForgeRegistries.ITEMS.getValue(PROBE_ID));
        CALLS.put(player, calls);
        player.getInventory().items.set(0, new ItemStack(item));
        player.getInventory().armor.set(0, new ItemStack(item));
        player.getInventory().offhand.set(0, new ItemStack(item));
        var operation = UUID.randomUUID();
        try {
            player.getInventory().tick();
            helper.assertTrue(calls[0] == 3 && calls[1] == 1 && calls[2] == 4,
                    "Main inventory, armor and offhand callbacks must all execute within the native writer guard");
            helper.assertTrue(!AssetGuard.writing(player), "Completed callbacks must release writer state");
            AssetGuard.lock(server, player.getUUID(), operation);
            player.getInventory().tick();
            helper.assertTrue(calls[0] == 3 && calls[1] == 1 && calls[2] == 4,
                    "An unconfirmed asset lease must suppress both inventory and armor callbacks");
            AssetGuard.unlock(server, player.getUUID(), operation);
            player.getInventory().tick();
            helper.assertTrue(calls[0] == 6 && calls[1] == 2 && calls[2] == 8 && !AssetGuard.writing(player),
                    "Released leases must resume every callback exactly once and leave no writer state");
            helper.succeed();
        } finally {
            AssetGuard.unlock(server, player.getUUID(), operation);
            player.getInventory().clearContent();
            CALLS.remove(player);
        }
    }
}
