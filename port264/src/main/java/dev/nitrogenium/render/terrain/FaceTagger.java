package dev.nitrogenium.render.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import dev.nitrogenium.compat.VertexLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Writes the built-in terrain shader's material tag and colored-light code into a finished section layer.
 * <p>
 * Since 26.4 a layer is a list of 24-byte faces (packed position, colour, brightness, light, index of the
 * quad shape) followed by the quad shapes they share, and the vertex shader unpacks both. Two bytes of a
 * face are not used by the game: the top byte of the position (here: the light code) and the byte below
 * the colour (here: the tag), so nothing grows. Runs once per layer on the chunk build worker.
 */
public final class FaceTagger {
	private static final int LIGHT_CODE = 3, TAG = 4, SHAPE = 20;
	private static final ThreadLocal<BlockPos.MutableBlockPos> CELL = ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);

	private FaceTagger() {
	}

	/** @param ctx the section being built, or null when no terrain effect needs tags (the byte is still cleared: it holds stale memory) */
	public static void tag(ChunkSectionLayer layer, MeshData built, SectionContext ctx) {
		MeshData.DrawState params = built.drawState();
		if (!VertexLayout.isQuads(params)) return;
		int faces = params.vertexCount() / 4;
		int faceSize = layer.vertexBufferFaceSize(), shapeSize = layer.vertexBufferBakedFaceSize();
		ByteBuffer buf = built.vertexBuffer();
		int shapesBytes = buf.remaining() - faces * faceSize;
		if (faces <= 0 || buf.isReadOnly() || faceSize < SHAPE + 4 || shapesBytes < shapeSize || shapesBytes % shapeSize != 0) return;
		ByteBuffer b = buf.duplicate().order(ByteOrder.nativeOrder());
		int base = buf.position();
		if (ctx == null) {
			for (int f = 0; f < faces; f++) b.put(base + f * faceSize + TAG, (byte) 0);
			return;
		}
		int shapes = base + faces * faceSize, corner = shapeSize / 4;
		BlockPos.MutableBlockPos cell = CELL.get();
		for (int f = 0; f < faces; f++) {
			int at = base + f * faceSize;
			int packed = b.getInt(at);
			int s = shapes + b.getInt(at + SHAPE) * shapeSize;
			float x0 = b.getFloat(s), y0 = b.getFloat(s + 4), z0 = b.getFloat(s + 8);
			float cx = x0, cy = y0, cz = z0;
			for (int i = 1; i < 4; i++) {
				int p = s + i * corner;
				cx += b.getFloat(p);
				cy += b.getFloat(p + 4);
				cz += b.getFloat(p + 8);
			}
			cx = channel(packed) + cx * 0.25f;
			cy = channel(packed >> 8) + cy * 0.25f;
			cz = channel(packed >> 16) + cz * 0.25f;
			// the face's own normal from its corners
			int p1 = s + corner, p2 = s + 2 * corner;
			float ax = b.getFloat(p1) - x0, ay = b.getFloat(p1 + 4) - y0, az = b.getFloat(p1 + 8) - z0;
			float bx = b.getFloat(p2) - x0, by = b.getFloat(p2 + 4) - y0, bz = b.getFloat(p2 + 8) - z0;
			float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
			float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
			float inv = len > 1e-6f ? 1f / len : 0f;
			nx *= inv;
			ny *= inv;
			nz *= inv;
			int tag = 0;
			try {
				// the centre of a face, nudged against its normal, lies inside the block that owns it
				BlockState state = ctx.world.getBlockState(cell.set(ctx.ox + (int) Math.floor(cx - nx * 0.02f),
						ctx.oy + (int) Math.floor(cy - ny * 0.02f), ctx.oz + (int) Math.floor(cz - nz * 0.02f)));
				if (state.getBlock() instanceof LiquidBlock) {
					tag = state.getFluidState().is(FluidTags.WATER) ? TerrainMaterial.WATER : TerrainMaterial.NONE;
				} else {
					tag = TerrainMaterial.classify(state);
				}
			} catch (RuntimeException e) {
				// outside the copied region: untagged
			}
			b.put(at + TAG, (byte) tag);
			// light reaching the face comes from in front of it
			if (ctx.colors) {
				b.put(at + LIGHT_CODE, (byte) BlockLightColors.codeAt(ctx.ox + cx + nx * 0.5f, ctx.oy + cy + ny * 0.5f, ctx.oz + cz + nz * 0.5f));
			}
		}
	}

	/** One packed coordinate, as {@code unpackPosition} in core/terrain.vsh reads it. */
	private static float channel(int packed) {
		return ((packed & 0xFF) - 7) / 15f;
	}
}
