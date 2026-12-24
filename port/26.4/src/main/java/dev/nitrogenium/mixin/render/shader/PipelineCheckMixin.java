package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.pipeline.SpvModule;
import com.mojang.renderpearl.frontend.shaders.PipelineValidator;
import dev.nitrogenium.compat.GamePrograms;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The second check of a shader's uniforms against its pipeline, see {@link PipelineUniformsMixin}. */
@Mixin(PipelineValidator.class)
public abstract class PipelineCheckMixin {
	@WrapOperation(method = "validatePipelineCreateInfo", at = @At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/api/pipeline/SpvModule$Reflection;descriptors()Ljava/util/List;"))
	private static List<SpvModule.Reflection.Descriptor> nitrogenium$own(SpvModule.Reflection stage, Operation<List<SpvModule.Reflection.Descriptor>> original) {
		return GamePrograms.separate(original.call(stage));
	}
}
