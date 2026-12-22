package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.nitrogenium.render.post.Taa;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Sub-pixel camera jitter for temporal anti-aliasing. */
@Mixin(GameRenderer.class)
public abstract class TaaJitterMixin {
	@ModifyReturnValue(method = "getProjectionMatrix", at = @At("RETURN"))
	private Matrix4f nitrogenium$jitter(Matrix4f m) {
		return Taa.inHand ? m : Taa.jitter(m);
	}

	/** The hand is not part of the temporal history, so it must not jitter. */
	@org.spongepowered.asm.mixin.injection.Inject(method = "renderItemInHand", at = @At("HEAD"))
	private void nitrogenium$handStart(net.minecraft.client.Camera camera, float tickProgress, Matrix4f positionMatrix,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		Taa.inHand = true;
	}

	@org.spongepowered.asm.mixin.injection.Inject(method = "renderItemInHand", at = @At("RETURN"))
	private void nitrogenium$handEnd(net.minecraft.client.Camera camera, float tickProgress, Matrix4f positionMatrix,
			org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		Taa.inHand = false;
	}
}
