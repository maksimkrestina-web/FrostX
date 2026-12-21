package dev.nitrogenium.mixin.cull;

import net.minecraft.world.level.block.LeavesBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LeavesBlock.class)
public interface LeavesBlockAccess {
	@Accessor("cutoutLeaves")
	static boolean cutout() {
		throw new AssertionError();
	}
}
