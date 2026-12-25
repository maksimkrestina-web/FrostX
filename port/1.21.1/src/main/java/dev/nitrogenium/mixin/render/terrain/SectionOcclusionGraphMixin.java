package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.nitrogenium.far.FarWorld;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The game looks for sections no further up and down than to the sides: with a short view the ground is lost from a height. Its
 * own fog would have hidden that, ours does not.
 */
@Mixin(SectionOcclusionGraph.class)
public abstract class SectionOcclusionGraphMixin {
	@ModifyExpressionValue(method = "getRelativeFrom", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ViewArea;getViewDistance()I"))
	private int nitrogenium$high(int sections) {
		return FarWorld.wanted() ? Math.max(sections, 256) : sections;
	}
}
