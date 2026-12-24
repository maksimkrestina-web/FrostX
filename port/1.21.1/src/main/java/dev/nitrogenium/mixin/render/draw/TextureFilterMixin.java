package dev.nitrogenium.mixin.render.draw;

import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Whether a texture is smoothed is set again for everything that is drawn with it, the light's texture included. */
@Mixin(value = GlStateManager.class, remap = false)
public abstract class TextureFilterMixin {
	/** By texture: the filter for small pictures of it in the lower half, that for large ones in the upper; 0: not known. */
	@Unique
	private static final int[] NITROGENIUM$FILTERS = new int[1 << 14];

	@Inject(method = "_texParameter(III)V", at = @At("HEAD"), cancellable = true)
	private static void nitrogenium$already(int target, int name, int value, CallbackInfo ci) {
		if (target != GL11.GL_TEXTURE_2D || name != GL11.GL_TEXTURE_MIN_FILTER && name != GL11.GL_TEXTURE_MAG_FILTER) return;
		int texture = GlStateManager.TEXTURES[GlStateManager.activeTexture].binding;
		if (texture <= 0 || texture >= NITROGENIUM$FILTERS.length) return;
		int shift = name == GL11.GL_TEXTURE_MIN_FILTER ? 0 : 16, is = NITROGENIUM$FILTERS[texture];
		if ((is >>> shift & 0xffff) == value) ci.cancel();
		else NITROGENIUM$FILTERS[texture] = is & ~(0xffff << shift) | value << shift;
	}

	@Unique
	private static void nitrogenium$forget(int texture) {
		if (texture > 0 && texture < NITROGENIUM$FILTERS.length) NITROGENIUM$FILTERS[texture] = 0;
	}

	@Inject(method = "_genTexture", at = @At("RETURN"))
	private static void nitrogenium$made(CallbackInfoReturnable<Integer> cir) {
		nitrogenium$forget(cir.getReturnValueI());
	}

	@Inject(method = "_genTextures", at = @At("RETURN"))
	private static void nitrogenium$made(int[] textures, CallbackInfo ci) {
		for (int t : textures) nitrogenium$forget(t);
	}

	@Inject(method = "_deleteTexture", at = @At("HEAD"))
	private static void nitrogenium$gone(int texture, CallbackInfo ci) {
		nitrogenium$forget(texture);
	}

	@Inject(method = "_deleteTextures", at = @At("HEAD"))
	private static void nitrogenium$gone(int[] textures, CallbackInfo ci) {
		for (int t : textures) nitrogenium$forget(t);
	}
}
