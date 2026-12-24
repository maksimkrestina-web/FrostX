package dev.nitrogenium.mixin.util;

import dev.nitrogenium.core.biome.CubicSamples;
import net.minecraft.client.Minecraft;
import net.minecraft.util.CubicSampler;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sky and fog colours without 216 biome lookups each: see {@link CubicSamples}. */
@Mixin(CubicSampler.class)
public abstract class CubicSamplerMixin {
	@Inject(method = "gaussianSampleVec3", at = @At("HEAD"), cancellable = true)
	private static void nitrogenium$groupCells(Vec3 pos, CubicSampler.Vec3Fetcher fetcher, CallbackInfoReturnable<Vec3> cir) {
		Minecraft client = Minecraft.getInstance();
		if (client == null || !client.isSameThread()) return;
		Vec3 v = CubicSamples.sample(pos, fetcher, client.level);
		if (v != null) cir.setReturnValue(v);
	}
}
