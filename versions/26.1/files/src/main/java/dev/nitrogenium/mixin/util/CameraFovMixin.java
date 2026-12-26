package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.util.view.Zoom;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Zoom, and how far one can see. Minecraft 26.1 computes the world FOV in {@code Camera.calculateFov}. */
@Mixin(Camera.class)
public abstract class CameraFovMixin {
	@Shadow
	private float depthFar;

	/** The far world reaches behind what the game thinks is the end. */
	@Inject(method = "update", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Camera;depthFar:F", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER))
	private void nitrogenium$far(DeltaTracker time, CallbackInfo ci) {
		if (FarWorld.on()) depthFar = Math.max(depthFar, FarWorld.reach(depthFar) * 1.5f + 512f);
	}

	@ModifyReturnValue(method = "calculateFov", at = @At("RETURN"))
	private float nitrogenium$zoomFov(float fov) {
		return Zoom.applyToFov(fov);
	}
}
