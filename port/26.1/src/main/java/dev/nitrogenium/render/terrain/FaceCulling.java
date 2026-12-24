package dev.nitrogenium.render.terrain;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.render.anim.AnimationVisibility;

/**
 * Draw-time half of directional face culling (render thread only): picks, for each section layer vanilla
 * is about to queue, the index ranges whose faces can point at the camera.
 * <p>
 * A one-block margin keeps model parts that overhang the section border correct. On GL translators
 * (MobileGlues, GL4ES, ANGLE...) every extra draw call is expensive, so there the layer stays one draw that
 * covers the smallest contiguous span of visible groups; elsewhere it is split when that saves enough
 * triangles to pay for the extra draw.
 */
public final class FaceCulling {
	private static final double MARGIN = 1.0;
	private static final int MIN_SAVED_QUADS = 48;
	private static final int QUADS_PER_EXTRA_DRAW = 128;
	/** With multi-draw indirect a further range is 20 bytes in a buffer, not a driver call. */
	private static final int INDIRECT_MIN_SAVED_QUADS = 16;
	private static int minSaved = MIN_SAVED_QUADS, perExtraDraw = QUADS_PER_EXTRA_DRAW;

	private static double camX, camY, camZ;
	private static boolean enabled;
	private static boolean allowSplit;
	// render-thread scratch, reused for every layer (no per-frame garbage)
	private static final boolean[] VISIBLE = new boolean[FaceRanges.GROUPS];
	private static final int[] RANGE_START = new int[FaceRanges.GROUPS];
	private static final int[] RANGE_END = new int[FaceRanges.GROUPS];
	/** Ranges selected for the current layer; 0 = draw it whole. */
	private static int parts;

	// statistics for the HUD (per frame)
	private static int quadsSubmitted, quadsCulled, draws;
	private static int lastSubmitted, lastCulled;

	private FaceCulling() {
	}

	/** Start of the terrain draw list: camera position for this frame. */
	public static void beginFrame(double x, double y, double z, boolean indirect) {
		minSaved = indirect ? INDIRECT_MIN_SAVED_QUADS : MIN_SAVED_QUADS;
		perExtraDraw = indirect ? INDIRECT_MIN_SAVED_QUADS : QUADS_PER_EXTRA_DRAW;
		beginFrame(x, y, z, NitrogeniumConfig.get().directionalFaceCulling, indirect || EnvironmentDetector.get().driver().allowMultiDrawIndirect());
	}

	static void beginFrame(double x, double y, double z, boolean on, boolean split) {
		camX = x;
		camY = y;
		camZ = z;
		enabled = on;
		allowSplit = split;
		lastSubmitted = quadsSubmitted;
		lastCulled = quadsCulled;
		quadsSubmitted = 0;
		quadsCulled = 0;
		draws = 0;
	}

	/** Chooses what to draw of one section layer. False if none of its faces points at the camera. */
	public static boolean select(FaceRangeHolder layer, int indexCount) {
		parts = 0;
		FaceRanges r = layer.nitrogenium$getFaceRanges();
		if (enabled && r != null && r.totalQuads * 6 == indexCount) {
			if (!chooseRanges(r)) return false;
		} else {
			quadsSubmitted += indexCount / 6;
		}
		AnimationVisibility.markDrawn(layer.nitrogenium$getAnimMask());
		return true;
	}

	private static boolean chooseRanges(FaceRanges r) {
		computeVisible(r);
		int culled = 0, first = -1, last = -1;
		for (int g = 0; g < FaceRanges.GROUPS; g++) {
			if (r.count[g] == 0) continue;
			if (!VISIBLE[g]) {
				culled += r.count[g];
			} else {
				if (first < 0) first = g;
				last = g;
			}
		}
		if (first < 0) {
			quadsCulled += r.totalQuads;
			return false;
		}
		if (culled >= minSaved) {
			int n = 0;
			if (allowSplit) {
				// visible groups merged into contiguous ranges
				for (int g = first; g <= last; g++) {
					if (!VISIBLE[g] || r.count[g] == 0) continue;
					int s = r.start[g], e = s + r.count[g];
					if (n > 0 && RANGE_END[n - 1] == s) {
						RANGE_END[n - 1] = e;
					} else {
						RANGE_START[n] = s;
						RANGE_END[n++] = e;
					}
				}
			}
			if (n == 0 || (n > 1 && culled < perExtraDraw * (n - 1))) {
				RANGE_START[0] = r.start[first];
				RANGE_END[0] = r.start[last] + r.count[last];
				n = 1;
			}
			int drawn = 0;
			for (int i = 0; i < n; i++) drawn += RANGE_END[i] - RANGE_START[i];
			if (drawn < r.totalQuads) {
				parts = n;
				quadsSubmitted += drawn;
				quadsCulled += r.totalQuads - drawn;
				return true;
			}
		}
		quadsSubmitted += r.totalQuads;
		return true;
	}

	/** Number of ranges chosen by the last {@link #select}; 0 = the whole layer. */
	public static int parts() {
		return parts;
	}

	public static int start(int part) {
		return RANGE_START[part];
	}

	public static int quads(int part) {
		return RANGE_END[part] - RANGE_START[part];
	}

	/**
	 * Region renderer: the smallest contiguous quad span that contains every face group facing the
	 * camera, packed as {@code start << 32 | end}; -1 if nothing faces the camera.
	 */
	public static long visibleSpan(FaceRanges r) {
		if (!enabled) {
			quadsSubmitted += r.totalQuads;
			return r.totalQuads;
		}
		computeVisible(r);
		int first = -1, last = -1;
		for (int g = 0; g < FaceRanges.GROUPS; g++) {
			if (VISIBLE[g] && r.count[g] > 0) {
				if (first < 0) first = g;
				last = g;
			}
		}
		if (first < 0) {
			quadsCulled += r.totalQuads;
			return -1;
		}
		int s = r.start[first];
		int e = r.start[last] + r.count[last];
		quadsSubmitted += e - s;
		quadsCulled += r.totalQuads - (e - s);
		return ((long) s << 32) | e;
	}

	private static void computeVisible(FaceRanges r) {
		VISIBLE[FaceRanges.UNASSIGNED] = true;
		VISIBLE[FaceRanges.POS_X] = camX >= r.originX - MARGIN;
		VISIBLE[FaceRanges.NEG_X] = camX <= r.originX + 16 + MARGIN;
		VISIBLE[FaceRanges.POS_Y] = camY >= r.originY - MARGIN;
		VISIBLE[FaceRanges.NEG_Y] = camY <= r.originY + 16 + MARGIN;
		VISIBLE[FaceRanges.POS_Z] = camZ >= r.originZ - MARGIN;
		VISIBLE[FaceRanges.NEG_Z] = camZ <= r.originZ + 16 + MARGIN;
	}

	public static void countDraws(int n) {
		draws += n;
	}

	/** Draws queued so far this frame. */
	public static int drawCalls() {
		return draws;
	}

	public static int lastSubmittedQuads() {
		return lastSubmitted;
	}

	public static int lastCulledQuads() {
		return lastCulled;
	}
}
