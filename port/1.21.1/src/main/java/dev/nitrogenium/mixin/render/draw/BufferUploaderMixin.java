package dev.nitrogenium.mixin.render.draw;

import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.nitrogenium.render.draw.Sprites;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Something else is about to be drawn: pictures that were put together before it go first. */
@Mixin(BufferUploader.class)
public abstract class BufferUploaderMixin {
	@Inject(method = "upload", at = @At("HEAD"))
	private static void nitrogenium$first(MeshData next, CallbackInfoReturnable<VertexBuffer> cir) {
		Sprites.draw();
	}
}
