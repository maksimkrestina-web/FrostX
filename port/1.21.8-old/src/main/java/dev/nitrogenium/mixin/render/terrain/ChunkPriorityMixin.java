package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.terrain.ChunkStreaming;
import net.minecraft.client.renderer.chunk.CompileTaskDynamicQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Position;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Builds chunk sections in front of the camera before those behind it. */
@Mixin(CompileTaskDynamicQueue.class)
public abstract class ChunkPriorityMixin {
	@Shadow
	@Final
	private List<?> tasks;
	@Shadow
	private volatile int size;

	/**
	 * Before 1.21.9 {@code poll} drops cancelled tasks without counting them out, so the queue looks busy
	 * until the next reload although nothing is left to build. The method holds the queue's lock.
	 */
	@Inject(method = "poll", at = @At("RETURN"))
	private void nitrogenium$countCancelled(Vec3 camera, CallbackInfoReturnable<?> cir) {
		size = tasks.size();
	}

	@WrapOperation(method = "poll",
			at = @At(value = "INVOKE",
					target = "Lnet/minecraft/core/BlockPos;distToCenterSqr(Lnet/minecraft/core/Position;)D"))
	private double nitrogenium$cameraPriority(BlockPos origin, Position camera, Operation<Double> original) {
		if (!NitrogeniumConfig.get().cameraPriorityRebuilds) {
			return original.call(origin, camera);
		}
		return ChunkStreaming.priorityScore(origin.getX(), origin.getY(), origin.getZ(),
				camera.x(), camera.y(), camera.z());
	}
}
