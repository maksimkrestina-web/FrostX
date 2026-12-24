package dev.nitrogenium.mixin.anim;

import dev.nitrogenium.anim.AnimatedTexture;
import dev.nitrogenium.anim.Animations;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Whoever asks where a texture lies in its atlas is about to draw with it. */
@Mixin(TextureAtlasSprite.class)
public abstract class TextureAtlasSpriteMixin {
	@Shadow
	@Final
	private SpriteContents contents;

	@Inject(method = {"getU0", "getU"}, at = @At("HEAD"))
	private void nitrogenium$used(CallbackInfoReturnable<Float> cir) {
		Animations.used((AnimatedTexture) contents);
	}
}
