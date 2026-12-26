package dev.nitrogenium.mixin.render.vertex;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.nitrogenium.render.vertex.ParticleWriter;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.util.FastColor;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles are written by {@link ParticleWriter}. */
@Mixin(SingleQuadParticle.class)
public abstract class ParticleQuadMixin extends Particle {
	protected ParticleQuadMixin(ClientLevel level, double x, double y, double z) {
		super(level, x, y, z);
	}

	@Shadow
	public abstract float getQuadSize(float partial);

	@Shadow
	protected abstract float getU0();

	@Shadow
	protected abstract float getU1();

	@Shadow
	protected abstract float getV0();

	@Shadow
	protected abstract float getV1();

	@Inject(method = "renderRotatedQuad(Lcom/mojang/blaze3d/vertex/VertexConsumer;Lorg/joml/Quaternionf;FFFF)V", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$write(VertexConsumer out, Quaternionf turned, float x, float y, float z, float partial, CallbackInfo ci) {
		int color = FastColor.ARGB32.color((int) (alpha * 255f), (int) (rCol * 255f), (int) (gCol * 255f), (int) (bCol * 255f));
		if (ParticleWriter.write(out, x, y, z, turned.x, turned.y, turned.z, turned.w, getQuadSize(partial), getU0(), getU1(), getV0(), getV1(), color, getLightColor(partial))) ci.cancel();
	}
}
