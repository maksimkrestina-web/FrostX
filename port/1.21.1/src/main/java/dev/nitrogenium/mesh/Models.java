package dev.nitrogenium.mesh;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The model of a block at its place, quad by quad: with the variant and the small shift the place gives it, exactly as the chunk
 * builder draws it. For the far world, which shows what is not a cube this way near the game's own chunks. Any thread.
 */
public final class Models {
	/** Gets the quads. */
	public interface To {
		/** Side of the block that hides the quad if something stands there (as the game numbers them); -1: nothing does. */
		boolean hidden(int side);

		/** Corners in blocks from the block's own, texture coordinates (16 bits each, v above), whether it takes the biome's colour, how bright its side is, where it looks. */
		void quad(float[] at, int[] uv, boolean tinted, float shade, float nx, float ny, float nz);
	}

	private Models() {
	}

	/** False if only the game knows how to draw it. */
	public static boolean draw(BlockState s, int x, int y, int z, To to) {
		Looks looks = TopView.looks();
		if (looks == null) return false;
		Look k;
		try {
			k = looks.of(s);
		} catch (RuntimeException e) {
			return false;
		}
		BlockPos pos = new BlockPos(x, y, z);
		Part[] parts;
		if (k.pieces != null) {
			try {
				parts = looks.parts(k, s.getSeed(pos));
			} catch (RuntimeException e) {
				return false;
			}
		} else {
			if (k.parts == null || k.parts.length == 0) return false;
			parts = k.parts[k.upTo == null ? 0 : Mesher.pick(k, pos)];
		}
		if (parts.length == 0) return false;
		float dx = 0f, dy = 0f, dz = 0f;
		if (k.moved) {
			Vec3 by = s.getOffset(EmptyBlockGetter.INSTANCE, pos);
			dx = (float) by.x;
			dy = (float) by.y;
			dz = (float) by.z;
		}
		float[] at = new float[12];
		int[] uv = new int[4];
		for (Part p : parts) {
			for (int d = 0; d <= Part.ALWAYS; d++) {
				Side[] list = p.sides[d];
				if (list.length == 0 || d < Part.ALWAYS && to.hidden(d)) continue;
				for (Side q : list) {
					put(at, 0, q.xy0, q.z0, dx, dy, dz);
					put(at, 3, q.xy1, q.z1, dx, dy, dz);
					put(at, 6, q.xy2, q.z2, dx, dy, dz);
					put(at, 9, q.xy3, q.z3, dx, dy, dz);
					uv[0] = q.uv0;
					uv[1] = q.uv1;
					uv[2] = q.uv2;
					uv[3] = q.uv3;
					to.quad(at, uv, q.tint >= 0, looks.shade[q.shade], q.nx, q.ny, q.nz);
				}
			}
		}
		return true;
	}

	private static void put(float[] at, int i, int xy, int z, float dx, float dy, float dz) {
		at[i] = TopView.place(xy) + dx;
		at[i + 1] = TopView.place(xy >>> 16) + dy;
		at[i + 2] = TopView.place(z) + dz;
	}
}
