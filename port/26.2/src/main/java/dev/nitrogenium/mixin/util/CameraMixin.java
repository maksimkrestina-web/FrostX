package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.nitrogenium.util.view.FreeLook;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Free look: the camera takes its angles from {@link FreeLook} instead of the player (also while
 * it glides back). Optional (require = 0) so a camera mod on the same call cannot stop the game.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
	@ModifyExpressionValue(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewYRot(F)F"), require = 0)
	private float nitrogenium$yaw(float yaw) {
		return FreeLook.overridesCamera() ? FreeLook.yaw() : yaw;
	}

	@ModifyExpressionValue(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewXRot(F)F"), require = 0)
	private float nitrogenium$pitch(float pitch) {
		return FreeLook.overridesCamera() ? FreeLook.pitch() : pitch;
	}

	/** Free look: the wheel changes how far behind the player the camera goes (walls still stop it). */
	@ModifyVariable(method = "getMaxZoom", at = @At("HEAD"), argsOnly = true, require = 0)
	private float nitrogenium$distance(float wanted) {
		return wanted * FreeLook.distance();
	}
}
