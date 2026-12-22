package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.buffers.Std140SizeCalculator;
import dev.nitrogenium.render.post.SunState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlobalSettingsUniform;

/**
 * Sun direction for the built-in terrain lighting. Minecraft 26.3 filled the gaps of the Globals block that
 * carried it before, so the block gets four more floats at its end (kept a multiple of 16 bytes, as std140
 * wants). Vanilla's shaders declare the shorter block and never see them.
 */
@Mixin(GlobalSettingsUniform.class)
public abstract class GlobalSettingsMixin {
	@WrapOperation(method = "<clinit>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/buffers/Std140SizeCalculator;get()I"))
	private static int nitrogenium$roomForSun(Std140SizeCalculator size, Operation<Integer> original) {
		return original.call(size.putFloat().putFloat().putFloat().putFloat());
	}

	@WrapOperation(method = "update", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/buffers/Std140Builder;get()Ljava/nio/ByteBuffer;"))
	private ByteBuffer nitrogenium$sun(Std140Builder builder, Operation<ByteBuffer> original) {
		SunState.update(Minecraft.getInstance());
		return original.call(builder.putFloat(SunState.packedX()).putFloat(SunState.packedY()).putFloat(0f).putFloat(0f));
	}
}
