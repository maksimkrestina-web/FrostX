package dev.nitrogenium.render.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Writes the built-in terrain shader's material tag (vertex alpha) and colored-light code (high byte
 * of block light) into a finished section layer mesh. Runs once per layer on the chunk build worker,
 * right after meshing and before the quads are reordered or shifted, so the BufferBuilder needs no
 * hook on every vertex it writes (that hook used to run for every vertex of every buffer in the game:
 * GUI, text, entities and chunks alike).
 */
public final class MaterialTagger {
	private static final ThreadLocal<BlockPos.MutableBlockPos> CELL = ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);

	private MaterialTagger() {
	}

	/** Worker thread, inside {@code SectionBuilder.build} of the section {@code ctx} describes. */
	public static void tag(MeshData built, SectionContext ctx, boolean translucent) {
		MeshData.DrawState params = built.drawState();
		if (params.mode() != VertexFormat.Mode.QUADS) return;
		VertexFormat format = params.format();
		if (!format.contains(VertexFormatElement.POSITION) || !format.contains(VertexFormatElement.COLOR)
				|| !format.contains(VertexFormatElement.UV2)
				|| VertexFormatElement.POSITION.type() != VertexFormatElement.Type.FLOAT) return;
		int stride = format.getVertexSize();
		int quads = params.vertexCount() / 4;
		ByteBuffer buf = built.vertexBuffer();
		if (quads <= 0 || buf.isReadOnly() || buf.remaining() < quads * 4 * stride) return;

		ByteBuffer b = buf.duplicate().order(ByteOrder.nativeOrder());
		int base = buf.position();
		int posOff = format.getOffset(VertexFormatElement.POSITION);
		int colorOff = format.getOffset(VertexFormatElement.COLOR);
		int lightOff = format.getOffset(VertexFormatElement.UV2);
		boolean byteNormal = format.contains(VertexFormatElement.NORMAL)
				&& VertexFormatElement.NORMAL.type() == VertexFormatElement.Type.BYTE;
		int normalOff = byteNormal ? format.getOffset(VertexFormatElement.NORMAL) : -1;
		BlockPos.MutableBlockPos cell = CELL.get();

		for (int q = 0; q < quads; q++) {
			int v0 = base + q * 4 * stride;
			float cx = 0f, cy = 0f, cz = 0f;
			for (int i = 0; i < 4; i++) {
				int p = v0 + i * stride + posOff;
				cx += b.getFloat(p);
				cy += b.getFloat(p + 4);
				cz += b.getFloat(p + 8);
			}
			cx *= 0.25f;
			cy *= 0.25f;
			cz *= 0.25f;
			float nx, ny, nz;
			if (normalOff >= 0) {
				int n = v0 + normalOff;
				nx = b.get(n) / 127f;
				ny = b.get(n + 1) / 127f;
				nz = b.get(n + 2) / 127f;
			} else {
				// no normal attribute: the face's own normal from its corners, with the same winding
				// FaceSorter relies on. Without it a face centre lies exactly on the block border and
				// +X/+Y/+Z faces were tagged with the block in FRONT of them (grass under a flower
				// swayed like the flower, the side of a leaf-covered block got the leaves' tag)
				int p0 = v0 + posOff;
				float ax = b.getFloat(p0 + stride) - b.getFloat(p0), ay = b.getFloat(p0 + stride + 4) - b.getFloat(p0 + 4),
						az = b.getFloat(p0 + stride + 8) - b.getFloat(p0 + 8);
				float bx2 = b.getFloat(p0 + 2 * stride) - b.getFloat(p0), by2 = b.getFloat(p0 + 2 * stride + 4) - b.getFloat(p0 + 4),
						bz2 = b.getFloat(p0 + 2 * stride + 8) - b.getFloat(p0 + 8);
				nx = ay * bz2 - az * by2;
				ny = az * bx2 - ax * bz2;
				nz = ax * by2 - ay * bx2;
				float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
				if (len > 1e-6f) {
					nx /= len;
					ny /= len;
					nz /= len;
				} else {
					nx = ny = nz = 0f;
				}
			}
			// the centre of a face, nudged against its normal, lies inside the block that owns it
			int bx = ctx.ox + (int) Math.floor(cx - nx * 0.02f);
			int by = ctx.oy + (int) Math.floor(cy - ny * 0.02f);
			int bz = ctx.oz + (int) Math.floor(cz - nz * 0.02f);
			BlockState state;
			try {
				state = ctx.world.getBlockState(cell.set(bx, by, bz));
			} catch (Throwable t) {
				continue;
			}
			int tag;
			if (state.getBlock() instanceof LiquidBlock) {
				tag = state.getFluidState().is(FluidTags.WATER) ? TerrainMaterial.WATER : TerrainMaterial.EMISSIVE + 15;
			} else if (translucent && state.getFluidState().is(FluidTags.WATER) && !(state.getBlock() instanceof HalfTransparentBlock)) {
				tag = TerrainMaterial.WATER; // the water around seagrass, kelp, waterlogged slabs...
			} else {
				tag = TerrainMaterial.classify(state);
			}
			// light reaching the face comes from in front of it
			int code = ctx.colors
					? BlockLightColors.codeAt(ctx.ox + cx + nx * 0.5f, ctx.oy + cy + ny * 0.5f, ctx.oz + cz + nz * 0.5f)
					: 0;
			splitOcclusion(b, v0, stride, colorOff, lightOff, nx, ny, nz, state, ctx, cell);
			if (tag == 0 && code == 0) continue;
			float blockY = by - ctx.oy;
			for (int i = 0; i < 4; i++) {
				int v = v0 + i * stride;
				if (tag != 0) {
					float y = b.getFloat(v + posOff + 4);
					b.put(v + colorOff + 3, (byte) TerrainMaterial.alpha(tag, y - blockY, 0f));
				}
				if (code != 0) {
					short block = b.getShort(v + lightOff);
					if ((block & 0xFF) != 0) b.putShort(v + lightOff, (short) ((block & 0xFF) | (code << 8)));
				}
			}
		}
	}

	/** Steps the occlusion of a corner is stored in: 1 (dark) .. 127 (open); 0 = not known. */
	private static final int OCCLUSION_STEPS = 126;

	/**
	 * The game multiplies a corner's colour by the block's tint, by a fixed shade per face direction and
	 * by the ambient occlusion of the corner. The shaders need these apart: occlusion must darken light
	 * from the sky but not direct sunlight, and the fixed shade has no place next to a real sun. The
	 * colour keeps the tint only; the occlusion goes into the unused high byte of the sky light.
	 */
	private static void splitOcclusion(ByteBuffer b, int v0, int stride, int colorOff, int lightOff,
			float nx, float ny, float nz, BlockState state, SectionContext ctx, BlockPos cell) {
		int tr = 255, tg = 255, tb = 255;
		boolean gray = true;
		for (int i = 0; i < 4 && gray; i++) {
			int c = v0 + i * stride + colorOff;
			int r = b.get(c) & 255, g = b.get(c + 1) & 255, bl = b.get(c + 2) & 255;
			gray = Math.abs(r - g) <= 2 && Math.abs(g - bl) <= 2;
		}
		if (!gray) {
			boolean found = false;
			for (int index = 0; index < 2 && !found; index++) {
				int tint = net.minecraft.client.Minecraft.getInstance().getBlockColors().getColor(state, ctx.world, cell, index);
				if (tint == -1) continue;
				tr = tint >> 16 & 255;
				tg = tint >> 8 & 255;
				tb = tint & 255;
				found = matches(b, v0 + colorOff, tr, tg, tb);
			}
			if (!found) return;
		}
		float ax = Math.abs(nx), ay = Math.abs(ny), az = Math.abs(nz);
		float shade = ay >= ax && ay >= az ? (ny > 0f ? 1f : 0.5f) : az >= ax ? 0.8f : 0.6f;
		int top = Math.max(tr, Math.max(tg, tb));
		if (top < 8) return;
		int channel = tr == top ? 0 : tg == top ? 1 : 2;
		for (int i = 0; i < 4; i++) {
			int v = v0 + i * stride, c = v + colorOff;
			float open = Math.min(1f, (b.get(c + channel) & 255) / (top * shade));
			b.put(c, (byte) tr);
			b.put(c + 1, (byte) tg);
			b.put(c + 2, (byte) tb);
			int code = 1 + Math.round(open * OCCLUSION_STEPS);
			b.putShort(v + lightOff + 2, (short) (b.getShort(v + lightOff + 2) & 0xFF | code << 8));
		}
	}

	/** Whether the colour at {@code c} is the tint times one brightness. */
	private static boolean matches(ByteBuffer b, int c, int tr, int tg, int tb) {
		int top = Math.max(tr, Math.max(tg, tb));
		if (top < 8) return false;
		float k = (b.get(c + (tr == top ? 0 : tg == top ? 1 : 2)) & 255) / (float) top;
		return Math.abs((b.get(c) & 255) - tr * k) < 6 && Math.abs((b.get(c + 1) & 255) - tg * k) < 6
				&& Math.abs((b.get(c + 2) & 255) - tb * k) < 6;
	}
}
