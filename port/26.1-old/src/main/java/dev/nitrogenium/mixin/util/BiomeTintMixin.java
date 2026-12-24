package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.nitrogenium.core.biome.BiomeArea;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Grass, leaves and water take the average colour of the biomes around each block (25 biome searches per
 * block column with the default blend radius). In a CI profile that was a quarter of all worker thread time.
 * Away from biome borders all of them give the same biome, which {@link BiomeArea} finds out much faster.
 */
@Mixin(ClientLevel.class)
public abstract class BiomeTintMixin {
	@WrapMethod(method = "calculateBlockTint")
	private int nitrogenium$fastTint(BlockPos pos, ColorResolver resolver, Operation<Integer> original) {
		int radius = Minecraft.getInstance().options.biomeBlendRadius().get();
		int x = pos.getX(), z = pos.getZ();
		Holder<Biome> holder = radius <= 0 ? null
				: BiomeArea.single(((ClientLevel) (Object) this).getBiomeManager(), x - radius, x + radius, pos.getY(), z - radius, z + radius);
		if (holder == null) return original.call(pos, resolver);
		Biome biome = holder.value();
		// a biome may still colour blocks by position (swamp grass): every block is asked, as in the original
		int r = 0, g = 0, bl = 0;
		for (int bz = z - radius; bz <= z + radius; bz++) {
			for (int bx = x - radius; bx <= x + radius; bx++) {
				int c = resolver.getColor(biome, bx, bz);
				r += c >> 16 & 255;
				g += c >> 8 & 255;
				bl += c & 255;
			}
		}
		int n = (radius * 2 + 1) * (radius * 2 + 1);
		return 0xFF000000 | (r / n & 255) << 16 | (g / n & 255) << 8 | bl / n & 255;
	}
}
