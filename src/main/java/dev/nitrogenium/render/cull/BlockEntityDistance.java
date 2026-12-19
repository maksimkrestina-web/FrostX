package dev.nitrogenium.render.cull;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

import java.lang.reflect.Method;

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

	@SuppressWarnings("rawtypes")
	public static boolean usesDefaultCheck(BlockEntityRenderer renderer) {
		return DEFAULT_CHECK.get(renderer.getClass());
	}

	/** Same comparison as {@code Vec3d#isInRange}: squared distance from the block centre, strictly less. */
	public static boolean inRange(BlockEntity be, Vec3d camera, int renderDistance) {
		BlockPos pos = be.getPos();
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
			if (p.length == 2 && p[1] == Vec3d.class && BlockEntity.class.isAssignableFrom(p[0])) return true;
		}
		return false;
	}
}
