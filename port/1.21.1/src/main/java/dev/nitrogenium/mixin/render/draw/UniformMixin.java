package dev.nitrogenium.mixin.render.draw;

import com.mojang.blaze3d.shaders.Uniform;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;

/** The game means to send only the values of a shader that changed, but sends all of them for every piece it draws. */
@Mixin(Uniform.class)
public abstract class UniformMixin {
	@Shadow
	@Final
	private int count;
	@Shadow
	@Final
	private IntBuffer intValues;
	@Shadow
	@Final
	private FloatBuffer floatValues;

	/** What the shader has, bit by bit; null if that is not known. */
	@Unique
	private int[] nitrogenium$sent;

	@Inject(method = "setLocation", at = @At("HEAD"))
	private void nitrogenium$newPlace(int location, CallbackInfo ci) {
		nitrogenium$sent = null;
	}

	@Inject(method = "upload", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$onlyChanges(CallbackInfo ci) {
		long at = floatValues != null ? MemoryUtil.memAddress0(floatValues) : MemoryUtil.memAddress0(intValues);
		int[] sent = nitrogenium$sent;
		boolean same = sent != null;
		if (!same) sent = nitrogenium$sent = new int[count];
		for (int i = 0; i < count; i++) {
			int v = MemoryUtil.memGetInt(at + i * 4L);
			if (sent[i] != v) {
				sent[i] = v;
				same = false;
			}
		}
		if (same) ci.cancel();
	}
}
