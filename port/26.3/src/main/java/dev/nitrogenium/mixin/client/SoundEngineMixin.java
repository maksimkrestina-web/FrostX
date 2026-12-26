package dev.nitrogenium.mixin.client;

import net.minecraft.client.Camera;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every frame wakes the thread of the sounds to tell it where the ears are. Sixty times a second is as good to them. */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
	@Unique
	private long nitrogenium$told;

	@Inject(method = "updateSource", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$seldom(Camera camera, CallbackInfo ci) {
		long now = System.nanoTime();
		if (now - nitrogenium$told < 16_000_000L) ci.cancel();
		else nitrogenium$told = now;
	}
}
