package dev.nitrogenium.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.nitrogenium.governor.Budget;
import net.minecraft.client.multiplayer.ChunkBatchSizeCalculator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game asks for as many chunks as it can unpack in seven milliseconds of a tick; on a phone that is a frame of its own. */
@Mixin(ChunkBatchSizeCalculator.class)
public abstract class ChunkBatchSizeMixin {
	@ModifyExpressionValue(method = "getDesiredChunksPerTick", at = @At(value = "CONSTANT", args = "doubleValue=7000000.0"), require = 0)
	private double nitrogenium$less(double nanos) {
		return Budget.packets(nanos);
	}
}
