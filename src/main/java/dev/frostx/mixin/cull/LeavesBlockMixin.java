package dev.frostx.mixin.cull;

import dev.frostx.config.FrostXConfig;
import net.minecraft.block.LeavesBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Leaves culling: faces between two leaf blocks are not meshed, even with see-through (cutout)
 * leaves. Vanilla only does this with opaque "fast" leaves; a forest canopy otherwise keeps
 * every inner face, which is the bulk of its geometry.
 */
@Mixin(LeavesBlock.class)
public abstract class LeavesBlockMixin {
	@Redirect(method = "isSideInvisible", at = @At(value = "FIELD",
			target = "Lnet/minecraft/block/LeavesBlock;cutoutLeaves:Z", opcode = org.objectweb.asm.Opcodes.GETSTATIC))
	private boolean frostx$cullInnerLeaves() {
		return LeavesBlockAccess.cutout() && !FrostXConfig.get().leavesCulling;
	}
}
