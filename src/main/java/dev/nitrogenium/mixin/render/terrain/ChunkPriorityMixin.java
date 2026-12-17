package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.terrain.ChunkStreaming;
import net.minecraft.client.render.chunk.ChunkRenderTaskScheduler;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Position;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Builds chunk sections in front of the camera before those behind it. */
@Mixin(ChunkRenderTaskScheduler.class)
public abstract class ChunkPriorityMixin {
	@Redirect(method = "dequeueNearest",
			at = @At(value = "INVOKE",
					target = "Lnet/minecraft/util/math/BlockPos;getSquaredDistance(Lnet/minecraft/util/math/Position;)D"))
	private double nitrogenium$cameraPriority(BlockPos origin, Position camera) {
		if (!NitrogeniumConfig.get().cameraPriorityRebuilds) {
			return origin.getSquaredDistance(camera);
		}
		return ChunkStreaming.priorityScore(origin.getX(), origin.getY(), origin.getZ(),
				camera.getX(), camera.getY(), camera.getZ());
	}
}
