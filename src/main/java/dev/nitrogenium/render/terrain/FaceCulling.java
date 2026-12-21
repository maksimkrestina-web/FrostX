package dev.nitrogenium.render.terrain;

import com.mojang.renderpearl.api.buffers.GpuBuffer;

/** Minecraft 26.1+ stub: face culling splits the per-section draw list, which vanilla replaced. */
public final class FaceCulling {
	private FaceCulling() {
	}

	public static void register(GpuBuffer vertexBuffer, FaceRanges ranges) {
	}

	public static void beginFrame(double x, double y, double z) {
	}

	public static long visibleSpan(FaceRanges r) {
		return -1;
	}

	public static int lastSubmittedQuads() {
		return 0;
	}

	public static int lastCulledQuads() {
		return 0;
	}
}
