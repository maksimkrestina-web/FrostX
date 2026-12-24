package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.nitrogenium.util.Zoom;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Zoom. Minecraft 26.1 computes the world FOV in {@code Camera.calculateFov}. */
@Mixin(Camera.class)
public abstract class CameraFovMixin {
	@ModifyReturnValue(method = "calculateFov", at = @At("RETURN"))
	private float nitrogenium$zoomFov(float fov) {
		return Zoom.applyToFov(fov);
	}
}
