package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.terrain.ChunkStreaming;
import net.minecraft.client.renderer.chunk.CompileTaskDynamicQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Position;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Builds chunk sections in front of the camera before those behind it. */
@Mixin(CompileTaskDynamicQueue.class)
public abstract class ChunkPriorityMixin {
	@WrapOperation(method = "poll",
			at = @At(value = "INVOKE",
					target = "Lnet/minecraft/core/BlockPos;getSquaredDistance(Lnet/minecraft/core/Position;)D"))
	private double nitrogenium$cameraPriority(BlockPos origin, Position camera, Operation<Double> original) {
		if (!NitrogeniumConfig.get().cameraPriorityRebuilds) {
			return original.call(origin, camera);
		}
		return ChunkStreaming.priorityScore(origin.getX(), origin.getY(), origin.getZ(),
				camera.x(), camera.y(), camera.z());
	}
}
