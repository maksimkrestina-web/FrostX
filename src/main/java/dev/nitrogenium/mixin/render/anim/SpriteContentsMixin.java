package dev.nitrogenium.mixin.render.anim;

import com.mojang.blaze3d.buffers.GpuBufferSlice;
import dev.nitrogenium.render.anim.AnimatedTextures;
import dev.nitrogenium.render.anim.AnimatorCategory;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Tags each animator with its texture category and visibility bit once, when the atlas is built. */
@Mixin(SpriteContents.class)
public abstract class SpriteContentsMixin {
	@Shadow
	@Final
	ResourceLocation name;

	@Inject(method = "createAnimationState", at = @At("RETURN"))
	private void nitrogenium$tagAnimator(GpuBufferSlice slice, int index, CallbackInfoReturnable<SpriteContents.AnimationState> cir) {
		SpriteContents.AnimationState animator = cir.getReturnValue();
		if (animator instanceof AnimatorCategory tagged) {
			tagged.nitrogenium$setCategory(AnimatedTextures.category(name));
			tagged.nitrogenium$setVisibilityBit(dev.nitrogenium.render.anim.AnimationVisibility.bitOf(name));
		}
	}
}
