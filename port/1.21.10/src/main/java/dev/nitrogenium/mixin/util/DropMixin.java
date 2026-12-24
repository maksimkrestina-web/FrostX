package dev.nitrogenium.mixin.util;

import dev.nitrogenium.util.tool.DropGuard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The drop key: a valuable item needs a second press. */
@Mixin(LocalPlayer.class)
public abstract class DropMixin {
	@Inject(method = "drop(Z)Z", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$guard(boolean all, CallbackInfoReturnable<Boolean> cir) {
		if (DropGuard.refuses(Minecraft.getInstance())) cir.setReturnValue(false);
	}
}
