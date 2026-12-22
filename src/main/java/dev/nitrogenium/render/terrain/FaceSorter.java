package dev.nitrogenium.render.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import dev.nitrogenium.config.NitrogeniumConfig;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.renderer.RenderType;

/**
 * Runs on chunk build worker threads right after a section layer mesh is finished: classifies every
 * quad by the axis it faces and reorders the quads so each direction is one contiguous range.
 * The renderer can then skip whole ranges that face away from the camera.
 * <p>
 * Only layers whose pipeline uses back-face culling are touched (the GPU would drop those
 * triangles anyway, we just stop sending them). Translucent layers keep vanilla's sorted order.
 */
public final class FaceSorter {
	private static final ThreadLocal<int[]> SECTION_ORIGIN = ThreadLocal.withInitial(() -> new int[3]);
	private static final ThreadLocal<byte[]> SCRATCH = ThreadLocal.withInitial(() -> new byte[64 * 1024]);
	/** Largest scratch buffer a worker keeps for good (typical layers need well under this). */
	private static final int SCRATCH_KEEP = 512 * 1024;
	/**
	 * A larger one is kept until this many sorted layers in a row did not need it. Dropping it after
	 * every big section made dense areas (cities, villages) allocate a multi-MB array per section.
	 */
	private static final int SCRATCH_IDLE_LIMIT = 64;
	private static final ThreadLocal<int[]> SCRATCH_IDLE = ThreadLocal.withInitial(() -> new int[1]);
	private static final ThreadLocal<byte[]> DIRS = ThreadLocal.withInitial(() -> new byte[4096]);
	/** Per-thread counts (first GROUPS) and write cursors (second GROUPS); FaceRanges copies them. */
	private static final ThreadLocal<int[]> GROUP_SCRATCH = ThreadLocal.withInitial(() -> new int[FaceRanges.GROUPS * 2]);

	private FaceSorter() {
	}

	/** Called at the start of {@code SectionBuilder#build} on the same worker thread. */
	public static void beginSection(int originX, int originY, int originZ) {
		int[] o = SECTION_ORIGIN.get();
		o[0] = originX;
		o[1] = originY;
		o[2] = originZ;
	}

	public static void sortIfEligible(RenderType layer, MeshData built) {
		if (!NitrogeniumConfig.get().directionalFaceCulling) return;
		// the layers vanilla draws unsorted and with back-face culling on
		if (layer != RenderType.solid() && layer != RenderType.cutoutMipped() && layer != RenderType.cutout()) return;
		MeshData.DrawState params = built.drawState();
		if (params.mode() != VertexFormat.Mode.QUADS) return;
		VertexFormat format = params.format();
		if (!format.contains(VertexFormatElement.POSITION)
				|| VertexFormatElement.POSITION.type() != VertexFormatElement.Type.FLOAT) return;
		int stride = format.getVertexSize();
		int posOffset = format.getOffset(VertexFormatElement.POSITION);
		int quads = params.vertexCount() / 4;
		ByteBuffer buf = built.vertexBuffer();
		int quadBytes = stride * 4;
		if (quads <= 0 || buf.isReadOnly() || buf.remaining() < quads * quadBytes) return;

		byte[] dirs = DIRS.get();
		if (dirs.length < quads) {
			dirs = new byte[Math.max(quads, dirs.length * 2)];
			DIRS.set(dirs);
		}
		int[] scratchInts = GROUP_SCRATCH.get();
		int[] counts = scratchInts;
		java.util.Arrays.fill(counts, 0, FaceRanges.GROUPS, 0);
		int base = buf.position();
		ByteBuffer rd = buf.duplicate().order(ByteOrder.nativeOrder());
		boolean hasNormal = format.contains(VertexFormatElement.NORMAL)
				&& VertexFormatElement.NORMAL.type() == VertexFormatElement.Type.BYTE;
		int normalOffset = hasNormal ? format.getOffset(VertexFormatElement.NORMAL) : -1;
		for (int q = 0; q < quads; q++) {
			int v0 = base + q * quadBytes + posOffset;
			float x0 = rd.getFloat(v0), y0 = rd.getFloat(v0 + 4), z0 = rd.getFloat(v0 + 8);
			float x1 = rd.getFloat(v0 + stride) - x0, y1 = rd.getFloat(v0 + stride + 4) - y0, z1 = rd.getFloat(v0 + stride + 8) - z0;
			float x2 = rd.getFloat(v0 + 2 * stride) - x0, y2 = rd.getFloat(v0 + 2 * stride + 4) - y0, z2 = rd.getFloat(v0 + 2 * stride + 8) - z0;
			float nx = y1 * z2 - z1 * y2;
			float ny = z1 * x2 - x1 * z2;
			float nz = x1 * y2 - y1 * x2;
			int g = classify(nx, ny, nz);
			if (hasNormal && g != FaceRanges.UNASSIGNED) {
				// The encoded normal must agree with the geometric one, otherwise keep the quad unculled.
				int n0 = base + q * quadBytes + normalOffset;
				int fromNormal = classify(rd.get(n0), rd.get(n0 + 1), rd.get(n0 + 2));
				if (fromNormal != g) g = FaceRanges.UNASSIGNED;
			}
			dirs[q] = (byte) g;
			counts[g]++;
		}

		int[] origin = SECTION_ORIGIN.get();
		FaceRanges ranges = new FaceRanges(origin[0], origin[1], origin[2], counts);

		// Reorder only when more than one group is present.
		int nonEmpty = 0;
		for (int g = 0; g < FaceRanges.GROUPS; g++) if (counts[g] > 0) nonEmpty++;
		if (nonEmpty > 1) {
			int total = quads * quadBytes;
			byte[] scratch = SCRATCH.get();
			if (scratch.length < total) {
				scratch = new byte[Math.max(total, scratch.length * 2)];
				SCRATCH.set(scratch);
			}
			buf.get(base, scratch, 0, total);
			int[] cursor = scratchInts; // second half: GROUPS..2*GROUPS-1
			int cb = FaceRanges.GROUPS;
			for (int g = 0; g < FaceRanges.GROUPS; g++) cursor[cb + g] = ranges.start[g];
			for (int q = 0; q < quads; q++) {
				int dst = cursor[cb + dirs[q]]++;
				buf.put(base + dst * quadBytes, scratch, q * quadBytes, quadBytes);
			}
			// one huge section (a few MB) must not stay pinned on every worker thread for good: a large
			// buffer goes once SCRATCH_IDLE_LIMIT layers in a row fitted into the normal size
			int[] idle = SCRATCH_IDLE.get();
			if (scratch.length > SCRATCH_KEEP) {
				if (total > SCRATCH_KEEP) idle[0] = 0;
				else if (++idle[0] >= SCRATCH_IDLE_LIMIT) {
					idle[0] = 0;
					SCRATCH.remove();
				}
			}
		}
		((FaceRangeHolder) (Object) built).nitrogenium$setFaceRanges(ranges);
	}

	private static int classify(float nx, float ny, float nz) {
		float ax = Math.abs(nx), ay = Math.abs(ny), az = Math.abs(nz);
		float len = ax + ay + az;
		if (len < 1.0e-6f) return FaceRanges.UNASSIGNED;
		// axis aligned within ~0.5 degrees
		if (ay >= len * 0.995f) return ny > 0 ? FaceRanges.POS_Y : FaceRanges.NEG_Y;
		if (ax >= len * 0.995f) return nx > 0 ? FaceRanges.POS_X : FaceRanges.NEG_X;
		if (az >= len * 0.995f) return nz > 0 ? FaceRanges.POS_Z : FaceRanges.NEG_Z;
		return FaceRanges.UNASSIGNED;
	}
}
