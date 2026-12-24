package dev.nitrogenium.mixin.cull;

import dev.nitrogenium.cull.Changes;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Counts the changes of a section, so what was read from it is known to be outdated. */
@Mixin(LevelChunkSection.class)
public abstract class LevelChunkSectionMixin implements Changes {
	@Unique
	private int nitrogenium$changes;

	@Inject(method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("RETURN"))
	private void nitrogenium$set(CallbackInfoReturnable<Object> cir) {
		nitrogenium$changes++;
	}

	@Inject(method = "read", at = @At("RETURN"))
	private void nitrogenium$read(CallbackInfo ci) {
		nitrogenium$changes++;
	}

	@Override
	public int nitrogenium$changes() {
		return nitrogenium$changes;
	}
}
