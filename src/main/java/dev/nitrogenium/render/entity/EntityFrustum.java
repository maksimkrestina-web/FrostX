package dev.nitrogenium.render.entity;

import net.minecraft.client.MinecraftClient;
import dev.nitrogenium.mixin.render.entity.FrustumInvoker;
import net.minecraft.util.math.Box;
import org.joml.FrustumIntersection;

/**
 * Hand-over between the three hooks in {@code EntityRenderer#shouldRender} (render thread only):
 * the margin vanilla would have added with {@code Box.expand} is remembered and applied in the
 * frustum test. Other threads (if a mod ever calls shouldRender off-thread) keep vanilla's path.
 */
public final class EntityFrustum {
	private static double pendingMargin = -1.0;

	private EntityFrustum() {
	}

	/** True if the expansion is deferred (the caller then skips creating the enlarged box). */
	public static boolean defer(double margin) {
		if (margin < 0.0 || !onRenderThread()) return false;
		pendingMargin = margin;
		return true;
	}

	/** {@code expand(m)} grows every side by 2m, so the average side length too. */
	public static double averageWithMargin(double average) {
		double m = pendingMargin;
		return m > 0.0 && onRenderThread() ? average + 2.0 * m : average;
	}

	/** Margin for the following frustum test, or -1 if none was deferred; clears it either way. */
	public static double takeMargin() {
		if (!onRenderThread()) return -1.0;
		double m = pendingMargin;
		pendingMargin = -1.0;
		return m;
	}

	private static boolean onRenderThread() {
		return MinecraftClient.getInstance().isOnThread();
	}

	public static boolean visible(FrustumInvoker frustum, Box box, double m) {
		int r = frustum.nitrogenium$intersectAab(box.minX - m, box.minY - m, box.minZ - m,
				box.maxX + m, box.maxY + m, box.maxZ + m);
		return r == FrustumIntersection.INSIDE || r == FrustumIntersection.INTERSECT;
	}
}
