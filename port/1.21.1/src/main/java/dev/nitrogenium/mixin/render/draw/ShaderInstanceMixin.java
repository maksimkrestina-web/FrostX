package dev.nitrogenium.mixin.render.draw;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL13;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;

/**
 * Every heart, every line of text and every creature is drawn on its own in 1.21.1, and for each of them the game asks the
 * driver again where the textures of the shader go (the driver has to stop and answer), tells it so, and afterwards takes
 * shader and textures away only to bring them back for the next one. Here it says what it has to say once.
 */
@Mixin(ShaderInstance.class)
public abstract class ShaderInstanceMixin {
	@Unique
	private static final int NITROGENIUM$ALL = 12;

	@Shadow
	@Final
	private Map<String, Object> samplerMap;
	@Shadow
	@Final
	private List<String> samplerNames;
	@Shadow
	@Final
	private List<Integer> samplerLocations;

	/** Which of the game's textures each sampler of this shader takes; -1: one that is set by name. */
	@Unique
	private int[] nitrogenium$textures;
	/** Samplers that know their texture unit, as a mask. */
	@Unique
	private int nitrogenium$told;

	@Inject(method = "updateLocations", at = @At("HEAD"))
	private void nitrogenium$linked(CallbackInfo ci) {
		nitrogenium$textures = null;
		nitrogenium$told = 0;
	}

	@Unique
	private int[] nitrogenium$find() {
		int[] t = new int[samplerNames.size()];
		for (int i = 0; i < t.length; i++) {
			t[i] = -1;
			for (int k = 0; k < NITROGENIUM$ALL; k++) if (samplerNames.get(i).equals("Sampler" + k)) t[i] = k;
		}
		return nitrogenium$textures = t;
	}

	/** Instead of all twelve, each under a name put together anew. */
	@ModifyExpressionValue(method = "setDefaultUniforms", at = @At(value = "CONSTANT", args = "intValue=12"))
	private int nitrogenium$onlyItsOwn(int all) {
		int[] t = nitrogenium$textures;
		if (t == null) t = nitrogenium$find();
		for (int i = 0; i < t.length; i++) {
			if (t[i] < 0) continue;
			int id = RenderSystem.getShaderTexture(t[i]);
			String name = samplerNames.get(i);
			if (!(samplerMap.get(name) instanceof Integer is) || is != id) samplerMap.put(name, id);
		}
		return 0;
	}

	@WrapOperation(method = "apply", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/shaders/Uniform;glGetUniformLocation(ILjava/lang/CharSequence;)I"))
	private int nitrogenium$known(int program, CharSequence name, Operation<Integer> original) {
		return 0;
	}

	@WrapOperation(method = "apply", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/shaders/Uniform;uploadInteger(II)V"))
	private void nitrogenium$once(int location, int unit, Operation<Void> original) {
		if ((nitrogenium$told >>> unit & 1) != 0) return;
		nitrogenium$told |= 1 << unit;
		original.call(samplerLocations.get(unit).intValue(), unit);
	}

	@WrapWithCondition(method = "clear", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/shaders/ProgramManager;glUseProgram(I)V"))
	private boolean nitrogenium$stays(int none) {
		return false;
	}

	/** The texture stays where it is, but nobody relies on it: the next one is bound in any case. */
	@WrapWithCondition(method = "clear", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/GlStateManager;_activeTexture(I)V", ordinal = 0))
	private boolean nitrogenium$left(int unit) {
		GlStateManager.TEXTURES[unit - GL13.GL_TEXTURE0].binding = -1;
		return false;
	}

	@WrapWithCondition(method = "clear", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/GlStateManager;_bindTexture(I)V"))
	private boolean nitrogenium$notTakenAway(int none) {
		return false;
	}
}
