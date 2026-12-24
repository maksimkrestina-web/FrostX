package dev.nitrogenium.mixin.anim;

import com.mojang.blaze3d.textures.GpuTexture;
import dev.nitrogenium.anim.AnimatedTexture;
import dev.nitrogenium.anim.Animations;
import dev.nitrogenium.anim.Animator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A texture that rests keeps its frame: it is not copied into the atlas again. */
@Mixin(targets = "net.minecraft.client.renderer.texture.SpriteContents$Ticker")
public abstract class AnimatorMixin implements Animator {
	@Unique
	private AnimatedTexture nitrogenium$texture;

	@Override
	public AnimatedTexture nitrogenium$texture() {
		return nitrogenium$texture;
	}

	@Override
	public void nitrogenium$texture(AnimatedTexture texture) {
		nitrogenium$texture = texture;
	}

	@Inject(method = "tickAndUpload", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$rest(int x, int y, GpuTexture texture, CallbackInfo ci) {
		if (!Animations.goesOn(nitrogenium$texture)) ci.cancel();
	}
}
