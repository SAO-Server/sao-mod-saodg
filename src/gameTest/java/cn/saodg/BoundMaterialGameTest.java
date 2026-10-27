package cn.saodg;

import cn.saodg.bootstrap.Saodg;
import cn.saodg.domain.reward.RewardPayload;
import cn.saodg.infrastructure.persistence.RewardCodec;
import cn.saodg.platform.forge.BoundMaterialPolicy;
import cn.saodg.platform.forge.SaodgRegistries;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.NonNullList;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.TransientCraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/** Isolated item/recipe fixtures. They do not prove native shops, automation mods or real-player transfer behavior. */
@GameTestHolder(Saodg.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BoundMaterialGameTest {
    @GameTest(template = "empty")
    public static void fixedPayloadBindingSurvivesCodecAndCannotBeReassignedAtApplication(GameTestHelper helper) throws Exception {
        UUID owner = UUID.randomUUID(), other = UUID.randomUUID();
        var item = new RewardPayload.Item("saodg:ruins_fragment", 2, "", owner);
        var payload = new RewardPayload("material-fixture", "base", List.of(item), 20, 0); var encoded = RewardCodec.payload(payload);
        helper.assertTrue(RewardCodec.payload(encoded).equals(payload), "Typed binding must survive the fixed payload codec");
        var stack = BoundMaterialPolicy.reward(item, owner); helper.assertTrue(owner.equals(BoundMaterialPolicy.owner(stack)), "Application must bind the original recipient");
        boolean mismatch = false; try { BoundMaterialPolicy.reward(item, other); } catch (IllegalStateException expected) { mismatch = true; }
        helper.assertTrue(mismatch, "A transaction cannot reassign the payload to its later holder");
        encoded.getList("items", Tag.TAG_COMPOUND).getCompound(0).putUUID("bound_to", other);
        boolean corrupt = false; try { RewardCodec.payload(encoded); } catch (IOException expected) { corrupt = true; }
        helper.assertTrue(corrupt, "Changing ownership invalidates the saved payload hash");
        var unlisted = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(), new GameProfile(owner, "bound_fixture"));
        helper.assertTrue(!BoundMaterialPolicy.mayTake(unlisted, stack) && stack.getCount() == 1 && owner.equals(BoundMaterialPolicy.owner(stack)), "A player-shaped object grants no pickup authority and denial preserves the item");
        helper.succeed();
    }
    @GameTest(template = "empty")
    public static void standardAndCachedRecipeQueriesCannotLaunderBoundMaterials(GameTestHelper helper) throws Exception {
        UUID owner = UUID.randomUUID(); var stack = BoundMaterialPolicy.reward(new RewardPayload.Item("saodg:ruins_fragment", 1, "", owner), owner);
        var menu = new AbstractContainerMenu(null, 0) {
            @Override public ItemStack quickMoveStack(Player player, int slot) { return ItemStack.EMPTY; }
            @Override public boolean stillValid(Player player) { return true; }
        };
        var grid = new TransientCraftingContainer(menu, 1, 1); grid.setItem(0, stack);
        var material = new ShapelessRecipe(new ResourceLocation("saodg", "bound_fixture"), "", CraftingBookCategory.MISC, new ItemStack(Items.DIAMOND), NonNullList.of(Ingredient.EMPTY, Ingredient.of(SaodgRegistries.RUINS_FRAGMENT.get())));
        var normal = new ShapelessRecipe(new ResourceLocation("saodg", "normal_fixture"), "", CraftingBookCategory.MISC, new ItemStack(Items.EMERALD), NonNullList.of(Ingredient.EMPTY, Ingredient.of(Items.STONE)));
        var manager = new RecipeManager(); manager.replaceRecipes(List.of(material, normal));
        helper.assertTrue(material.matches(grid, helper.getLevel()), "The synthetic recipe would otherwise accept the material by item ID");
        helper.assertTrue(manager.getRecipeFor(RecipeType.CRAFTING, grid, helper.getLevel()).isEmpty()
                && manager.getRecipeFor(RecipeType.CRAFTING, grid, helper.getLevel(), material.getId()).isEmpty()
                && manager.getRecipesFor(RecipeType.CRAFTING, grid, helper.getLevel()).isEmpty(), "All standard/cached selection paths must reject material processing");
        grid.setItem(0, new ItemStack(Items.STONE));
        helper.assertTrue(manager.getRecipeFor(RecipeType.CRAFTING, grid, helper.getLevel()).isPresent(), "Normal recipes must remain usable"); helper.succeed();
    }
    @GameTest(template = "empty")
    public static void villagersCannotConsumeMaterialsAndNormalPaymentStillWorks(GameTestHelper helper) throws Exception {
        UUID owner = UUID.randomUUID(); var stack = BoundMaterialPolicy.reward(new RewardPayload.Item("saodg:ruins_fragment", 1, "", owner), owner);
        var offer = new MerchantOffer(new ItemStack(SaodgRegistries.RUINS_FRAGMENT.get()), new ItemStack(Items.EMERALD), 10, 0, .05F);
        helper.assertTrue(!offer.satisfiedBy(stack, ItemStack.EMPTY) && !offer.take(stack, ItemStack.EMPTY) && stack.getCount() == 1, "Material trade checks cannot consume or launder the stack");
        var normal = new MerchantOffer(new ItemStack(Items.STONE), new ItemStack(Items.EMERALD), 10, 0, .05F); var stone = new ItemStack(Items.STONE);
        helper.assertTrue(normal.satisfiedBy(stone, ItemStack.EMPTY) && normal.take(stone, ItemStack.EMPTY) && stone.isEmpty(), "Normal trades remain unchanged"); helper.succeed();
    }
}
