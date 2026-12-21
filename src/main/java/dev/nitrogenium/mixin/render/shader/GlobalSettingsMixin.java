package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.Std140Builder;
import dev.nitrogenium.render.post.SunState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlobalSettingsUniform;

/**
 * The Globals uniform block (std140) has two unused 4-byte gaps: after {@code ivec3 CameraBlockPos}
 * (offset 12) and after {@code vec3 CameraOffset} (offset 28). The sun direction for the built-in
 * terrain lighting goes there; vanilla shaders never read those bytes.
 */
@Mixin(GlobalSettingsUniform.class)
public abstract class GlobalSettingsMixin {
	@WrapOperation(method = "update", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/buffers/Std140Builder;get()Ljava/nio/ByteBuffer;"))
	private ByteBuffer nitrogenium$sun(Std140Builder builder, Operation<ByteBuffer> original) {
		ByteBuffer b = original.call(builder);
		SunState.update(Minecraft.getInstance());
		// Minecraft 26.3 uses the former std140 padding (offsets 12 and 28) for GlintAlpha and GameTime,
		// so the sun is no longer written into the Globals block on this version
		return b;
	}
}
