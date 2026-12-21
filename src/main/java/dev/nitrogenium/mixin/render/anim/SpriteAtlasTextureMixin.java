package dev.nitrogenium.mixin.render.anim;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.nitrogenium.render.anim.AnimatedTextures;
import dev.nitrogenium.render.anim.AnimatorCategory;
import net.minecraft.client.texture.SpriteAtlasTexture;
import net.minecraft.client.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Switched-off texture categories do not advance, so they never become dirty and are not copied; nor
 * do water, lava and portal textures while no drawn section uses them (see AnimationVisibility).
 */
@Mixin(SpriteAtlasTexture.class)
public abstract class SpriteAtlasTextureMixin {
	@WrapWithCondition(method = "tickAnimatedSprites", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/texture/SpriteContents$Animator;tick()V"))
	private boolean nitrogenium$animate(SpriteContents.Animator animator) {
		return !(animator instanceof AnimatorCategory tagged) || (AnimatedTextures.enabled(tagged.nitrogenium$category())
				&& dev.nitrogenium.render.anim.AnimationVisibility.shouldTick(tagged.nitrogenium$visibilityBit()));
	}
}
