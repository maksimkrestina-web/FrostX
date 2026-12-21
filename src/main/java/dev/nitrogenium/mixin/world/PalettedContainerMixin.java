package dev.nitrogenium.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.util.BitStorage;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PaletteResize;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Chunk saving without garbage. Vanilla's {@code serialize} creates a fresh 16 KB int[] for every
 * chunk section it writes; in singleplayer (autosave, chunk unloading, world generation) that was
 * over half of all memory allocated by the background threads in our profile, and the source of
 * long garbage-collection pauses on phones. The array only lives until it is packed into the
 * section's long[] a few lines later, so each thread reuses one buffer instead.
 */
@Mixin(PalettedContainer.class)
public abstract class PalettedContainerMixin {
	@Unique
	private static final ThreadLocal<int[][]> nitrogenium$buffers = ThreadLocal.withInitial(() -> new int[2][]);

	@WrapOperation(method = "pack", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/chunk/PalettedContainer;reencodeContents(Lnet/minecraft/util/BitStorage;Lnet/minecraft/world/level/chunk/Palette;Lnet/minecraft/world/level/chunk/Palette;)[I"))
	@SuppressWarnings({"unchecked", "rawtypes"})
	private int[] nitrogenium$repackPooled(BitStorage storage, Palette from, Palette to, Operation<int[]> original) {
		int size = storage.getSize();
		int[][] slots = nitrogenium$buffers.get();
		int[] values;
		if (slots[0] != null && slots[0].length == size) values = slots[0];
		else if (slots[1] != null && slots[1].length == size) values = slots[1];
		else {
			values = new int[size];
			slots[1] = slots[0];
			slots[0] = values;
		}
		storage.unpack(values);
		PaletteResize listener = PaletteResize.noResizeExpected();
		int lastFrom = -1;
		int lastTo = -1;
		for (int i = 0; i < values.length; i++) {
			int v = values[i];
			if (v != lastFrom) {
				lastFrom = v;
				lastTo = to.idFor(from.valueFor(v), listener);
			}
			values[i] = lastTo;
		}
		return values;
	}
}
