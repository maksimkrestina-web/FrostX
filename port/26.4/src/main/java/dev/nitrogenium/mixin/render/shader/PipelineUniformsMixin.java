package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.renderpearl.api.pipeline.SpvModule;
import dev.nitrogenium.compat.GamePrograms;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game refuses a shader with a uniform its pipeline does not declare: ours are kept out of that check. */
@Mixin(PipelineBuilder.class)
public abstract class PipelineUniformsMixin {
	@WrapOperation(method = "generateBackendCreateInfo", at = @At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/api/pipeline/SpvModule$Reflection;descriptors()Ljava/util/List;"))
	private List<SpvModule.Reflection.Descriptor> nitrogenium$own(SpvModule.Reflection stage, Operation<List<SpvModule.Reflection.Descriptor>> original) {
		return GamePrograms.separate(original.call(stage));
	}
}
