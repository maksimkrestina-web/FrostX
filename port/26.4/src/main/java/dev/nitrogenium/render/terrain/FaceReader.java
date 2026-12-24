package dev.nitrogenium.render.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.lwjgl.system.MemoryUtil;

/**
 * Since 26.4 the game builds a list of faces and the quad shapes they share instead of vertices. This writes them out as
 * vertices again: x y z (floats), colour (bytes), u v (floats), light of lamps and sky (shorts). While the built-in
 * shaders run, the vertices also get what those need to know about a block, see {@link TerrainMaterial}. One for each
 * thread that builds chunks.
 */
public final class FaceReader implements AutoCloseable {
	public static final int STRIDE = 28, POSITION = 0, COLOR = 12, TEXTURE = 16, LIGHT = 24;

	private final BlockPos.MutableBlockPos cell = new BlockPos.MutableBlockPos();
	private final float[] x = new float[4], y = new float[4], z = new float[4];
	private BlockLightColors.Lamps lamps;
	private long memory, room;

	/**
	 * Four vertices for each face, in memory that is valid until the next call.
	 *
	 * @param ctx the section being built, or null while the lighting is off
	 */
	public long read(ChunkSectionLayer layer, MeshData built, SectionContext ctx) {
		int faces = built.drawState().vertexCount() / 4, faceSize = layer.vertexBufferFaceSize(), shapeSize = layer.vertexBufferBakedFaceSize(), corner = shapeSize / 4;
		long need = faces * 4L * STRIDE;
		if (room < need) {
			if (memory != 0) MemoryUtil.nmemFree(memory);
			memory = MemoryUtil.nmemAllocChecked(room = need + need / 2);
		}
		boolean translucent = layer == ChunkSectionLayer.TRANSLUCENT;
		lamps = ctx != null && ctx.colors ? BlockLightColors.lamps() : null;
		long from = MemoryUtil.memAddress(built.vertexBuffer()), shapes = from + (long) faces * faceSize;
		for (int f = 0; f < faces; f++) {
			long at = from + (long) f * faceSize, out = memory + f * 4L * STRIDE;
			int packed = MemoryUtil.memGetInt(at), tint = MemoryUtil.memGetInt(at + 4) >>> 8, brightness = MemoryUtil.memGetInt(at + 8);
			long light = MemoryUtil.memGetLong(at + 12), shape = shapes + (long) MemoryUtil.memGetInt(at + 20) * shapeSize;
			float px = channel(packed), py = channel(packed >> 8), pz = channel(packed >> 16);
			for (int i = 0; i < 4; i++) {
				long p = shape + (long) i * corner, v = out + (long) i * STRIDE;
				MemoryUtil.memPutFloat(v, x[i] = px + MemoryUtil.memGetFloat(p));
				MemoryUtil.memPutFloat(v + 4, y[i] = py + MemoryUtil.memGetFloat(p + 4));
				MemoryUtil.memPutFloat(v + 8, z[i] = pz + MemoryUtil.memGetFloat(p + 8));
				MemoryUtil.memPutLong(v + TEXTURE, MemoryUtil.memGetLong(p + 12));
				int two = (int) (light >>> 16 * i) & 0xFFFF;
				MemoryUtil.memPutInt(v + LIGHT, two & 255 | two >> 8 << 16);
				int b = brightness >>> 8 * i & 255;
				MemoryUtil.memPutInt(v + COLOR, shaded(tint & 255, b) | shaded(tint >> 8 & 255, b) << 8 | shaded(tint >> 16 & 255, b) << 16 | 0xFF000000);
			}
			if (ctx != null) tag(out, tint, brightness, ctx, translucent);
		}
		return memory;
	}

	private static int shaded(int color, int brightness) {
		return (color * brightness + 127) / 255;
	}

	/** The colour keeps the block's tint only; what the block is, how open the corners are and the colour of the lamps go where the shaders look. */
	private void tag(long v, int tint, int brightness, SectionContext ctx, boolean translucent) {
		// the face's own normal from its corners
		float ax = x[1] - x[0], ay = y[1] - y[0], az = z[1] - z[0], bx = x[2] - x[0], by = y[2] - y[0], bz = z[2] - z[0];
		float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx, length = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
		float inv = length > 1e-6f ? 1f / length : 0f;
		nx *= inv;
		ny *= inv;
		nz *= inv;
		// the centre of a face, nudged against its normal, lies inside the block that owns it
		int cx = ctx.ox + (int) Math.floor((x[0] + x[1] + x[2] + x[3]) * 0.25f - nx * 0.02f), cy = ctx.oy + (int) Math.floor((y[0] + y[1] + y[2] + y[3]) * 0.25f - ny * 0.02f),
				cz = ctx.oz + (int) Math.floor((z[0] + z[1] + z[2] + z[3]) * 0.25f - nz * 0.02f);
		int tag;
		try {
			BlockState state = ctx.world.getBlockState(cell.set(cx, cy, cz));
			if (state.getBlock() instanceof LiquidBlock) {
				tag = state.getFluidState().is(FluidTags.WATER) ? TerrainMaterial.WATER : TerrainMaterial.EMISSIVE + 15;
			} else if (translucent && state.getFluidState().is(FluidTags.WATER) && !(state.getBlock() instanceof HalfTransparentBlock)) {
				tag = TerrainMaterial.WATER; // the water around seagrass, kelp, waterlogged slabs...
			} else {
				tag = TerrainMaterial.classify(state);
			}
		} catch (RuntimeException e) {
			return; // outside of what this thread can see: untagged
		}
		float dx = Math.abs(nx), dy = Math.abs(ny), dz = Math.abs(nz), shade = dy >= dx && dy >= dz ? ny >= 0f ? 1f : 0.5f : dz >= dx ? 0.8f : 0.6f;
		for (int i = 0; i < 4; i++, v += STRIDE) {
			int alpha = tag == 0 ? 255 : TerrainMaterial.alpha(tag, y[i] - (cy - ctx.oy), 0f);
			MemoryUtil.memPutInt(v + COLOR, tint & 0xFFFFFF | alpha << 24);
			int light = MemoryUtil.memGetInt(v + LIGHT), open = 1 + Math.round(Math.min(1f, (brightness >>> 8 * i & 255) / (255f * shade)) * 14f);
			light |= open << 28;
			if (lamps != null && (light & 255) != 0) {
				// light reaching the corner comes from in front of the face
				int color = lamps.at(ctx.ox + x[i] + nx * 0.5f, ctx.oy + y[i] + ny * 0.5f, ctx.oz + z[i] + nz * 0.5f);
				if (color != 0) light |= (color & 0xFF) << 8 | (color >> 8 & 15) << 24;
			}
			MemoryUtil.memPutInt(v + LIGHT, light);
		}
	}

	/** One packed coordinate, as {@code unpackPosition} in core/terrain.vsh reads it. */
	private static float channel(int packed) {
		return ((packed & 0xFF) - 7) / 15f;
	}

	@Override
	public void close() {
		if (memory != 0) MemoryUtil.nmemFree(memory);
		memory = room = 0;
	}
}
