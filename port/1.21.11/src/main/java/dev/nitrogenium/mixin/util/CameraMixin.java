package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.nitrogenium.film.Film;
import dev.nitrogenium.util.view.FreeLook;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Free look: the camera takes its angles from {@link FreeLook} instead of the player (also while
 * it glides back). Optional (require = 0) so a camera mod on the same call cannot stop the game.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
	@ModifyExpressionValue(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewYRot(F)F"), require = 0)
	private float nitrogenium$yaw(float yaw) {
		return FreeLook.overridesCamera() ? FreeLook.yaw() : yaw;
	}

	@ModifyExpressionValue(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewXRot(F)F"), require = 0)
	private float nitrogenium$pitch(float pitch) {
		return FreeLook.overridesCamera() ? FreeLook.pitch() : pitch;
	}

	/** Free look: the wheel changes how far behind the player the camera goes (walls still stop it). */
	@ModifyVariable(method = "getMaxZoom", at = @At("HEAD"), argsOnly = true, require = 0)
	private float nitrogenium$distance(float wanted) {
		return wanted * FreeLook.distance();
	}

	@Shadow
	private boolean detached;

	@Shadow
	protected abstract void setRotation(float yaw, float pitch);

	@Shadow
	protected abstract void setPosition(double x, double y, double z);

	/** A film is being made: the camera is where its way leads. */
	@Inject(method = "setup", at = @At("RETURN"))
	private void nitrogenium$film(CallbackInfo ci) {
		double[] at = Film.camera();
		if (at == null) return;
		detached = false;
		setRotation((float) at[3], (float) at[4]);
		setPosition(at[0], at[1], at[2]);
	}
}
