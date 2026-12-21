package dev.nitrogenium.mixin.render.anim;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.nitrogenium.render.anim.AnimatedTextures;
import dev.nitrogenium.render.anim.AnimatorCategory;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Switched-off texture categories do not advance, so they never become dirty and are not copied; nor
 * do water, lava and portal textures while no drawn section uses them (see AnimationVisibility).
 */
@Mixin(TextureAtlas.class)
public abstract class SpriteAtlasTextureMixin {
	@WrapWithCondition(method = "cycleAnimationFrames", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/texture/SpriteContents$AnimationState;tick()V"))
	private boolean nitrogenium$animate(SpriteContents.AnimationState animator) {
		return !(animator instanceof AnimatorCategory tagged) || (AnimatedTextures.enabled(tagged.nitrogenium$category())
				&& dev.nitrogenium.render.anim.AnimationVisibility.shouldTick(tagged.nitrogenium$visibilityBit()));
	}
}
