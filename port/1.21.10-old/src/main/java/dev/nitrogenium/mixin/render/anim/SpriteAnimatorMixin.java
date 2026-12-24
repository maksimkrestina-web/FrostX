package dev.nitrogenium.mixin.render.anim;

import dev.nitrogenium.render.anim.AnimatorCategory;
import com.mojang.blaze3d.textures.GpuTexture;
import dev.nitrogenium.render.anim.AnimatedTextures;
import dev.nitrogenium.render.anim.AnimationVisibility;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 1.21.10: each animated sprite's ticker. Switched-off texture categories do not advance, so they never
 * become dirty and are not uploaded; nor do water, lava and portal textures while no drawn section uses
 * them (see AnimationVisibility).
 */
@Mixin(targets = "net.minecraft.client.renderer.texture.SpriteContents$Ticker")
public abstract class SpriteAnimatorMixin implements AnimatorCategory {
	@Unique
	private byte nitrogenium$category;

	@Override
	public byte nitrogenium$category() {
		return nitrogenium$category;
	}

	@Override
	public void nitrogenium$setCategory(byte category) {
		this.nitrogenium$category = category;
	}

	@Unique
	private byte nitrogenium$visibilityBit = -1;

	@Override
	public byte nitrogenium$visibilityBit() {
		return nitrogenium$visibilityBit;
	}

	@Override
	public void nitrogenium$setVisibilityBit(byte bit) {
		this.nitrogenium$visibilityBit = bit;
	}

	@Inject(method = "tickAndUpload", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$animate(int x, int y, GpuTexture texture, CallbackInfo ci) {
		if (!AnimatedTextures.enabled(nitrogenium$category) || !AnimationVisibility.shouldTick(nitrogenium$visibilityBit)) ci.cancel();
	}
}
