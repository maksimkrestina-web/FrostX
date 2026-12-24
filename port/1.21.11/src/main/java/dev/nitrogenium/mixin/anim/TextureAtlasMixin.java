package dev.nitrogenium.mixin.anim;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.nitrogenium.anim.Animations;
import dev.nitrogenium.anim.Animator;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A texture that rests keeps its frame: it is not copied into the atlas again. */
@Mixin(TextureAtlas.class)
public abstract class TextureAtlasMixin {
	@WrapWithCondition(method = "cycleAnimationFrames", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/texture/SpriteContents$AnimationState;tick()V"))
	private boolean nitrogenium$goesOn(SpriteContents.AnimationState animator) {
		return !(animator instanceof Animator a) || Animations.goesOn(a.nitrogenium$texture());
	}
}
