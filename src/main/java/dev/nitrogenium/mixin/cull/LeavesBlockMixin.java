package dev.nitrogenium.mixin.cull;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.world.level.block.LeavesBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Leaves culling: faces between two leaf blocks are not meshed, even with see-through (cutout)
 * leaves. Vanilla only does this with opaque "fast" leaves; a forest canopy otherwise keeps
 * every inner face, which is the bulk of its geometry.
 * <p>
 * Modifies the value vanilla reads instead of replacing the field access, so other mods that
 * change the same check still apply (no allocation, runs on the meshing threads).
 */
@Mixin(LeavesBlock.class)
public abstract class LeavesBlockMixin {
	@ModifyExpressionValue(method = "skipRendering", at = @At(value = "FIELD",
			target = "Lnet/minecraft/world/level/block/LeavesBlock;cutoutLeaves:Z", opcode = org.objectweb.asm.Opcodes.GETSTATIC))
	private boolean nitrogenium$cullInnerLeaves(boolean cutout) {
		return cutout && !NitrogeniumConfig.get().leavesCulling;
	}
}
