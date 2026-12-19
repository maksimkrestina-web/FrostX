package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.terrain.ChunkStreaming;
import net.minecraft.client.render.chunk.ChunkRenderTaskScheduler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Position;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Builds chunk sections in front of the camera before those behind it. */
@Mixin(ChunkRenderTaskScheduler.class)
public abstract class ChunkPriorityMixin {
	@WrapOperation(method = "dequeueNearest",
			at = @At(value = "INVOKE",
					target = "Lnet/minecraft/util/math/BlockPos;getSquaredDistance(Lnet/minecraft/util/math/Position;)D"))
	private double nitrogenium$cameraPriority(BlockPos origin, Position camera, Operation<Double> original) {
		if (!NitrogeniumConfig.get().cameraPriorityRebuilds) {
			return original.call(origin, camera);
		}
		return ChunkStreaming.priorityScore(origin.getX(), origin.getY(), origin.getZ(),
				camera.getX(), camera.getY(), camera.getZ());
	}
}
