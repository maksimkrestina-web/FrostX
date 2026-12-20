package dev.nitrogenium.render.cull;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.block.entity.BeaconBlockEntity;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.EndGatewayBlockEntity;
import net.minecraft.block.entity.StructureBlockBlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;

import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

/**
 * Entity Culling: entities and block entities hidden behind solid blocks are not rendered.
 * <p>
 * While the frame collects entities, every candidate that vanilla would draw is written into a
 * batch together with its bounding box. At the next frame the batch goes to a background thread
 * that casts rays from the camera to the centre and corners of each box through the block grid;
 * if every ray hits an opaque full block, the object is marked occluded and skipped from then on
 * until a later test sees it again. The render thread only reads a flag, so the cost on it is a
 * few array writes per object.
 * <p>
 * Tests run in waves: a new wave starts when the camera moved half a block or 250 ms passed; within
 * a wave only objects that moved (or were never tested) are queued again, so a still scene costs the
 * worker almost nothing and leaves the cores to chunk meshing. Rays read block states straight from
 * the chunk sections (last section cached, empty sections answered without a lookup).
 */
public final class OcclusionCuller {
	private static final int MAX_TRACE = 128;
	/** Objects tested per batch; anything beyond is simply drawn (and not left hidden by an old result). */
	static final int MAX_BATCH = 4096;

	private static final class Batch {
		Object[] targets = new Object[256];
		double[] boxes = new double[256 * 6];
		int size;
		double camX, camY, camZ;
		/** World the targets belong to; the worker never tests a batch against another world. */
		ClientWorld world;

		boolean add(Object o, double x0, double y0, double z0, double x1, double y1, double z1) {
			if (size >= MAX_BATCH) return false;
			if (size == targets.length) {
				targets = java.util.Arrays.copyOf(targets, size * 2);
				boxes = java.util.Arrays.copyOf(boxes, size * 12);
			}
			targets[size] = o;
			int b = size * 6;
			boxes[b] = x0;
			boxes[b + 1] = y0;
			boxes[b + 2] = z0;
			boxes[b + 3] = x1;
			boxes[b + 4] = y1;
			boxes[b + 5] = z1;
			size++;
			return true;
		}

		void clear() {
			java.util.Arrays.fill(targets, 0, size, null);
			size = 0;
			world = null;
		}
	}

	private static final AtomicReference<Batch> FREE = new AtomicReference<>(new Batch());
	private static final AtomicReference<Batch> SPARE = new AtomicReference<>(new Batch());
	private static final AtomicReference<Batch> PENDING = new AtomicReference<>();
	private static Batch filling;
	private static Thread worker;
	private static volatile boolean running;

	// camera of the current frame (render thread)
	private static double camX, camY, camZ;
	private static boolean cameraSet;

	private static volatile int lastEntitiesHidden, lastBlockEntitiesHidden;
	private static int countEntities, countBlockEntities;

	/** Test waves (render thread). */
	private static final double WAVE_MOVE_SQ = 0.25;
	private static final long WAVE_NANOS = 250_000_000L;
	private static int wave;
	private static double waveCamX, waveCamY, waveCamZ;
	private static long waveStart;
	private static net.minecraft.world.World waveWorld;

	private OcclusionCuller() {
	}

	/**
	 * Start of every frame (render thread).
	 * <p>
	 * Ownership: {@code filling} belongs to the render thread; a batch handed over through
	 * {@code PENDING} belongs to the worker until it comes back through {@code FREE}/{@code SPARE},
	 * cleared. A batch never outlives its world: leaving the world clears the one being filled.
	 */
	public static void onFrameStart(MinecraftClient client) {
		if (client.world == null || client.gameRenderer == null) {
			cameraSet = false;
			if (filling != null) filling.clear(); // drop references to the old world's entities
			waveWorld = null; // otherwise the closed ClientWorld (all its chunks) stays reachable in menus
			return;
		}
		Vec3d cam = client.gameRenderer.getCamera().getCameraPos();
		camX = cam.x;
		camY = cam.y;
		camZ = cam.z;
		cameraSet = true;

		// statistics of the previous frame, counted on the render thread from the flags it read
		lastEntitiesHidden = countEntities;
		lastBlockEntitiesHidden = countBlockEntities;
		countEntities = 0;
		countBlockEntities = 0;

		long now = System.nanoTime();
		double wdx = camX - waveCamX, wdy = camY - waveCamY, wdz = camZ - waveCamZ;
		if (client.world != waveWorld || now - waveStart >= WAVE_NANOS || wdx * wdx + wdy * wdy + wdz * wdz > WAVE_MOVE_SQ) {
			newWave(client.world, now);
		}

		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (!cfg.entityCulling && !cfg.blockEntityCulling) {
			filling = null;
			return;
		}
		if (filling != null && filling.size > 0) {
			if (PENDING.compareAndSet(null, filling)) {
				filling = null;
				ensureWorker();
				LockSupport.unpark(worker);
			} else {
				// the worker is still on the previous batch: start this one over from the current
				// camera instead of piling every frame's objects into it; the dropped objects must
				// be queued again, so a new wave starts
				filling.clear();
				newWave(client.world, System.nanoTime());
			}
		}
		if (filling == null) {
			filling = FREE.getAndSet(null);
			if (filling == null) filling = SPARE.getAndSet(null);
		}
		if (filling != null && filling.size == 0) {
			filling.camX = camX;
			filling.camY = camY;
			filling.camZ = camZ;
			filling.world = client.world;
		}
	}

	private static void newWave(net.minecraft.world.World world, long now) {
		wave++;
		waveCamX = camX;
		waveCamY = camY;
		waveCamZ = camZ;
		waveStart = now;
		waveWorld = world;
	}

	/** Wraps vanilla's entity visibility decision (frustum, distance). */
	public static boolean filterEntity(Entity entity, boolean vanilla) {
		if (!vanilla || !NitrogeniumConfig.get().entityCulling) return vanilla;
		if (entity instanceof PlayerEntity && !NitrogeniumConfig.get().cullPlayers) return true;
		if (entity.isGlowing() || entity.hasPassengers() || entity.hasVehicle()) return true;
		Cullable c = (Cullable) entity;
		if (filling != null && c.nitrogenium$needsTest(wave, entity.getX(), entity.getY(), entity.getZ())) {
			Box box = entity.getBoundingBox();
			if (!filling.add(entity, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ)) {
				c.nitrogenium$setOccluded(false); // not tested this round: draw it
				c.nitrogenium$needsTest(wave - 1, 0, 0, 0); // and queue it again next frame
				return true;
			}
		}
		if (c.nitrogenium$isOccluded()) {
			countEntities++;
			return false;
		}
		return true;
	}

	/** Block entities: Nitrogenium distance limit, then occlusion. */
	public static boolean filterBlockEntity(BlockEntity be, boolean vanilla) {
		if (!vanilla) return false;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		BlockPos pos = be.getPos();
		if (cameraSet && cfg.blockEntityDistance < 64) {
			double dx = pos.getX() + 0.5 - camX, dy = pos.getY() + 0.5 - camY, dz = pos.getZ() + 0.5 - camZ;
			double max = cfg.blockEntityDistance;
			if (dx * dx + dy * dy + dz * dz > max * max) return false;
		}
		if (!cfg.blockEntityCulling) return true;
		// these draw far outside their block (beams, structure outlines)
		if (be instanceof BeaconBlockEntity || be instanceof EndGatewayBlockEntity || be instanceof StructureBlockBlockEntity) {
			return true;
		}
		Cullable c = (Cullable) be;
		if (filling != null && c.nitrogenium$needsTest(wave, pos.getX(), pos.getY(), pos.getZ())
				&& !filling.add(be, pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1)) {
			c.nitrogenium$setOccluded(false); // not tested this round: draw it
			c.nitrogenium$needsTest(wave - 1, 0, 0, 0); // and queue it again next frame
			return true;
		}
		if (c.nitrogenium$isOccluded()) {
			countBlockEntities++;
			return false;
		}
		return true;
	}

	/** Particle distance limit (particles are already frustum-tested by vanilla). */
	public static boolean particleVisible(double x, double y, double z) {
		int max = NitrogeniumConfig.get().particleDistance;
		if (!cameraSet || max >= 128) return true;
		double dx = x - camX, dy = y - camY, dz = z - camZ;
		return dx * dx + dy * dy + dz * dz <= (double) max * max;
	}

	public static int lastEntitiesHidden() {
		return lastEntitiesHidden;
	}

	public static int lastBlockEntitiesHidden() {
		return lastBlockEntitiesHidden;
	}

	// ------------------------------------------------------------------ worker

	private static synchronized void ensureWorker() {
		if (worker != null && worker.isAlive()) return;
		running = true;
		worker = new Thread(OcclusionCuller::run, "Nitrogenium-Occlusion");
		worker.setDaemon(true);
		worker.setPriority(Thread.NORM_PRIORITY - 1);
		worker.start();
	}

	private static void run() {
		Tracer tracer = new Tracer();
		while (running) {
			Batch batch = PENDING.getAndSet(null);
			if (batch == null) {
				LockSupport.parkNanos(50_000_000L);
				continue;
			}
			try {
				process(batch, tracer);
			} catch (Throwable t) {
				Nitrogenium.LOGGER.warn("[Nitrogenium] Occlusion test failed; objects stay visible", t);
				for (int i = 0; i < batch.size; i++) {
					if (batch.targets[i] instanceof Cullable c) c.nitrogenium$setOccluded(false);
				}
			} finally {
				tracer.end();
			}
			batch.clear();
			if (!FREE.compareAndSet(null, batch)) SPARE.set(batch);
		}
	}

	private static void process(Batch batch, Tracer tracer) {
		ClientWorld world = batch.world;
		// the player left or changed worlds since the batch was filled: its results mean nothing now
		if (world == null || world != MinecraftClient.getInstance().world) return;
		tracer.begin(world);
		boolean cameraInWall = tracer.opaque((int) Math.floor(batch.camX), (int) Math.floor(batch.camY), (int) Math.floor(batch.camZ));
		for (int i = 0; i < batch.size; i++) {
			Object o = batch.targets[i];
			if (!(o instanceof Cullable c)) continue;
			int b = i * 6;
			boolean visible = cameraInWall || tracer.boxVisible(batch.camX, batch.camY, batch.camZ,
					batch.boxes[b], batch.boxes[b + 1], batch.boxes[b + 2],
					batch.boxes[b + 3], batch.boxes[b + 4], batch.boxes[b + 5]);
			c.nitrogenium$setOccluded(!visible);
		}
	}

	/**
	 * Voxel ray caster reading block states straight from chunk sections. The last section is
	 * cached (rays walk through the same section for many steps), missing chunks and empty sections
	 * are see-through without touching any block data.
	 */
	static final class Tracer {
		private ClientWorld world;
		private int secX = Integer.MIN_VALUE, secY, secZ;
		private ChunkSection section;
		private int chunkX = Integer.MIN_VALUE, chunkZ;
		private WorldChunk chunk;

		void begin(ClientWorld world) {
			this.world = world;
			forget();
		}

		/** Forget the world between batches, so a closed world is not kept alive by the worker. */
		void end() {
			world = null;
			forget();
		}

		private void forget() {
			secX = Integer.MIN_VALUE;
			section = null;
			chunkX = Integer.MIN_VALUE;
			chunk = null;
		}

		boolean opaque(int x, int y, int z) {
			int sx = x >> 4, sy = y >> 4, sz = z >> 4;
			if (sx != secX || sy != secY || sz != secZ) {
				secX = sx;
				secY = sy;
				secZ = sz;
				section = sectionAt(sx, sy, sz);
			}
			ChunkSection s = section;
			if (s == null) return false;
			try {
				return s.getBlockState(x & 15, y & 15, z & 15).isOpaqueFullCube();
			} catch (RuntimeException e) {
				return false; // section changed under us: treat as see-through
			}
		}

		private ChunkSection sectionAt(int sx, int sy, int sz) {
			if (sx != chunkX || sz != chunkZ) {
				chunkX = sx;
				chunkZ = sz;
				try {
					chunk = world.getChunkManager().getChunk(sx, sz, ChunkStatus.FULL, false);
				} catch (RuntimeException e) {
					chunk = null;
				}
			}
			WorldChunk c = chunk;
			if (c == null) return null;
			ChunkSection[] sections = c.getSectionArray();
			int index = sy - (c.getBottomY() >> 4);
			if (index < 0 || index >= sections.length) return null;
			ChunkSection s = sections[index];
			return s == null || s.isEmpty() ? null : s;
		}

		boolean boxVisible(double cx, double cy, double cz, double x0, double y0, double z0, double x1, double y1, double z1) {
			double mx = (x0 + x1) * 0.5, my = (y0 + y1) * 0.5, mz = (z0 + z1) * 0.5;
			double dx = mx - cx, dy = my - cy, dz = mz - cz;
			double dist2 = dx * dx + dy * dy + dz * dz;
			if (dist2 < 9.0 || dist2 > (double) MAX_TRACE * MAX_TRACE) return true;
			// camera inside the box
			if (cx >= x0 && cx <= x1 && cy >= y0 && cy <= y1 && cz >= z0 && cz <= z1) return true;
			if (ray(cx, cy, cz, mx, my, mz)) return true;
			double e = 0.05;
			x0 += e; y0 += e; z0 += e; x1 -= e; y1 -= e; z1 -= e;
			return ray(cx, cy, cz, x0, y0, z0) || ray(cx, cy, cz, x1, y0, z0)
					|| ray(cx, cy, cz, x0, y1, z0) || ray(cx, cy, cz, x1, y1, z0)
					|| ray(cx, cy, cz, x0, y0, z1) || ray(cx, cy, cz, x1, y0, z1)
					|| ray(cx, cy, cz, x0, y1, z1) || ray(cx, cy, cz, x1, y1, z1);
		}

		/** True if no opaque full block lies strictly between the two points (Amanatides–Woo). */
		boolean ray(double sx, double sy, double sz, double ex, double ey, double ez) {
			int x = (int) Math.floor(sx), y = (int) Math.floor(sy), z = (int) Math.floor(sz);
			int tx = (int) Math.floor(ex), ty = (int) Math.floor(ey), tz = (int) Math.floor(ez);
			double dx = ex - sx, dy = ey - sy, dz = ez - sz;
			int stepX = dx > 0 ? 1 : -1, stepY = dy > 0 ? 1 : -1, stepZ = dz > 0 ? 1 : -1;
			double tDeltaX = dx == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dx);
			double tDeltaY = dy == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dy);
			double tDeltaZ = dz == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dz);
			double tMaxX = dx == 0 ? Double.MAX_VALUE : (dx > 0 ? (x + 1 - sx) : (sx - x)) * tDeltaX;
			double tMaxY = dy == 0 ? Double.MAX_VALUE : (dy > 0 ? (y + 1 - sy) : (sy - y)) * tDeltaY;
			double tMaxZ = dz == 0 ? Double.MAX_VALUE : (dz > 0 ? (z + 1 - sz) : (sz - z)) * tDeltaZ;
			for (int guard = 0; guard < MAX_TRACE * 3 + 3; guard++) {
				if (tMaxX < tMaxY) {
					if (tMaxX < tMaxZ) {
						x += stepX;
						tMaxX += tDeltaX;
					} else {
						z += stepZ;
						tMaxZ += tDeltaZ;
					}
				} else if (tMaxY < tMaxZ) {
					y += stepY;
					tMaxY += tDeltaY;
				} else {
					z += stepZ;
					tMaxZ += tDeltaZ;
				}
				if (x == tx && y == ty && z == tz) return true; // reached the target's own block
				if (opaque(x, y, z)) return false;
			}
			return true;
		}
	}
}
