package dev.nitrogenium.render.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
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
	public static void tag(MeshData built, SectionContext ctx) {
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
				tag = state.getFluidState().is(FluidTags.WATER) ? TerrainMaterial.WATER : TerrainMaterial.NONE;
			} else {
				tag = TerrainMaterial.classify(state);
			}
			// light reaching the face comes from in front of it
			int code = ctx.colors
					? BlockLightColors.codeAt(ctx.ox + cx + nx * 0.5f, ctx.oy + cy + ny * 0.5f, ctx.oz + cz + nz * 0.5f)
					: 0;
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
}
