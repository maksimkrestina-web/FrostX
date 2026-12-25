package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.util.view.FreeLook;
import dev.nitrogenium.util.view.Zoom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Slower look while zoomed, camera-only look during free look, wheel adjusts the zoom. Optional
 * (require = 0): if another zoom or free-look mod already changed these calls, the game still
 * starts and only these two features stay off.
 */
@Mixin(MouseHandler.class)
public abstract class MouseMixin {
	@Shadow
	@Final
	private Minecraft minecraft;

	@WrapOperation(method = "turnPlayer", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"), require = 0)
	private void nitrogenium$look(LocalPlayer player, double dx, double dy, Operation<Void> original) {
		double s = Zoom.sensitivityScale();
		if (FreeLook.isActive()) {
			FreeLook.turn(dx * s, dy * s);
		} else {
			original.call(player, dx * s, dy * s);
		}
	}

	@Inject(method = "onScroll", at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$zoomScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
		if (minecraft.gui.screen() == null && minecraft.player != null && (Zoom.onScroll(vertical) || FreeLook.onScroll(vertical))) {
			ci.cancel();
		}
	}
}
