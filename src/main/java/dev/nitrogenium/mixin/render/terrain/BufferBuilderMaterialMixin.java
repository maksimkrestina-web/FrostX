package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.render.terrain.MaterialTagged;
import dev.nitrogenium.render.terrain.TerrainMaterial;
import net.minecraft.client.render.BufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Writes the material tag of the block being meshed into the vertex alpha. */
@Mixin(BufferBuilder.class)
public abstract class BufferBuilderMaterialMixin implements MaterialTagged {
	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private com.mojang.blaze3d.vertex.VertexFormat vertexFormat;
	@org.spongepowered.asm.mixin.Shadow
	@org.spongepowered.asm.mixin.Final
	private com.mojang.blaze3d.vertex.VertexFormat.DrawMode drawMode;

	@Unique
	private int nitrogenium$tag;
	@Unique
	private float nitrogenium$baseY;
	@Unique
	private float nitrogenium$lastY;

	@Unique
	private int nitrogenium$lightCode;

	@Override
	public void nitrogenium$setLightCode(int code) {
		nitrogenium$lightCode = code;
	}

	@ModifyVariable(method = "vertex(FFFIFFIIFFF)V", at = @At("HEAD"), argsOnly = true, ordinal = 2)
	private int nitrogenium$colorLight(int light) {
		if (nitrogenium$lightCode != 0) {
			dev.nitrogenium.render.terrain.BlockLightColors.SEEN.incrementAndGet();
			dev.nitrogenium.render.terrain.BlockLightColors.lastLight = light;
		}
		if (nitrogenium$lightCode == 0 || (light & 0xFF) == 0) return light;
		dev.nitrogenium.render.terrain.BlockLightColors.ENCODED.incrementAndGet();
		return light | (nitrogenium$lightCode << 8);
	}

	@Override
	public void nitrogenium$setMaterial(int tag, float baseY) {
		nitrogenium$tag = tag;
		nitrogenium$baseY = baseY;
	}

	@ModifyVariable(method = "vertex(FFFIFFIIFFF)V", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private int nitrogenium$tagBulk(int color, float x, float y, float z) {
		if (dev.nitrogenium.render.post.EntityCapture.capturing() && (color >>> 24) == 255
				&& drawMode == com.mojang.blaze3d.vertex.VertexFormat.DrawMode.QUADS
				&& vertexFormat.contains(com.mojang.blaze3d.vertex.VertexFormatElement.UV1)) {
			// the own player in first person is drawn far above the camera (see OwnShadow)
			float ry = y > dev.nitrogenium.render.post.OwnShadow.OFFSET * 0.5f ? y - dev.nitrogenium.render.post.OwnShadow.OFFSET : y;
			dev.nitrogenium.render.post.EntityCapture.add(x, ry, z);
		}
		if (nitrogenium$tag == 0) return color;
		return (color & 0x00FFFFFF) | (TerrainMaterial.alpha(nitrogenium$tag, y, nitrogenium$baseY) << 24);
	}

	@Inject(method = "vertex(FFF)Lnet/minecraft/client/render/VertexConsumer;", at = @At("HEAD"))
	private void nitrogenium$rememberY(float x, float y, float z, CallbackInfoReturnable<?> cir) {
		nitrogenium$lastY = y;
	}

	@ModifyVariable(method = "color(IIII)Lnet/minecraft/client/render/VertexConsumer;", at = @At("HEAD"), argsOnly = true, ordinal = 3)
	private int nitrogenium$tagAlpha(int alpha) {
		if (nitrogenium$tag == 0) return alpha;
		return TerrainMaterial.alpha(nitrogenium$tag, nitrogenium$lastY, nitrogenium$baseY);
	}

	@ModifyVariable(method = "color(I)Lnet/minecraft/client/render/VertexConsumer;", at = @At("HEAD"), argsOnly = true, ordinal = 0)
	private int nitrogenium$tagArgb(int argb) {
		if (nitrogenium$tag == 0) return argb;
		return (argb & 0x00FFFFFF) | (TerrainMaterial.alpha(nitrogenium$tag, nitrogenium$lastY, nitrogenium$baseY) << 24);
	}
}
