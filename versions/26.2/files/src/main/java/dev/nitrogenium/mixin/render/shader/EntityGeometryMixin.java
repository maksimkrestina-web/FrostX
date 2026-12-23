package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.render.light.EntityCapture;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Entity shadows: since 26.2 all entity and block-entity geometry of the world is built in one step before anything is drawn. */
@Mixin(LevelRenderer.class)
public abstract class EntityGeometryMixin {
	@WrapOperation(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;prepareFrame(Lnet/minecraft/client/renderer/SubmitNodeStorage;)Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;"))
	private FeatureRenderDispatcher.PreparedFrame nitrogenium$capture(FeatureRenderDispatcher dispatcher, SubmitNodeStorage nodes,
			Operation<FeatureRenderDispatcher.PreparedFrame> original) {
		EntityCapture.begin();
		try {
			return original.call(dispatcher, nodes);
		} finally {
			EntityCapture.end();
		}
	}
}
