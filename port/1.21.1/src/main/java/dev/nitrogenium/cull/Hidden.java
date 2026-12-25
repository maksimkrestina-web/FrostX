package dev.nitrogenium.cull;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Creatures and block entities behind walls are not drawn. Lines of sight run from the camera to the middle and the
 * corners of the thing; one that gets through is enough. The answer is worked out on the spot, for the picture in which
 * it is used, so nothing appears too late. It is kept: what is hidden is looked at again as soon as it, the camera or a
 * block near by has moved, what can be seen only now and then. Render thread only.
 */
public final class Hidden {
	/** What was found out about one thing. */
	public static final class Memory {
		boolean hidden;
		/** The {@link Hidden#place} it was found out for, and when to look again although the thing can be seen. */
		int place = -1, again;
		double x, y, z;

		/** The last answer. */
		public boolean hidden() {
			return hidden;
		}
	}

	/** Nearer things are always drawn, farther ones too: a line of sight would take longer than drawing them. */
	private static final double NEAR = 3, FAR = 128;
	/** The camera or a thing may move that far before an answer is outdated. */
	private static final double MOVED = 0.1;
	/** Frames between two looks at something that can be seen, and at something hidden although nothing has moved. */
	private static final int PAUSE = 12, REST = 120;

	private static final Walls WALLS = new Walls();
	private static boolean active, inWall;
	private static double camX, camY, camZ, placeX, placeY, placeZ;
	/** Counts places of the camera and changes of the world. */
	private static int place, frame;
	private static int entities, blockEntities, lastEntities, lastBlockEntities;

	private Hidden() {
	}

	/** Start of every frame. */
	public static void frame(Minecraft client) {
		lastEntities = entities;
		lastBlockEntities = blockEntities;
		entities = blockEntities = 0;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		active = client.level != null && client.gameRenderer != null && (cfg.entityCulling || cfg.blockEntityCulling);
		if (!active) {
			WALLS.leave();
			place++;
			return;
		}
		Vec3 at = client.gameRenderer.getMainCamera().getPosition();
		camX = at.x;
		camY = at.y;
		camZ = at.z;
		frame++;
		boolean changed = WALLS.begin(client.level);
		double dx = camX - placeX, dy = camY - placeY, dz = camZ - placeZ;
		if (changed || dx * dx + dy * dy + dz * dz > MOVED * MOVED) {
			place++;
			placeX = camX;
			placeY = camY;
			placeZ = camZ;
			inWall = WALLS.solid((int) Math.floor(camX), (int) Math.floor(camY), (int) Math.floor(camZ));
		}
	}

	/** A section has to be drawn anew. */
	public static void stirred(int x, int y, int z) {
		WALLS.stirred(x, y, z);
	}

	/** Whether an entity the game would draw can be left out. */
	public static boolean hides(Entity e) {
		if (!active || inWall || !NitrogeniumConfig.get().entityCulling) return false;
		if (e instanceof Player && !NitrogeniumConfig.get().cullPlayers || e.isCurrentlyGlowing() || e.isVehicle() || e.isPassenger() || e.isCustomNameVisible()) return false;
		Memory m = ((Hideable) e).nitrogenium$memory();
		double x = e.getX(), y = e.getY(), z = e.getZ(), dx = x - m.x, dy = y - m.y, dz = z - m.z;
		if (m.hidden ? m.place != place || frame - m.again >= 0 || dx * dx + dy * dy + dz * dz > MOVED * MOVED : m.place != place && frame - m.again >= 0) {
			m.x = x;
			m.y = y;
			m.z = z;
			AABB b = e.getBoundingBox();
			// between two ticks it is drawn somewhere between its last place and this one
			double lx = e.xo - x, ly = e.yo - y, lz = e.zo - z;
			look(m, b.minX + Math.min(0, lx), b.minY + Math.min(0, ly), b.minZ + Math.min(0, lz), b.maxX + Math.max(0, lx), b.maxY + Math.max(0, ly), b.maxZ + Math.max(0, lz), e.getId());
		}
		if (m.hidden) entities++;
		return m.hidden;
	}

	/** Whether a block entity can be left out. */
	public static boolean hides(BlockEntity e) {
		if (!active || inWall || !NitrogeniumConfig.get().blockEntityCulling) return false;
		// these draw far outside their block (beams, outlines)
		if (e instanceof BeaconBlockEntity || e instanceof TheEndGatewayBlockEntity || e instanceof StructureBlockEntity) return false;
		Memory m = ((Hideable) e).nitrogenium$memory();
		if (m.hidden ? m.place != place || frame - m.again >= 0 : m.place != place && frame - m.again >= 0) {
			int x = e.getBlockPos().getX(), y = e.getBlockPos().getY(), z = e.getBlockPos().getZ();
			look(m, x, y, z, x + 1, y + 1, z + 1, x ^ y ^ z);
		}
		if (m.hidden) blockEntities++;
		return m.hidden;
	}

	private static void look(Memory m, double x0, double y0, double z0, double x1, double y1, double z1, int number) {
		m.place = place;
		m.hidden = !seen(x0, y0, z0, x1, y1, z1);
		m.again = frame + (m.hidden ? REST + (number & 63) : PAUSE + (number & 7)); // not all in the same frame
	}

	private static boolean seen(double x0, double y0, double z0, double x1, double y1, double z1) {
		double x = (x0 + x1) * 0.5, y = (y0 + y1) * 0.5, z = (z0 + z1) * 0.5, dx = x - camX, dy = y - camY, dz = z - camZ, far = dx * dx + dy * dy + dz * dz;
		if (far < NEAR * NEAR || far > FAR * FAR || camX >= x0 && camX <= x1 && camY >= y0 && camY <= y1 && camZ >= z0 && camZ <= z1) return true;
		// very large things can look around a corner between two of their own
		if (x1 - x0 > 3 || y1 - y0 > 4 || z1 - z0 > 3) return true;
		if (WALLS.open(camX, camY, camZ, x, y, z)) return true;
		double e = 0.05;
		x0 += e;
		y0 += e;
		z0 += e;
		x1 -= e;
		y1 -= e;
		z1 -= e;
		return WALLS.open(camX, camY, camZ, x0, y1, z0) || WALLS.open(camX, camY, camZ, x1, y1, z1) || WALLS.open(camX, camY, camZ, x1, y1, z0) || WALLS.open(camX, camY, camZ, x0, y1, z1)
				|| WALLS.open(camX, camY, camZ, x0, y0, z0) || WALLS.open(camX, camY, camZ, x1, y0, z1) || WALLS.open(camX, camY, camZ, x1, y0, z0) || WALLS.open(camX, camY, camZ, x0, y0, z1);
	}

	/** Entities left out of the last picture. */
	public static int entities() {
		return lastEntities;
	}

	/** Block entities left out of the last picture. */
	public static int blockEntities() {
		return lastBlockEntities;
	}
}
