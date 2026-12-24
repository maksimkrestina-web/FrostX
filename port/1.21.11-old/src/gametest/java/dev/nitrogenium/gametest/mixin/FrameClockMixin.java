package dev.nitrogenium.gametest.mixin;

import dev.nitrogenium.gametest.Bench;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class FrameClockMixin {
	@Inject(method = "tick", at = @At("HEAD"))
	private void nitrogenium$tick(CallbackInfo ci) {
		Bench.tickBegin();
	}

	@Inject(method = "tick", at = @At("RETURN"))
	private void nitrogenium$ticked(CallbackInfo ci) {
		Bench.tickEnd();
	}

	@Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/SoundManager;updateSource(Lnet/minecraft/client/Camera;)V"))
	private void nitrogenium$frame(boolean advance, CallbackInfo ci) {
		Bench.begin();
		Minecraft c = (Minecraft) (Object) this;
		if (Bench.turning && c.player != null) {
			float yaw = 200f + (System.nanoTime() / 1_000_000L % 10_000L) * 0.036f;
			c.player.setYRot(yaw);
			c.player.yRotO = yaw;
		}
	}

	@Inject(method = "runTick", at = @At("RETURN"))
	private void nitrogenium$drawn(boolean advance, CallbackInfo ci) {
		Bench.end();
	}
}
