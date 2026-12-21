package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.render.terrain.SnapshotPool;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Section snapshot copies take their array from the pool (only while {@link SnapshotPool} captures). */
@Mixin(SimpleBitStorage.class)
public abstract class PackedIntegerArrayPoolMixin {
	@Shadow
	@Final
	private long[] data;
	@Shadow
	@Final
	private int bits;
	@Shadow
	@Final
	private int size;

	@Inject(method = "copy", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$pooledCopy(CallbackInfoReturnable<BitStorage> cir) {
		long[] copy = SnapshotPool.copyIfCapturing(data);
		if (copy != null) cir.setReturnValue(new SimpleBitStorage(bits, size, copy));
	}
}
