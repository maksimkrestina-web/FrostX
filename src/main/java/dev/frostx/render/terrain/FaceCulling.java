package dev.frostx.render.terrain;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.systems.RenderPass;
import dev.frostx.config.FrostXConfig;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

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

	private static final Map<GpuBuffer, FaceRanges> BY_VERTEX_BUFFER = new WeakHashMap<>();
	private static double camX, camY, camZ;
	private static boolean enabled;

	// statistics for the HUD (per frame)
	private static int quadsSubmitted, quadsCulled;
	private static int lastSubmitted, lastCulled;

	private FaceCulling() {
	}

	public static void register(GpuBuffer vertexBuffer, FaceRanges ranges) {
		if (vertexBuffer == null) return;
		if (ranges == null) BY_VERTEX_BUFFER.remove(vertexBuffer);
		else BY_VERTEX_BUFFER.put(vertexBuffer, ranges);
	}

	/** Start of {@code WorldRenderer#renderBlockLayers}: camera position for this frame. */
	public static void beginFrame(double x, double y, double z) {
		camX = x;
		camY = y;
		camZ = z;
		enabled = FrostXConfig.get().directionalFaceCulling;
		lastSubmitted = quadsSubmitted;
		lastCulled = quadsCulled;
		quadsSubmitted = 0;
		quadsCulled = 0;
	}

	/** Replacement for {@code list.add(element)} inside renderBlockLayers. */
	@SuppressWarnings({"unchecked", "rawtypes"})
	public static boolean add(List list, Object element) {
		if (!enabled || !(element instanceof RenderPass.RenderObject<?> ro) || ro.indexBuffer() != null) {
			return list.add(element);
		}
		FaceRanges r = BY_VERTEX_BUFFER.get(ro.vertexBuffer());
		if (r == null || r.totalQuads * 6 != ro.indexCount()) {
			return list.add(element);
		}

		boolean[] visible = visibleGroups(r);
		int culled = 0;
		for (int g = 0; g < FaceRanges.GROUPS; g++) if (!visible[g]) culled += r.count[g];
		if (culled < MIN_SAVED_QUADS) {
			quadsSubmitted += r.totalQuads;
			return list.add(element);
		}

		// merge visible groups into contiguous ranges
		int[] rs = new int[FaceRanges.GROUPS];
		int[] re = new int[FaceRanges.GROUPS];
		int n = 0;
		for (int g = 0; g < FaceRanges.GROUPS; g++) {
			if (!visible[g] || r.count[g] == 0) continue;
			int s = r.start[g];
			int e = s + r.count[g];
			if (n > 0 && re[n - 1] == s) re[n - 1] = e;
			else {
				rs[n] = s;
				re[n] = e;
				n++;
			}
		}
		if (n > 1 && culled < QUADS_PER_EXTRA_DRAW * (n - 1)) {
			quadsSubmitted += r.totalQuads;
			return list.add(element);
		}
		quadsCulled += culled;
		quadsSubmitted += r.totalQuads - culled;
		for (int i = 0; i < n; i++) {
			list.add(new RenderPass.RenderObject(ro.slot(), ro.vertexBuffer(), ro.indexBuffer(), ro.indexType(),
					ro.firstIndex() + rs[i] * 6, (re[i] - rs[i]) * 6, ro.uniformUploaderConsumer()));
		}
		return true;
	}

	private static boolean[] visibleGroups(FaceRanges r) {
		boolean[] v = new boolean[FaceRanges.GROUPS];
		v[FaceRanges.UNASSIGNED] = true;
		v[FaceRanges.POS_X] = camX >= r.originX - MARGIN;
		v[FaceRanges.NEG_X] = camX <= r.originX + 16 + MARGIN;
		v[FaceRanges.POS_Y] = camY >= r.originY - MARGIN;
		v[FaceRanges.NEG_Y] = camY <= r.originY + 16 + MARGIN;
		v[FaceRanges.POS_Z] = camZ >= r.originZ - MARGIN;
		v[FaceRanges.NEG_Z] = camZ <= r.originZ + 16 + MARGIN;
		return v;
	}

	public static int lastSubmittedQuads() {
		return lastSubmitted;
	}

	public static int lastCulledQuads() {
		return lastCulled;
	}
}
