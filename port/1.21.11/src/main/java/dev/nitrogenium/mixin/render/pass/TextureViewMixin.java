package dev.nitrogenium.mixin.render.pass;

import com.mojang.blaze3d.opengl.DirectStateAccess;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.opengl.GlTextureView;
import com.mojang.blaze3d.textures.GpuTexture;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The game clears a picture through a framebuffer of the texture and draws into it through another one of a view of that
 * texture. Both hold the same, so one does for both, and clearing and drawing are one pass.
 */
@Mixin(GlTextureView.class)
public abstract class TextureViewMixin {
	@Inject(method = "getFbo", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$shared(DirectStateAccess access, @Nullable GpuTexture depth, CallbackInfoReturnable<Integer> cir) {
		GlTextureView self = (GlTextureView) (Object) this;
		if (self.baseMipLevel() == 0) cir.setReturnValue(((GlTexture) self.texture()).getFbo(access, depth));
	}
}
