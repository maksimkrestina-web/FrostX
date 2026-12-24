package dev.nitrogenium.render.terrain;

import com.mojang.blaze3d.vertex.MeshData;
import dev.nitrogenium.compat.VertexLayout;
import dev.nitrogenium.config.NitrogeniumConfig;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;

/**
 * Runs on chunk build worker threads right after a section layer mesh is finished: classifies every face by
 * the axis it points along and reorders the faces so each direction is one contiguous range. The draw list
 * can then leave out whole ranges that point away from the camera.
 * <p>
 * 26.4 meshes are small face records followed by the quad shapes they share (see {@link FaceTagger}); the
 * direction belongs to the shape, so it is worked out once per shape, and only the records move.
 * Translucent layers keep vanilla's sorted order.
 */
public final class FaceSorter {
	private static final int SHAPE = 20;
	private static final ThreadLocal<int[]> SECTION_ORIGIN = ThreadLocal.withInitial(() -> new int[3]);
	private static final ThreadLocal<byte[]> SCRATCH = ThreadLocal.withInitial(() -> new byte[64 * 1024]);
	/** Largest scratch buffer a worker keeps (20000 faces; typical layers have a few thousand). */
	private static final int SCRATCH_KEEP = 512 * 1024;
	private static final ThreadLocal<byte[]> DIRS = ThreadLocal.withInitial(() -> new byte[512]);
	/** Per-thread counts (first GROUPS) and write cursors (second GROUPS); FaceRanges copies them. */
	private static final ThreadLocal<int[]> GROUP_SCRATCH = ThreadLocal.withInitial(() -> new int[FaceRanges.GROUPS * 2]);

	private FaceSorter() {
	}

	/** Called at the start of {@code SectionCompiler#compile} on the same worker thread. */
	public static void beginSection(int originX, int originY, int originZ) {
		int[] o = SECTION_ORIGIN.get();
		o[0] = originX;
		o[1] = originY;
		o[2] = originZ;
	}

	public static void sortIfEligible(ChunkSectionLayer layer, MeshData built) {
		if (!NitrogeniumConfig.get().directionalFaceCulling || layer.translucent()) return;
		MeshData.DrawState params = built.drawState();
		if (!VertexLayout.isQuads(params)) return;
		int[] o = SECTION_ORIGIN.get();
		FaceRanges ranges = sort(built.vertexBuffer(), params.vertexCount() / 4, layer.vertexBufferFaceSize(),
				layer.vertexBufferBakedFaceSize(), o[0], o[1], o[2]);
		if (ranges != null) ((FaceRangeHolder) (Object) built).nitrogenium$setFaceRanges(ranges);
	}

	/** Groups the face records in place. Null if the buffer does not have the expected layout. */
	static FaceRanges sort(ByteBuffer buf, int faces, int faceSize, int shapeSize, int originX, int originY, int originZ) {
		int shapesBytes = buf.remaining() - faces * faceSize;
		if (faces <= 0 || buf.isReadOnly() || faceSize < SHAPE + 4 || shapesBytes < shapeSize || shapesBytes % shapeSize != 0) return null;
		ByteBuffer rd = buf.duplicate().order(ByteOrder.nativeOrder());
		int base = buf.position(), shapesAt = base + faces * faceSize, shapes = shapesBytes / shapeSize, corner = shapeSize / 4;
		byte[] dirs = DIRS.get();
		if (dirs.length < shapes) {
			dirs = new byte[Math.max(shapes, dirs.length * 2)];
			DIRS.set(dirs);
		}
		for (int s = 0; s < shapes; s++) {
			int p0 = shapesAt + s * shapeSize, p1 = p0 + corner, p2 = p1 + corner;
			float x0 = rd.getFloat(p0), y0 = rd.getFloat(p0 + 4), z0 = rd.getFloat(p0 + 8);
			float x1 = rd.getFloat(p1) - x0, y1 = rd.getFloat(p1 + 4) - y0, z1 = rd.getFloat(p1 + 8) - z0;
			float x2 = rd.getFloat(p2) - x0, y2 = rd.getFloat(p2 + 4) - y0, z2 = rd.getFloat(p2 + 8) - z0;
			dirs[s] = (byte) classify(y1 * z2 - z1 * y2, z1 * x2 - x1 * z2, x1 * y2 - y1 * x2);
		}
		int[] counts = GROUP_SCRATCH.get();
		java.util.Arrays.fill(counts, 0, FaceRanges.GROUPS, 0);
		for (int f = 0; f < faces; f++) {
			int s = rd.getInt(base + f * faceSize + SHAPE);
			if (s < 0 || s >= shapes) return null;
			counts[dirs[s]]++;
		}
		FaceRanges ranges = new FaceRanges(originX, originY, originZ, counts);
		int nonEmpty = 0;
		for (int g = 0; g < FaceRanges.GROUPS; g++) if (counts[g] > 0) nonEmpty++;
		if (nonEmpty > 1) {
			int total = faces * faceSize;
			byte[] scratch = SCRATCH.get();
			if (scratch.length < total) {
				scratch = new byte[Math.max(total, scratch.length * 2)];
				if (scratch.length <= SCRATCH_KEEP) SCRATCH.set(scratch);
			}
			buf.get(base, scratch, 0, total);
			ByteBuffer from = ByteBuffer.wrap(scratch).order(ByteOrder.nativeOrder());
			int cb = FaceRanges.GROUPS;
			for (int g = 0; g < FaceRanges.GROUPS; g++) counts[cb + g] = ranges.start[g];
			for (int f = 0; f < faces; f++) {
				int dst = counts[cb + dirs[from.getInt(f * faceSize + SHAPE)]]++;
				buf.put(base + dst * faceSize, scratch, f * faceSize, faceSize);
			}
		}
		return ranges;
	}

	static int classify(float nx, float ny, float nz) {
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
