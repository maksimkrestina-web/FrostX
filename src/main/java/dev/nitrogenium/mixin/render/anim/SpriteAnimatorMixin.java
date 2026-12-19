package dev.nitrogenium.mixin.render.anim;

import dev.nitrogenium.render.anim.AnimatorCategory;
import net.minecraft.client.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(SpriteContents.Animator.class)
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
}
