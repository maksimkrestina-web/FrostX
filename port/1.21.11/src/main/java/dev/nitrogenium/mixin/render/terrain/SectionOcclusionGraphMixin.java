package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.nitrogenium.far.FarWorld;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game looks for sections no further down than sideways, see {@link OctreeMixin}. With the far world it goes to the ground. */
@Mixin(SectionOcclusionGraph.class)
public abstract class SectionOcclusionGraphMixin {
	@ModifyExpressionValue(method = "getRelativeFrom", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;abs(I)I"))
	private int nitrogenium$down(int sections) {
		return FarWorld.wanted() ? 0 : sections;
	}
}
