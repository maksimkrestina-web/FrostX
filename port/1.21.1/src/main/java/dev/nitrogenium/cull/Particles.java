package dev.nitrogenium.cull;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.governor.Pace;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Set;

/** How many particles there may be, how far they are drawn, and whether they can hit anything. Render thread only. */
public final class Particles {
	/** From this setting on there is no limit. */
	private static final int NO_CAP = 16384, NO_LIMIT = 128;

	private static final class Decoration {
		/** Come in floods and say nothing: smoke, clouds, splashes. */
		static final Set<ParticleType<?>> TYPES = Set.of(ParticleTypes.SMOKE, ParticleTypes.LARGE_SMOKE, ParticleTypes.CAMPFIRE_COSY_SMOKE, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
				ParticleTypes.POOF, ParticleTypes.CLOUD, ParticleTypes.EXPLOSION, ParticleTypes.SPLASH, ParticleTypes.BUBBLE, ParticleTypes.FALLING_WATER, ParticleTypes.DRIPPING_WATER,
				ParticleTypes.WHITE_ASH, ParticleTypes.ASH, ParticleTypes.SPORE_BLOSSOM_AIR, ParticleTypes.FALLING_SPORE_BLOSSOM);
	}

	private static final BlockPos.MutableBlockPos POS = new BlockPos.MutableBlockPos();
	/** How many there are: counted once per tick, and one by one as they are added. */
	private static int live;
	private static double credit;
	private static int decoration;
	// distances of the frame
	private static double camX, camY, camZ, near, far;
	private static boolean limited;

	private Particles() {
	}

	/** Start of every frame. */
	public static void frame(Minecraft client) {
		int most = NitrogeniumConfig.get().particleDistance;
		limited = most < NO_LIMIT && client.level != null && client.gameRenderer != null;
		if (!limited) return;
		Vec3 at = client.gameRenderer.getMainCamera().getPosition();
		camX = at.x;
		camY = at.y;
		camZ = at.z;
		far = most;
		near = most * 0.75;
	}

	public static int live() {
		return live;
	}

	public static void counted(int all) {
		live = all;
	}

	public static void added() {
		live++;
	}

	public static boolean full() {
		int most = NitrogeniumConfig.get().maxParticles;
		return most < NO_CAP && live >= most;
	}

	/**
	 * Whether a particle may come into being. From three quarters of the limit on, and while the frame rate asked for is
	 * missed, fewer are let through, evenly, so a farm or a fire goes on smoking, only thinner.
	 */
	public static boolean welcome(ParticleType<?> type) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (cfg.thinParticles && Decoration.TYPES.contains(type) && ++decoration % 3 != 0) return false;
		double share = Math.min(cfg.maxParticles >= NO_CAP ? 1 : share(live, cfg.maxParticles), Pace.particles());
		if (share >= 1) {
			credit = 0;
			return true;
		}
		if ((credit += share) < 1) return false;
		credit--;
		return true;
	}

	/** How many of the new particles are let through. */
	static double share(int live, int most) {
		double from = most * 0.75;
		return live <= from ? 1 : live >= most ? 0 : (most - live) / (most - from);
	}

	/** Whether it is near enough to be drawn. A cloud gets thinner over the last quarter of the distance instead of ending at a line. */
	public static boolean shown(Object particle, double x, double y, double z) {
		if (!limited) return true;
		double dx = x - camX, dy = y - camY, dz = z - camZ, d = dx * dx + dy * dy + dz * dz;
		if (d <= near * near) return true;
		return d <= far * far && number(particle) >= (Math.sqrt(d) - near) / (far - near);
	}

	/** From 0 to 1, always the same for one particle. */
	static double number(Object o) {
		int h = System.identityHashCode(o) * 0x9E3779B9;
		return ((h ^ h >>> 16) & 0xFFFFFF) / (double) 0x1000000;
	}

	/** Whether there is nothing a particle could hit on its way: then the game need not collect the shapes of the blocks around. */
	public static boolean free(Level level, AABB box, Vec3 way) {
		int x0 = Mth.floor(box.minX + Math.min(0, way.x) - 1e-7), x1 = Mth.floor(box.maxX + Math.max(0, way.x) + 1e-7);
		int y0 = Mth.floor(box.minY + Math.min(0, way.y) - 1e-7), y1 = Mth.floor(box.maxY + Math.max(0, way.y) + 1e-7);
		int z0 = Mth.floor(box.minZ + Math.min(0, way.z) - 1e-7), z1 = Mth.floor(box.maxZ + Math.max(0, way.z) + 1e-7);
		if (x1 - x0 > 1 || y1 - y0 > 1 || z1 - z0 > 1) return false;
		for (int z = z0 - 1; z <= z1 + 1; z++) {
			for (int y = y0 - 1; y <= y1 + 1; y++) {
				for (int x = x0 - 1; x <= x1 + 1; x++) {
					// blocks beside the way matter if they are larger than a block, those at an edge only while a piston moves them
					int beside = (x < x0 || x > x1 ? 1 : 0) + (y < y0 || y > y1 ? 1 : 0) + (z < z0 || z > z1 ? 1 : 0);
					if (beside == 3) continue;
					BlockState s = level.getBlockState(POS.set(x, y, z));
					if (s.isAir()) continue;
					if (beside == 0 ? !s.getCollisionShape(level, POS).isEmpty() : beside == 1 ? s.hasLargeCollisionShape() : s.is(Blocks.MOVING_PISTON)) return false;
				}
			}
		}
		return true;
	}
}
