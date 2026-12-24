package dev.nitrogenium.mixin.render.terrain;

import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The engine finds out itself what can be seen. */
@Mixin(SectionOcclusionGraph.class)
public abstract class SectionOcclusionGraphMixin {
	@Shadow
	private @Nullable ViewArea viewArea;

	@Inject(method = "update", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$idle(CallbackInfo ci) {
		if (viewArea == null) ci.cancel();
	}
}
