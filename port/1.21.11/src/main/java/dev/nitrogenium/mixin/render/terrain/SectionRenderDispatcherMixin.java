package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalLongRef;
import dev.nitrogenium.governor.Budget;
import java.util.Queue;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Finished sections go to the graphics card a few in each frame, not all that have come together. */
@Mixin(SectionRenderDispatcher.class)
public abstract class SectionRenderDispatcherMixin {
	@Shadow
	private volatile boolean closed;

	@WrapOperation(method = "uploadAllPendingUploads", at = @At(value = "INVOKE", target = "Ljava/util/Queue;poll()Ljava/lang/Object;", ordinal = 0))
	private Object nitrogenium$some(Queue<?> uploads, Operation<Object> original, @Share("until") LocalLongRef until) {
		if (!closed) {
			if (until.get() == 0L) until.set(Budget.uploads());
			else if (System.nanoTime() > until.get()) return null;
		}
		return original.call(uploads);
	}
}
