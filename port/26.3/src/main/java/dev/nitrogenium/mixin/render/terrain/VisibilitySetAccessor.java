package dev.nitrogenium.mixin.render.terrain;

import net.minecraft.client.renderer.chunk.VisibilitySet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.BitSet;

/** Which faces of a section see each other: one bit per pair, the engine uses the same order. */
@Mixin(VisibilitySet.class)
public interface VisibilitySetAccessor {
	@Accessor("data")
	BitSet nitrogenium$data();
}
