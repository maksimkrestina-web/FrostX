package dev.nitrogenium.engine;

/**
 * What the camera sees, as planes through it. {@link #aim} may take a little more than that: a slightly wider cone stays
 * right while the camera turns and walks a little, so at many frames per second most of them reuse the sections and
 * draw commands of the one before ({@link #holds}).
 */
final class Cone {
	static final int PLANES = 5;
	/** Inward normals and distances: left, right, bottom, top, behind the camera. Positions relative to {@link #x}... */
	final float[] a = new float[PLANES], b = new float[PLANES], c = new float[PLANES], d = new float[PLANES];
	/** The same without the extra. */
	final float[] ea = new float[PLANES], eb = new float[PLANES], ec = new float[PLANES], ed = new float[PLANES];
	double x, y, z;
	private float slack, width;
	private boolean aimed;
	private final float[] corner = new float[12];

	/** Reads the planes of this frame out of the matrix that turns positions relative to the camera into clip space. */
	private void read(float[] m) {
		plane(0, m[3] + m[0], m[7] + m[4], m[11] + m[8], m[15] + m[12]);
		plane(1, m[3] - m[0], m[7] - m[4], m[11] - m[8], m[15] - m[12]);
		plane(2, m[3] + m[1], m[7] + m[5], m[11] + m[9], m[15] + m[13]);
		plane(3, m[3] - m[1], m[7] - m[5], m[11] - m[9], m[15] - m[13]);
		plane(4, m[3], m[7], m[11], m[15]);
	}

	private void plane(int i, float x, float y, float z, float w) {
		float l = (float) Math.sqrt(x * x + y * y + z * z);
		if (l < 1e-6f) { // parallel lines of sight: no such plane
			ea[i] = eb[i] = ec[i] = 0f;
			ed[i] = 1e9f;
			return;
		}
		ea[i] = x / l;
		eb[i] = y / l;
		ec[i] = z / l;
		ed[i] = w / l;
	}

	/** The directions of the four corners of the picture, not of unit length. */
	private boolean corners() {
		float fx = ea[4], fy = eb[4], fz = ec[4];
		if (fx == 0f && fy == 0f && fz == 0f) return false;
		for (int i = 0; i < 4; i++) {
			int p = i & 1, q = 2 + (i >> 1);
			float cx = eb[p] * ec[q] - ec[p] * eb[q], cy = ec[p] * ea[q] - ea[p] * ec[q], cz = ea[p] * eb[q] - eb[p] * ea[q];
			float s = cx * fx + cy * fy + cz * fz;
			if (Math.abs(s) < 1e-4f) return false;
			s = 1f / s;
			corner[i * 3] = cx * s;
			corner[i * 3 + 1] = cy * s;
			corner[i * 3 + 2] = cz * s;
		}
		return true;
	}

	/**
	 * Whether the planes of the last {@link #aim} still contain everything this frame's camera sees. Keeps this frame's
	 * exact planes in any case.
	 */
	boolean holds(float[] m, double cx, double cy, double cz) {
		read(m);
		if (!aimed || slack == 0f) return false;
		double dx = cx - x, dy = cy - y, dz = cz - z;
		if (dx * dx + dy * dy + dz * dz > slack * slack) return false;
		if (!corners()) return false;
		for (int j = 0; j < 12; j += 3) {
			float x = corner[j], y = corner[j + 1], z = corner[j + 2];
			for (int i = 0; i < 4; i++) if (a[i] * x + b[i] * y + c[i] * z < 0f) return false;
		}
		// zoomed in: the old cone holds everything, but far too much
		return width() > width * 0.8f;
	}

	/** Grows with the field of view: from the cosines between opposite planes. */
	private float width() {
		return 2f + ea[0] * ea[1] + eb[0] * eb[1] + ec[0] * ec[1] + ea[2] * ea[3] + eb[2] * eb[3] + ec[2] * ec[3];
	}

	/** Takes the planes read by {@link #holds}, turned outwards by {@code angle} and moved back by {@code blocks}. */
	void aim(double cx, double cy, double cz, float angle, float blocks) {
		x = cx;
		y = cy;
		z = cz;
		boolean wide = blocks > 0f && corners();
		slack = wide ? blocks : 0f;
		width = width();
		aimed = true;
		float cos = wide ? (float) Math.cos(angle) : 1f, sin = wide ? (float) Math.sin(angle) : 0f;
		for (int i = 0; i < PLANES; i++) {
			float s = i < 4 ? sin : 0f, k = i < 4 ? cos : 1f;
			float nx = ea[i] * k + ea[4] * s, ny = eb[i] * k + eb[4] * s, nz = ec[i] * k + ec[4] * s;
			float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
			if (l < 1e-6f) l = 1f;
			a[i] = nx / l;
			b[i] = ny / l;
			c[i] = nz / l;
			d[i] = ed[i] + slack;
		}
	}

	void forget() {
		aimed = false;
	}

	/** Whether this frame's camera (exact planes) sees a box around a point relative to the camera. */
	boolean sees(float px, float py, float pz, float half) {
		for (int i = 0; i < PLANES; i++) {
			if (ea[i] * px + eb[i] * py + ec[i] * pz + ed[i] < -half * (Math.abs(ea[i]) + Math.abs(eb[i]) + Math.abs(ec[i]))) return false;
		}
		return true;
	}
}
