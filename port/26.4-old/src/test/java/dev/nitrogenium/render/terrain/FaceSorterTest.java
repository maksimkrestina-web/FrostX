package dev.nitrogenium.render.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

/** 26.4 meshes: 24-byte face records followed by the quad shapes they refer to. */
class FaceSorterTest {
	private static final int FACE = 24, SHAPE = 80;

	/** Unit quad whose geometric normal is the given axis. */
	private static void shape(ByteBuffer b, int at, float[] p0, float[] p1, float[] p2) {
		float[][] c = {p0, p1, p2, {p0[0] + p2[0] - p1[0], p0[1] + p2[1] - p1[1], p0[2] + p2[2] - p1[2]}};
		for (int i = 0; i < 4; i++) for (int k = 0; k < 3; k++) b.putFloat(at + i * 20 + k * 4, c[i][k]);
	}

	private static ByteBuffer mesh(int[] shapeOfFace) {
		ByteBuffer b = ByteBuffer.allocate(shapeOfFace.length * FACE + 2 * SHAPE).order(ByteOrder.nativeOrder());
		for (int f = 0; f < shapeOfFace.length; f++) {
			b.putInt(f * FACE, 100 + f); // identifies the record
			b.putInt(f * FACE + 20, shapeOfFace[f]);
		}
		int s = shapeOfFace.length * FACE;
		shape(b, s, new float[]{0, 1, 0}, new float[]{0, 1, 1}, new float[]{1, 1, 1}); // up
		shape(b, s + SHAPE, new float[]{0, 0, 0}, new float[]{0, 1, 0}, new float[]{1, 1, 0}); // north
		return b;
	}

	@Test
	void facesAreGroupedAndKeepTheirRecords() {
		ByteBuffer b = mesh(new int[]{0, 1, 0, 1, 0});
		FaceRanges r = FaceSorter.sort(b, 5, FACE, SHAPE, 0, 0, 0);
		assertNotNull(r);
		assertEquals(2, r.count[FaceRanges.NEG_Z]);
		assertEquals(3, r.count[FaceRanges.POS_Y]);
		int[] ids = new int[5];
		for (int f = 0; f < 5; f++) ids[f] = b.getInt(f * FACE);
		org.junit.jupiter.api.Assertions.assertArrayEquals(new int[]{101, 103, 100, 102, 104}, ids);
		assertEquals(1, b.getInt(20));
		assertEquals(0, b.getInt(4 * FACE + 20));
	}

	@Test
	void unknownLayoutIsLeftAlone() {
		assertNull(FaceSorter.sort(mesh(new int[]{0, 7}), 2, FACE, SHAPE, 0, 0, 0));
		assertNull(FaceSorter.sort(mesh(new int[]{0, 1}), 2, FACE, SHAPE + 4, 0, 0, 0));
	}
}
