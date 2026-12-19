package dev.nitrogenium.render.terrain;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderPass;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import java.util.List;

/**
 * Draw-time half of directional face culling (render thread only).
 * <p>
 * For each section layer draw that vanilla queues, the quad groups facing away from the camera are
 * dropped by splitting the single draw into the visible index ranges. A one-block margin keeps
 * model parts that overhang the section border correct. Splitting only happens when it saves
 * enough triangles to pay for the extra draw call, which matters on GL translators where every
 * draw call is expensive.
 */
public final class FaceCulling {
	private static final double MARGIN = 1.0;
	private static final int MIN_SAVED_QUADS = 48;
	private static final int QUADS_PER_EXTRA_DRAW = 128;

	private static double camX, camY, camZ;
	private static boolean enabled;
	private static boolean allowSplit;
	// render-thread scratch, reused every section (no per-frame garbage)
	private static final boolean[] VISIBLE = new boolean[FaceRanges.GROUPS];
	private static final int[] RANGE_START = new int[FaceRanges.GROUPS];
	private static final int[] RANGE_END = new int[FaceRanges.GROUPS];

	// statistics for the HUD (per frame)
	private static int quadsSubmitted, quadsCulled;
	private static int lastSubmitted, lastCulled;

	private FaceCulling() {
	}

	/**
	 * Face ranges live in a field on the vertex buffer itself ({@link FaceRangeCarrier} on
	 * GpuBuffer): one field read per section and frame instead of a WeakHashMap lookup, which
	 * also had to drain its reference queue on every call.
	 */
	public static void register(GpuBuffer vertexBuffer, FaceRanges ranges) {
		if (vertexBuffer instanceof FaceRangeCarrier c) c.nitrogenium$setBufferFaceRanges(ranges);
	}

	private static FaceRanges ranges(GpuBuffer vertexBuffer) {
		return vertexBuffer instanceof FaceRangeCarrier c ? c.nitrogenium$getBufferFaceRanges() : null;
	}

	/** Start of {@code WorldRenderer#renderBlockLayers}: camera position for this frame. */
	public static void beginFrame(double x, double y, double z) {
		camX = x;
		camY = y;
		camZ = z;
		enabled = NitrogeniumConfig.get().directionalFaceCulling;
		allowSplit = EnvironmentDetector.get().driver().allowMultiDrawIndirect();
		lastSubmitted = quadsSubmitted;
		lastCulled = quadsCulled;
		quadsSubmitted = 0;
		quadsCulled = 0;
	}

	/**
	 * Replacement for {@code list.add(element)} inside renderBlockLayers. Allocation-free except for
	 * the replacement draw objects themselves.
	 * <p>
	 * On GL translators (MobileGlues, GL4ES, ANGLE...) every extra draw call is expensive, so the
	 * section is always drawn with ONE draw covering the smallest contiguous range of visible face
	 * groups (groups at either end that face away are dropped for free). Splitting into several
	 * draws is only allowed where multi-draw is cheap (desktop GL, Zink).
	 */
	@SuppressWarnings({"unchecked", "rawtypes"})
	public static boolean add(List list, Object element, Operation<Boolean> passThrough) {
		if (!enabled || !(element instanceof RenderPass.RenderObject<?> ro) || ro.indexBuffer() != null) {
			return passThrough.call(list, element);
		}
		FaceRanges r = ranges(ro.vertexBuffer());
		if (r == null || r.totalQuads * 6 != ro.indexCount()) {
			return passThrough.call(list, element);
		}

		computeVisible(r);
		int culled = 0;
		int first = -1;
		int last = -1;
		for (int g = 0; g < FaceRanges.GROUPS; g++) {
			if (!VISIBLE[g]) {
				culled += r.count[g];
			} else if (r.count[g] > 0) {
				if (first < 0) first = g;
				last = g;
			}
		}
		if (first < 0) {
			quadsCulled += r.totalQuads; // every face of this layer points away from the camera
			return true;
		}
		if (culled < MIN_SAVED_QUADS) {
			quadsSubmitted += r.totalQuads;
			return passThrough.call(list, element);
		}

		if (!allowSplit) {
			int s = r.start[first];
			int e = r.start[last] + r.count[last];
			int drawn = e - s;
			if (r.totalQuads - drawn < MIN_SAVED_QUADS) {
				quadsSubmitted += r.totalQuads;
				return passThrough.call(list, element);
			}
			quadsSubmitted += drawn;
			quadsCulled += r.totalQuads - drawn;
			return list.add(new RenderPass.RenderObject(ro.slot(), ro.vertexBuffer(), ro.indexBuffer(), ro.indexType(),
					ro.firstIndex() + s * 6, drawn * 6, ro.uniformUploaderConsumer()));
		}

		// merge visible groups into contiguous ranges
		int n = 0;
		for (int g = 0; g < FaceRanges.GROUPS; g++) {
			if (!VISIBLE[g] || r.count[g] == 0) continue;
			int s = r.start[g];
			int e = s + r.count[g];
			if (n > 0 && RANGE_END[n - 1] == s) RANGE_END[n - 1] = e;
			else {
				RANGE_START[n] = s;
				RANGE_END[n] = e;
				n++;
			}
		}
		if (n > 1 && culled < QUADS_PER_EXTRA_DRAW * (n - 1)) {
			quadsSubmitted += r.totalQuads;
			return passThrough.call(list, element);
		}
		quadsCulled += culled;
		quadsSubmitted += r.totalQuads - culled;
		for (int i = 0; i < n; i++) {
			list.add(new RenderPass.RenderObject(ro.slot(), ro.vertexBuffer(), ro.indexBuffer(), ro.indexType(),
					ro.firstIndex() + RANGE_START[i] * 6, (RANGE_END[i] - RANGE_START[i]) * 6, ro.uniformUploaderConsumer()));
		}
		return true;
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

	public static int lastSubmittedQuads() {
		return lastSubmitted;
	}

	public static int lastCulledQuads() {
		return lastCulled;
	}
}
