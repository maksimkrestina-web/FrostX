package dev.nitrogenium.mixin;

import com.mojang.blaze3d.opengl.GlCommandEncoder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GlCommandEncoder.class)
public abstract class LabNoDrawMixin {
	@Inject(method = "drawFromBuffers", at = @At("HEAD"), cancellable = true)
	private void lab$no(CallbackInfo ci) {
		ci.cancel();
	}
}
