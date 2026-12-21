package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.render.terrain.ChunkStreaming;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Queue;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;

/**
 * Vanilla {@code upload()} is: {@code while ((r = uploadQueue.poll()) != null) r.run();} followed by
 * closing retired render data. Nitrogenium ends the first loop early (poll returns null) once the frame
 * budget is spent; the rest of the method, and the remaining uploads next frame, run unchanged.
 */
@Mixin(SectionRenderDispatcher.class)
public abstract class ChunkUploadBudgetMixin {
	@Inject(method = "uploadAllPendingUploads()V", at = @At("HEAD"))
	private void nitrogenium$beginUploads(CallbackInfo ci) {
		ChunkStreaming.beginFrame();
	}

	@WrapOperation(method = "uploadAllPendingUploads()V",
			at = @At(value = "INVOKE", target = "Ljava/util/Queue;poll()Ljava/lang/Object;", ordinal = 0))
	private Object nitrogenium$budgetedPoll(Queue<?> uploadQueue, Operation<Object> original) {
		return ChunkStreaming.mayUploadMore(uploadQueue) ? original.call(uploadQueue) : null;
	}
}
