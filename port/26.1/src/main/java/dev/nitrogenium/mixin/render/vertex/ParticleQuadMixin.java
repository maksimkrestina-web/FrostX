package dev.nitrogenium.mixin.render.vertex;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.nitrogenium.render.vertex.ParticleWriter;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles are written by {@link ParticleWriter}. */
@Mixin(QuadParticleRenderState.class)
public abstract class ParticleQuadMixin {
	@Inject(method = "renderRotatedQuad", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$write(VertexConsumer out, float x, float y, float z, float qx, float qy, float qz, float qw, float size, float u0, float u1, float v0, float v1, int color, int light, CallbackInfo ci) {
		if (ParticleWriter.write(out, x, y, z, qx, qy, qz, qw, size, u0, u1, v0, v1, color, light)) ci.cancel();
	}
}
