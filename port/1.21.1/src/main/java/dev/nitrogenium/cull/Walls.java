package dev.nitrogenium.cull;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.BitStorage;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.util.Arrays;

/**
 * Which blocks nothing can be seen through, a bit for each, for the sections near the camera. A section is read when a
 * line of sight first crosses it, and again when one of its blocks has changed. Render thread only.
 */
final class Walls {
	/** Sections counted in each direction before places repeat; lines of sight are far shorter. */
	private static final int SPAN = 16, SIZE = SPAN * SPAN * SPAN;
	/** Sections read per frame: turning around must not stop the picture. Until then they count as open. */
	private static final int PER_FRAME = 48;

	private final int[] x = new int[SIZE], y = new int[SIZE], z = new int[SIZE], frame = new int[SIZE], changes = new int[SIZE];
	private final LevelChunkSection[] section = new LevelChunkSection[SIZE];
	private final long[][] bits = new long[SIZE][];
	private final int[] raw = new int[4096];
	private final boolean[] solid = new boolean[4096];
	/** Places of sections in which something may have changed, to be read before the next look. */
	private final int[] stirred = new int[SIZE];
	private final boolean[] waits = new boolean[SIZE];
	private int stirs;
	private ClientLevel level;
	private int now, budget;
	/** Another wall than before: what was found out until now may be wrong. */
	private boolean changed;

	/** @return whether walls have changed since the last frame */
	boolean begin(ClientLevel level) {
		if (level != this.level) {
			this.level = level;
			Arrays.fill(section, null);
			Arrays.fill(bits, null);
			Arrays.fill(frame, 0);
			Arrays.fill(waits, false);
			stirs = 0;
		}
		now++;
		budget = PER_FRAME;
		int left = 0;
		for (int n = 0; n < stirs; n++) {
			int i = stirred[n];
			if (budget <= 0) {
				stirred[left++] = i;
				continue;
			}
			waits[i] = false;
			if (section[i] != null) at(x[i], y[i], z[i]);
		}
		stirs = left;
		boolean c = changed;
		changed = false;
		return c;
	}

	/** A section has to be drawn anew: maybe one of its blocks is another now. */
	void stirred(int sx, int sy, int sz) {
		int i = place(sx, sy, sz);
		if (waits[i] || section[i] == null || x[i] != sx || y[i] != sy || z[i] != sz) return;
		waits[i] = true;
		stirred[stirs++] = i;
	}

	private static int place(int sx, int sy, int sz) {
		return (sx & SPAN - 1) << 8 | (sz & SPAN - 1) << 4 | sy & SPAN - 1;
	}

	/** Bits of a section (y, z, x), null if one can see through all of it. */
	private long[] at(int sx, int sy, int sz) {
		int i = place(sx, sy, sz);
		if (frame[i] == now && x[i] == sx && y[i] == sy && z[i] == sz) return bits[i];
		LevelChunkSection s = find(sx, sy, sz);
		boolean same = x[i] == sx && y[i] == sy && z[i] == sz && section[i] == s;
		if (!same || s != null && changes[i] != ((Changes) s).nitrogenium$changes()) {
			if (budget-- <= 0) return null;
			x[i] = sx;
			y[i] = sy;
			z[i] = sz;
			section[i] = s;
			changes[i] = s == null ? 0 : ((Changes) s).nitrogenium$changes();
			long[] b = read(s);
			if (same && !Arrays.equals(b, bits[i])) changed = true;
			bits[i] = b;
		}
		frame[i] = now;
		return bits[i];
	}

	private LevelChunkSection find(int sx, int sy, int sz) {
		LevelChunk c = level.getChunkSource().getChunk(sx, sz, ChunkStatus.FULL, false);
		if (c == null) return null;
		int i = c.getSectionIndexFromSectionY(sy);
		return i < 0 || i >= c.getSectionsCount() ? null : c.getSection(i);
	}

	private long[] read(LevelChunkSection s) {
		if (s == null || s.hasOnlyAir()) return null;
		PalettedContainer.Data<BlockState> data = s.getStates().data;
		Palette<BlockState> palette = data.palette();
		BitStorage storage = data.storage();
		int kinds = palette.getSize();
		boolean listed = kinds <= solid.length, any = false;
		if (listed) {
			for (int k = 0; k < kinds; k++) any |= solid[k] = palette.valueFor(k).isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
			if (!any) return null;
		}
		storage.unpack(raw);
		long[] b = new long[64];
		for (int w = 0, n = 0; w < 64; w++) {
			long l = 0;
			for (int k = 0; k < 64; k++, n++) {
				int v = raw[n];
				if (listed ? v < kinds && solid[v] : palette.valueFor(v).isSolidRender(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) l |= 1L << k;
			}
			b[w] = l;
		}
		return b;
	}

	boolean solid(int bx, int by, int bz) {
		long[] b = at(bx >> 4, by >> 4, bz >> 4);
		int i = (by & 15) << 8 | (bz & 15) << 4 | bx & 15;
		return b != null && (b[i >> 6] >>> i & 1) != 0;
	}

	/** Whether nothing solid lies strictly between two points. */
	boolean open(double x0, double y0, double z0, double x1, double y1, double z1) {
		int bx = (int) Math.floor(x0), by = (int) Math.floor(y0), bz = (int) Math.floor(z0);
		int tx = (int) Math.floor(x1), ty = (int) Math.floor(y1), tz = (int) Math.floor(z1);
		double dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
		int stepX = dx > 0 ? 1 : -1, stepY = dy > 0 ? 1 : -1, stepZ = dz > 0 ? 1 : -1;
		double wideX = dx == 0 ? 1e30 : Math.abs(1 / dx), wideY = dy == 0 ? 1e30 : Math.abs(1 / dy), wideZ = dz == 0 ? 1e30 : Math.abs(1 / dz);
		double nextX = dx == 0 ? 1e30 : (dx > 0 ? bx + 1 - x0 : x0 - bx) * wideX;
		double nextY = dy == 0 ? 1e30 : (dy > 0 ? by + 1 - y0 : y0 - by) * wideY;
		double nextZ = dz == 0 ? 1e30 : (dz > 0 ? bz + 1 - z0 : z0 - bz) * wideZ;
		int steps = Math.abs(tx - bx) + Math.abs(ty - by) + Math.abs(tz - bz);
		int sx = bx >> 4, sy = by >> 4, sz = bz >> 4;
		long[] b = at(sx, sy, sz);
		for (int n = 1; n < steps; n++) {
			if (nextX < nextY && nextX < nextZ) {
				bx += stepX;
				nextX += wideX;
			} else if (nextY < nextZ) {
				by += stepY;
				nextY += wideY;
			} else {
				bz += stepZ;
				nextZ += wideZ;
			}
			if ((bx >> 4 ^ sx | by >> 4 ^ sy | bz >> 4 ^ sz) != 0) b = at(sx = bx >> 4, sy = by >> 4, sz = bz >> 4);
			if (b == null) continue;
			int i = (by & 15) << 8 | (bz & 15) << 4 | bx & 15;
			if ((b[i >> 6] >>> i & 1) != 0) return false;
		}
		return true;
	}

	/** Forgets the world. */
	void leave() {
		if (level != null) begin(null);
	}
}
