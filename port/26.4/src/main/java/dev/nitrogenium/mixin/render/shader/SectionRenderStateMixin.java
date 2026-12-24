package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Vector4f;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Built-in shaders: the main pass starts from nothing, and the world is finished before anything see-through is drawn. */
@Mixin(LevelRenderer.class)
public abstract class SectionRenderStateMixin {
	@Unique
	private static final Vector4f NITROGENIUM$NOTHING = new Vector4f(0f, 0f, 0f, 0f);

	/** The sky comes when the solid blocks are drawn. */
	@ModifyExpressionValue(method = "lambda$addMainPass$0", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
			target = "Lnet/minecraft/client/renderer/fog/FogData;color:Lorg/joml/Vector4f;"))
	private Vector4f nitrogenium$startFromNothing(Vector4f fog) {
		return Lighting.drawing() ? NITROGENIUM$NOTHING.set(0f, 0f, 0f, 0f) : fog;
	}

	@Inject(method = "executeSolid", at = @At("RETURN"))
	private void nitrogenium$afterSolid(CallbackInfo ci) {
		Lighting.solidDone();
	}
}
