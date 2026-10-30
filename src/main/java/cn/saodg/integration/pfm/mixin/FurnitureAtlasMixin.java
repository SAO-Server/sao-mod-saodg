package cn.saodg.integration.pfm.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Runs after PFM's priority-1000 mixin, so its merged predicate is available to the plugin. */
@Mixin(targets = "net.minecraft.client.renderer.texture.atlas.SpriteResourceLoader", priority = 900)
public abstract class FurnitureAtlasMixin {}
