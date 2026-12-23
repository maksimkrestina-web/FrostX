package dev.nitrogenium.render.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import dev.nitrogenium.compat.VertexLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Writes what the built-in shaders need to know about a face into a finished section layer.
 * <p>
 * Since 26.4 a layer is a list of 24-byte faces followed by the quad shapes they share: packed position (3 bytes),
 * colour (3 bytes), one brightness per corner, two light levels per corner (a byte each), index of the shape. The
 * lighting has its own shader for these faces, so while it runs the bytes are divided anew:
 * <ul>
 *   <li>the unused byte below the colour: material tag (see {@link TerrainMaterial})</li>
 *   <li>brightness of a corner: openness (4 bits), red share of the lamp light (low 4 of 5 bits). The game's fixed
 *       shade per direction is taken out: occlusion must darken light from the sky but not direct sunlight</li>
 *   <li>lamp level: level in quarters (6 bits), highest bits of the blue and the red share</li>
 *   <li>sky level: level in quarters (6 bits), bits 2 and 3 of the blue share</li>
 *   <li>the unused byte above the position: low 2 bits of the blue share, for each corner</li>
 * </ul>
 * Read in assets/nitrogenium/light/terrain.vsh. Runs once per layer on the chunk build worker.
 */
public final class FaceTagger {
	private static final int MORE = 3, TAG = 4, BRIGHTNESS = 8, LIGHT = 12, SHAPE = 20;
	private static final ThreadLocal<BlockPos.MutableBlockPos> CELL = ThreadLocal.withInitial(BlockPos.MutableBlockPos::new);

	private FaceTagger() {
	}

	/** @param ctx the section being built, or null while the lighting is off: then the game's own data stays as it is */
	public static void tag(ChunkSectionLayer layer, MeshData built, SectionContext ctx) {
		if (ctx == null) return;
		MeshData.DrawState params = built.drawState();
		if (!VertexLayout.isQuads(params)) return;
		int faces = params.vertexCount() / 4;
		int faceSize = layer.vertexBufferFaceSize(), shapeSize = layer.vertexBufferBakedFaceSize();
		ByteBuffer buf = built.vertexBuffer();
		int shapesBytes = buf.remaining() - faces * faceSize;
		if (faces <= 0 || buf.isReadOnly() || faceSize < SHAPE + 4 || shapesBytes < shapeSize || shapesBytes % shapeSize != 0) return;
		ByteBuffer b = buf.duplicate().order(ByteOrder.nativeOrder());
		int base = buf.position();
		boolean translucent = layer == ChunkSectionLayer.TRANSLUCENT;
		int shapes = base + faces * faceSize, corner = shapeSize / 4;
		BlockPos.MutableBlockPos cell = CELL.get();
		float[] x = new float[4], y = new float[4], z = new float[4];
		for (int f = 0; f < faces; f++) {
			int at = base + f * faceSize;
			int packed = b.getInt(at);
			int s = shapes + b.getInt(at + SHAPE) * shapeSize;
			float px = channel(packed), py = channel(packed >> 8), pz = channel(packed >> 16);
			float cx = 0, cy = 0, cz = 0;
			for (int i = 0; i < 4; i++) {
				int p = s + i * corner;
				cx += x[i] = px + b.getFloat(p);
				cy += y[i] = py + b.getFloat(p + 4);
				cz += z[i] = pz + b.getFloat(p + 8);
			}
			// the face's own normal from its corners
			float ax = x[1] - x[0], ay = y[1] - y[0], az = z[1] - z[0];
			float bx = x[2] - x[0], by = y[2] - y[0], bz = z[2] - z[0];
			float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
			float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
			float inv = len > 1e-6f ? 1f / len : 0f;
			nx *= inv;
			ny *= inv;
			nz *= inv;
			int tag = 0;
			try {
				// the centre of a face, nudged against its normal, lies inside the block that owns it
				BlockState state = ctx.world.getBlockState(cell.set(ctx.ox + (int) Math.floor(cx * 0.25f - nx * 0.02f),
						ctx.oy + (int) Math.floor(cy * 0.25f - ny * 0.02f), ctx.oz + (int) Math.floor(cz * 0.25f - nz * 0.02f)));
				if (state.getBlock() instanceof LiquidBlock) {
					tag = state.getFluidState().is(FluidTags.WATER) ? TerrainMaterial.WATER : TerrainMaterial.EMISSIVE + 15;
				} else if (translucent && state.getFluidState().is(FluidTags.WATER) && !(state.getBlock() instanceof HalfTransparentBlock)) {
					tag = TerrainMaterial.WATER; // the water around seagrass, kelp, waterlogged slabs...
				} else {
					tag = TerrainMaterial.classify(state);
				}
			} catch (RuntimeException e) {
				// outside the copied region: untagged
			}
			float dx = Math.abs(nx), dy = Math.abs(ny), dz = Math.abs(nz);
			float shade = dy >= dx && dy >= dz ? (ny >= 0f ? 1f : 0.5f) : dz >= dx ? 0.8f : 0.6f;
			int more = 0;
			for (int i = 0; i < 4; i++) {
				int light = at + LIGHT + i * 2;
				int lamp = Math.min(63, (b.get(light) & 255) + 2 >> 2), sky = Math.min(63, (b.get(light + 1) & 255) + 2 >> 2);
				int open = Math.min(15, Math.round((b.get(at + BRIGHTNESS + i) & 255) / (255f * shade) * 15f));
				int red = 0, blue = 0;
				if (ctx.colors && lamp > 0) {
					// light reaching the corner comes from in front of the face
					int color = BlockLightColors.colorAt(ctx.ox + x[i] + nx * 0.5f, ctx.oy + y[i] + ny * 0.5f, ctx.oz + z[i] + nz * 0.5f);
					if (color != 0) {
						red = ((color & 63) * 31 + 31) / 63;
						blue = ((color >> 6 & 63) * 31 + 31) / 63;
						if (red + blue == 0) red = 1; // 0 stands for an ordinary flame
					}
				}
				b.put(at + BRIGHTNESS + i, (byte) (open << 4 | red & 15));
				b.put(light, (byte) (lamp << 2 | blue >> 4 << 1 | red >> 4));
				b.put(light + 1, (byte) (sky << 2 | blue >> 2 & 3));
				more |= (blue & 3) << i * 2;
			}
			b.put(at + TAG, (byte) tag);
			b.put(at + MORE, (byte) more);
		}
	}

	/** One packed coordinate, as {@code unpackPosition} in core/terrain.vsh reads it. */
	private static float channel(int packed) {
		return ((packed & 0xFF) - 7) / 15f;
	}
}
