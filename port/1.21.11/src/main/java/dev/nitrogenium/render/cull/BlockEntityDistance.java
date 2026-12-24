package dev.nitrogenium.render.cull;

import java.lang.reflect.Method;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Allocation-free replacement for {@code BlockEntityRenderer#isInRenderDistance} when a renderer
 * keeps the interface default ({@code Vec3d.ofCenter(pos).isInRange(camera, getRenderDistance())}).
 * <p>
 * Whether a renderer overrides the check is decided once per renderer class by looking for any
 * method shaped like it ({@code boolean (BlockEntity-subtype, Vec3d)}) below the interface; this
 * works with intermediary names in production and errs on the side of calling the original.
 */
public final class BlockEntityDistance {
	private static final ClassValue<Boolean> DEFAULT_CHECK = new ClassValue<>() {
		@Override
		protected Boolean computeValue(Class<?> type) {
			try {
				return !overrides(type);
			} catch (Throwable t) {
				return false; // unknown: keep vanilla's call
			}
		}
	};

	private BlockEntityDistance() {
	}

	// ---------------------------------------------------------------- Nitrogenium distance limit

	/** Returned by {@link #effectiveLimit} when no Nitrogenium limit applies (vanilla's own distances only). */
	public static final double UNLIMITED = 1.0e9;
	/** Setting value from which the limit is off (the option's maximum). */
	static final int SETTING_OFF = 64;
	/** Block entities drawn per frame above which the limit starts to close in (crowded bases, sign walls). */
	static final int BUDGET = 512;
	/** The adaptive limit never goes below this (blocks). */
	static final double MIN_LIMIT = 24.0;
	/** Hysteresis: a block entity hidden by distance comes back only this much inside the limit (blocks). */
	static final double HYSTERESIS = 1.5;

	/** Limit set by the budget controller (blocks); UNLIMITED while the scene is within budget. */
	private static double adaptiveLimit = UNLIMITED;
	private static int hiddenThisFrame;

	/**
	 * The distance limit this frame: the setting, closed in further while the previous frames drew
	 * more than {@link #BUDGET} block entities.
	 */
	public static double effectiveLimit(int setting) {
		double base = setting < SETTING_OFF ? setting : UNLIMITED;
		return Math.min(base, adaptiveLimit);
	}

	/**
	 * Whether a block entity at squared distance {@code d2} is beyond {@code limit}. With hysteresis:
	 * one that was hidden stays hidden until it is {@link #HYSTERESIS} blocks inside, so standing
	 * near the line (head bobbing, a boat on waves) does not make it blink.
	 */
	public static boolean beyond(double d2, double limit, boolean wasHidden) {
		double edge = wasHidden ? Math.max(0.0, limit - HYSTERESIS) : limit;
		boolean hidden = d2 > edge * edge;
		if (hidden) hiddenThisFrame++;
		return hidden;
	}

	/**
	 * End of frame ({@code seen}: block entities that reached the distance test). Shrinks the limit by
	 * 4 % per frame while more than {@link #BUDGET} were drawn and widens it by 2 % per frame once
	 * fewer than 70 % of it are: the edge moves gradually, so block entities leave and return a few
	 * at a time, farthest first.
	 */
	public static void endFrame(int seen) {
		int drawn = seen - hiddenThisFrame;
		hiddenThisFrame = 0;
		adaptiveLimit = nextLimit(adaptiveLimit, drawn, farthestHint);
		farthestHint = 0;
	}

	/** Largest distance seen this frame (starting point when the controller engages). */
	private static double farthestHint;

	/** Reports a block entity's distance (squared) to the controller. */
	public static void observe(double d2) {
		if (d2 > farthestHint) farthestHint = d2;
	}

	static double nextLimit(double limit, int drawn, double farthestSq) {
		if (drawn > BUDGET) {
			double from = limit >= UNLIMITED ? Math.sqrt(farthestSq) : limit;
			return Math.max(MIN_LIMIT, from * 0.96);
		}
		if (limit < UNLIMITED && drawn < BUDGET * 7 / 10) {
			double next = limit * 1.02;
			// far enough: switch the controller off again
			return next > 160.0 ? UNLIMITED : next;
		}
		return limit;
	}

	static void resetForTest() {
		adaptiveLimit = UNLIMITED;
		hiddenThisFrame = 0;
		farthestHint = 0;
	}

	@SuppressWarnings("rawtypes")
	public static boolean usesDefaultCheck(BlockEntityRenderer renderer) {
		return DEFAULT_CHECK.get(renderer.getClass());
	}

	/** Same comparison as {@code Vec3d#isInRange}: squared distance from the block centre, strictly less. */
	public static boolean inRange(BlockEntity be, Vec3 camera, int renderDistance) {
		BlockPos pos = be.getBlockPos();
		return inRange(pos.getX(), pos.getY(), pos.getZ(), camera.x, camera.y, camera.z, renderDistance);
	}

	static boolean inRange(int x, int y, int z, double camX, double camY, double camZ, int renderDistance) {
		double dx = x + 0.5 - camX;
		double dy = y + 0.5 - camY;
		double dz = z + 0.5 - camZ;
		double r = renderDistance;
		return dx * dx + dy * dy + dz * dz < r * r;
	}

	static boolean overrides(Class<?> type) {
		for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
			if (declaresCheck(c)) return true;
			if (interfacesDeclare(c)) return true;
		}
		return false;
	}

	private static boolean interfacesDeclare(Class<?> c) {
		for (Class<?> i : c.getInterfaces()) {
			if (i == BlockEntityRenderer.class) continue;
			if (declaresCheck(i) || interfacesDeclare(i)) return true;
		}
		return false;
	}

	private static boolean declaresCheck(Class<?> c) {
		for (Method m : c.getDeclaredMethods()) {
			if (m.getReturnType() != boolean.class) continue;
			Class<?>[] p = m.getParameterTypes();
			if (p.length == 2 && p[1] == Vec3.class && BlockEntity.class.isAssignableFrom(p[0])) return true;
		}
		return false;
	}
}
