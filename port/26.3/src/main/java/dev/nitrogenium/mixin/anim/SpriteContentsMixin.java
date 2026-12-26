package dev.nitrogenium.mixin.anim;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import dev.nitrogenium.anim.AnimatedTexture;
import dev.nitrogenium.anim.Animations;
import dev.nitrogenium.anim.Animator;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Notes about a texture that moves: who shows it. */
@Mixin(SpriteContents.class)
public abstract class SpriteContentsMixin implements AnimatedTexture {
	@Shadow
	@Final
	Identifier name;

	@Unique
	private volatile boolean nitrogenium$moves;
	@Unique
	private volatile int nitrogenium$number, nitrogenium$used;
	@Unique
	private int nitrogenium$kind;

	@Inject(method = "createAnimationState", at = @At("RETURN"))
	private void nitrogenium$begin(GpuBufferSlice slice, int index, CallbackInfoReturnable<SpriteContents.AnimationState> cir) {
		if (!(cir.getReturnValue() instanceof Animator a)) return;
		nitrogenium$kind = Animations.kind(name);
		nitrogenium$moves = true;
		a.nitrogenium$texture(this);
	}

	@Override
	public boolean nitrogenium$moves() {
		return nitrogenium$moves;
	}

	@Override
	public int nitrogenium$number() {
		return nitrogenium$number;
	}

	@Override
	public void nitrogenium$number(int number) {
		nitrogenium$number = number;
	}

	@Override
	public int nitrogenium$used() {
		return nitrogenium$used;
	}

	@Override
	public void nitrogenium$used(int tick) {
		nitrogenium$used = tick;
	}

	@Override
	public int nitrogenium$kind() {
		return nitrogenium$kind;
	}
}
