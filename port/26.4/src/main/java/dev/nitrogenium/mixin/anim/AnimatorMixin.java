package dev.nitrogenium.mixin.anim;

import dev.nitrogenium.anim.AnimatedTexture;
import dev.nitrogenium.anim.Animator;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(SpriteContents.AnimationState.class)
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
}
