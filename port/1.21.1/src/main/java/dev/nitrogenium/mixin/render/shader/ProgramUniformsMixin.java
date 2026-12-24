package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells a program of the game that has our light in it where the frame's data and the shared textures are. */
@Mixin(ShaderInstance.class)
public abstract class ProgramUniformsMixin {
	@Shadow
	@Final
	private int programId;
	@Shadow
	@Final
	private String name;

	@Inject(method = "updateLocations", at = @At("RETURN"))
	private void nitrogenium$connect(CallbackInfo ci) {
		if (Lighting.running() && GL20.glGetProgrami(programId, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) Lighting.refused(name);
		else Lighting.linked(programId);
	}

	/** Our shaders do without some of the game's values (its fog, its lights); it would say so for every one. */
	@WrapWithCondition(method = "updateLocations", at = @At(value = "INVOKE",
			target = "Lorg/slf4j/Logger;warn(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V"))
	private boolean nitrogenium$known(Logger logger, String message, Object a, Object b) {
		return !Lighting.running();
	}
}
