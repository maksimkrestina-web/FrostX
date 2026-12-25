package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.nitrogenium.far.FarWorld;
import net.minecraft.client.renderer.Octree;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The game keeps its sections in a cube as high as it is wide: with a short view the ground is lost from a height. Its own fog
 * would have hidden that, ours does not. The cube gets as high as the world.
 */
@Mixin(Octree.class)
public abstract class OctreeMixin {
	@ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;smallestEncompassingPowerOfTwo(I)I"))
	private int nitrogenium$high(int side, @Local(argsOnly = true, ordinal = 1) int height) {
		return FarWorld.wanted() ? Math.max(side, Mth.smallestEncompassingPowerOfTwo(height)) : side;
	}
}
