package dev.nitrogenium.mixin.util;

import dev.nitrogenium.util.tool.DropGuard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The drop key: a valuable item needs a second press. */
@Mixin(MultiPlayerGameMode.class)
public abstract class DropMixin {
	@Inject(method = "dropItem", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$guard(LocalPlayer player, boolean all, CallbackInfo ci) {
		if (DropGuard.refuses(Minecraft.getInstance())) ci.cancel();
	}
}
