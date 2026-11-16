package cn.saodg;

import cn.saodg.platform.forge.SecretLootMenu;
import cn.saodg.platform.forge.SecretLootPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.util.UUID;

@GameTestHolder("saodg_finalized")
@PrefixGameTestTemplate(false)
public final class SecretLootMenuGameTest {
    @GameTest(template = "empty", batch = "secret_loot_menu")
    public static void treasureOnlyLeavesChestAndRestoresNormalStacksWithoutTouchingForeignTags(GameTestHelper helper) throws Exception {
        var actor = CombatGameTest.portalPeer(helper, helper.absolutePos(new BlockPos(2, 2, 2)));
        var player = actor.player(); var inventory = player.getInventory(); var previous = player.containerMenu;
        UUID run = UUID.randomUUID(), other = UUID.randomUUID(); var chest = new SimpleContainer(27);
        inventory.setItem(0, new ItemStack(Items.BREAD, 5));
        var personal = new ItemStack(Items.DIAMOND); personal.getOrCreateTag().putString("personal", "keep"); inventory.setItem(1, personal);
        var foreign = new ItemStack(Items.ARROW); SecretLootPolicy.markGenerated(foreign, other); inventory.setItem(2, foreign);
        var bread = new ItemStack(Items.BREAD, 4); SecretLootPolicy.markGenerated(bread, run); chest.setItem(0, bread);
        var iron = new ItemStack(Items.IRON_INGOT, 2); SecretLootPolicy.markGenerated(iron, run); chest.setItem(1, iron);
        var menu = new SecretLootMenu(77, inventory, chest, run, viewer -> viewer == player); player.containerMenu = menu;
        try {
            for (int index = 0; index < 27; index++) { helper.assertTrue(!menu.slots.get(index).mayPlace(new ItemStack(Items.BOOK)), "Chest slots reject personal deposits"); }
            helper.assertTrue(!menu.quickMoveStack(player, 0).isEmpty() && inventory.getItem(0).getCount() == 9
                    && !inventory.getItem(0).hasTag() && chest.getItem(0).isEmpty(), "Shift pickup merges into an existing normal stack and removes only loot provenance");
            helper.assertTrue(menu.quickMoveStack(player, 54).isEmpty() && inventory.getItem(0).getCount() == 9, "Shift-click cannot deposit inventory into treasure");
            menu.clicked(1, 0, ClickType.PICKUP, player);
            helper.assertTrue(menu.getCarried().is(Items.IRON_INGOT) && menu.getCarried().getCount() == 2 && !menu.getCarried().hasTag(), "Cursor pickup also restores ordinary item metadata");
            menu.clicked(2, 0, ClickType.PICKUP, player);
            helper.assertTrue(chest.getItem(2).isEmpty() && menu.getCarried().getCount() == 2, "Normal clicks cannot leave carried items in treasure");
            helper.assertTrue(inventory.getItem(1).getTag().getString("personal").equals("keep") && SecretLootPolicy.owned(inventory.getItem(2), other),
                    "Personal and other-run metadata are unchanged");
            helper.succeed();
        } finally {
            if (!menu.getCarried().isEmpty()) { inventory.add(menu.getCarried()); menu.setCarried(ItemStack.EMPTY); }
            menu.removed(player); player.containerMenu = previous;
            helper.getLevel().getServer().getPlayerList().remove(player); actor.channel().finishAndReleaseAll();
        }
    }
}
