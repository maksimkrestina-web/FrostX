package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.terrain.ChunkStreaming;
import dev.nitrogenium.render.terrain.FaceRangeCarrier;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.PriorityBlockingQueue;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla's {@code uploadAllPendingUploads()} is {@code while ((r = toUpload.poll()) != null) r.run();}.
 * Nitrogenium ends the loop early (poll returns null) once the frame budget is spent; the remaining
 * uploads run next frame.
 */
@Mixin(SectionRenderDispatcher.class)
public abstract class ChunkUploadBudgetMixin {
	@Shadow
	@Final
	@Mutable
	private Queue<SectionRenderDispatcher.RenderSection.CompileTask> toBatchLowPriority;

	/**
	 * 1.21.1 builds ordinary sections first come, first served and only retried ones by distance. With
	 * camera priority on, all of them go by score (tasks compare by the distance given at creation).
	 */
	@Inject(method = "<init>", at = @At("RETURN"))
	private void nitrogenium$orderedQueue(CallbackInfo ci) {
		if (NitrogeniumConfig.get().cameraPriorityRebuilds) toBatchLowPriority = new PriorityBlockingQueue<>();
	}

	@Inject(method = "uploadAllPendingUploads", at = @At("HEAD"))
	private void nitrogenium$beginUploads(CallbackInfo ci) {
		ChunkStreaming.beginFrame();
	}

	@WrapOperation(method = "uploadAllPendingUploads",
			at = @At(value = "INVOKE", target = "Ljava/util/Queue;poll()Ljava/lang/Object;"))
	private Object nitrogenium$budgetedPoll(Queue<?> uploadQueue, Operation<Object> original) {
		return ChunkStreaming.mayUploadMore(uploadQueue) ? original.call(uploadQueue) : null;
	}

	@WrapOperation(method = "uploadSectionLayer", at = @At(value = "INVOKE",
			target = "Ljava/util/concurrent/CompletableFuture;runAsync(Ljava/lang/Runnable;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"))
	private CompletableFuture<Void> nitrogenium$urgentUpload(Runnable upload, Executor executor, Operation<CompletableFuture<Void>> original,
			@Local(argsOnly = true) VertexBuffer buffer) {
		if (((FaceRangeCarrier) buffer).nitrogenium$takeUrgent()) upload = ChunkStreaming.urgent(upload);
		return original.call(upload, executor);
	}
}
