package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.render.terrain.SectionFlood;
import java.util.BitSet;
import java.util.EnumSet;
import java.util.Set;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Visibility between the faces of a chunk section, worked out by {@link SectionFlood}. */
@Mixin(VisGraph.class)
public abstract class VisGraphMixin {
	@Shadow
	@Final
	private BitSet bitSet;

	@Unique
	private SectionFlood nitrogenium$flood;

	/** Filled blocks are marked in the game's set too: it looks there for the next start. */
	@Inject(method = "floodFill", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$flood(int start, CallbackInfoReturnable<Set<Direction>> cir) {
		SectionFlood flood = nitrogenium$flood;
		if (flood == null) flood = nitrogenium$flood = SectionFlood.of(bitSet);
		EnumSet<Direction> faces = EnumSet.noneOf(Direction.class);
		int bits = flood.fill(start);
		for (Direction d : nitrogenium$DIRECTIONS) if ((bits >> d.get3DDataValue() & 1) != 0) faces.add(d);
		bitSet.or(flood.closed());
		cir.setReturnValue(faces);
	}

	@Unique
	private static final Direction[] nitrogenium$DIRECTIONS = Direction.values();
}
