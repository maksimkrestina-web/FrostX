package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.render.terrain.ChunkStreaming;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;

/**
 * Sections the player changed (a block placed or broken: {@code scheduleRebuild(true)}) mark their
 * next mesh upload as urgent, so the time-budgeted upload queue does not leave a hole in the world
 * for many frames while chunks stream in. Written on the render thread, read on the build worker.
 */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class BuiltChunkUrgentUploadMixin {
	@Unique
	private volatile boolean nitrogenium$urgentUpload;

	@Inject(method = "setDirty(Z)V", at = @At("HEAD"))
	private void nitrogenium$markUrgent(boolean important, CallbackInfo ci) {
		if (important) {
			nitrogenium$urgentUpload = true;
			// a block next to the player changed: occlusion results behind it are no longer trusted
			dev.nitrogenium.render.cull.OcclusionCuller.onBlockChanged();
		}
	}

	@WrapOperation(method = "upload", at = @At(value = "INVOKE",
			target = "Ljava/util/concurrent/CompletableFuture;runAsync(Ljava/lang/Runnable;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"))
	private CompletableFuture<Void> nitrogenium$urgentUpload(Runnable upload, Executor executor, Operation<CompletableFuture<Void>> original) {
		if (nitrogenium$urgentUpload) {
			nitrogenium$urgentUpload = false;
			upload = ChunkStreaming.urgent(upload);
		}
		return original.call(upload, executor);
	}
}
