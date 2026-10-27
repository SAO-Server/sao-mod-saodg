package cn.saodg.platform.forge.mixin;

import cn.saodg.platform.forge.BoundMaterialPolicy;
import net.minecraft.world.Container;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Optional;

@Mixin(RecipeManager.class)
public abstract class BoundMaterialRecipeMixin {
    @Inject(method = "getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/Container;Lnet/minecraft/world/level/Level;)Ljava/util/Optional;", at = @At("HEAD"), cancellable = true)
    private void saodg$noStandardProcessing(RecipeType<?> type, Container input, Level level, CallbackInfoReturnable<Optional<?>> callback) {
        if (BoundMaterialPolicy.contains(input)) { callback.setReturnValue(Optional.empty()); }
    }
    @Inject(method = "getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/Container;Lnet/minecraft/world/level/Level;Lnet/minecraft/resources/ResourceLocation;)Ljava/util/Optional;", at = @At("HEAD"), cancellable = true)
    private void saodg$noCachedProcessing(RecipeType<?> type, Container input, Level level, ResourceLocation last, CallbackInfoReturnable<Optional<?>> callback) {
        if (BoundMaterialPolicy.contains(input)) { callback.setReturnValue(Optional.empty()); }
    }
    @Inject(method = "getRecipesFor", at = @At("HEAD"), cancellable = true)
    private void saodg$noRecipeList(RecipeType<?> type, Container input, Level level, CallbackInfoReturnable<List<?>> callback) {
        if (BoundMaterialPolicy.contains(input)) { callback.setReturnValue(List.of()); }
    }
}
