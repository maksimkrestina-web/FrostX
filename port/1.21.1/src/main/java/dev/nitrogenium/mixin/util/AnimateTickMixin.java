package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.nitrogenium.core.biome.AmbientBiomes;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The search for torches, water drips and biome particles around the player looks at 1334 random blocks per
 * tick; in a CI profile it was the largest single item of the render thread. Same blocks, same particles, but
 * without a biome search for each of them when no biome nearby has particles, and with a cheaper random source.
 */
@Mixin(ClientLevel.class)
public abstract class AnimateTickMixin {
	@Inject(method = "animateTick", at = @At("HEAD"))
	private void nitrogenium$scanBiomes(int x, int y, int z, CallbackInfo ci) {
		AmbientBiomes.begin((ClientLevel) (Object) this, x, y, z);
	}

	/** The game's shared random generator is safe for many threads, at a price per number; here one thread draws thousands. */
	@WrapOperation(method = "animateTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/RandomSource;create()Lnet/minecraft/util/RandomSource;"))
	private RandomSource nitrogenium$fastRandom(Operation<RandomSource> original) {
		return RandomSource.createNewThreadLocalInstance();
	}

	@ModifyExpressionValue(method = "doAnimateTick", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
			target = "Lnet/minecraft/client/multiplayer/ClientLevel;random:Lnet/minecraft/util/RandomSource;"))
	private RandomSource nitrogenium$localRandom(RandomSource shared, @Local(argsOnly = true) RandomSource random) {
		return random;
	}

	@WrapOperation(method = "doAnimateTick", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/multiplayer/ClientLevel;getBiome(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Holder;"))
	@SuppressWarnings("unchecked")
	private net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> nitrogenium$ambientBiome(ClientLevel self, BlockPos pos,
			Operation<net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>> original) {
		Object known = AmbientBiomes.known();
		if (known != null) return (net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>) known;
		net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> biome = original.call(self, pos);
		AmbientBiomes.remember(biome);
		return biome;
	}
}
