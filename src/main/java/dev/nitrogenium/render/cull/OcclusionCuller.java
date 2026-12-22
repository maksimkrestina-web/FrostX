package dev.nitrogenium.render.cull;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.StructureBlockEntity;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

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
 * <p>
 * Hiding is fail-safe: a result only hides an object while it is fresh (from this wave or the one
 * before, and newer than the last block change near the player). Objects that were off screen for a
 * while, or whose wall was just broken, are drawn until their new result arrives instead of popping
 * in late. While the camera moves, an object counts as hidden only if it is hidden both from the
 * camera and from where the camera will be a quarter second later, so a corner being walked around
 * does not reveal objects a wave too late. Entity boxes are rounded outwards to whole blocks for the
 * test, which only makes it more careful, and lets a crowd of mobs in one pen share their rays.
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
		/** Second eye: where the camera will be shortly (equal to the camera when it is not moving). */
		double eyeX, eyeY, eyeZ;
		/** Test wave the results are written for. */
		int wave;
		/** World the targets belong to; the worker never tests a batch against another world. */
		ClientLevel world;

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
	// smoothed camera velocity (blocks/s) for the second eye
	private static double velX, velY, velZ, lastCamX, lastCamY, lastCamZ;
	private static long lastCamNanos;
	/** How far ahead the second eye looks (s), and at most how far (blocks). */
	private static final double EYE_AHEAD_S = 0.25, EYE_AHEAD_MAX = 4.0;
	/** Results of waves before this one are not trusted (a block near the player changed). */
	private static int trustedFromWave;
	private static boolean blocksChanged;
	private static long lastBlockChange;

	private static volatile int lastEntitiesHidden, lastBlockEntitiesHidden;
	private static int countEntities, countBlockEntities;
	/** Block entities that reached the distance test this frame (input of the adaptive limit). */
	private static int blockEntitiesSeen;

	/** Test waves (render thread). */
	private static final double WAVE_MOVE_SQ = 0.25;
	private static final long WAVE_NANOS = 250_000_000L;
	private static int wave;
	private static double waveCamX, waveCamY, waveCamZ;
	private static long waveStart;
	private static net.minecraft.world.level.Level waveWorld;

	private OcclusionCuller() {
	}

	/**
	 * Start of every frame (render thread).
	 * <p>
	 * Ownership: {@code filling} belongs to the render thread; a batch handed over through
	 * {@code PENDING} belongs to the worker until it comes back through {@code FREE}/{@code SPARE},
	 * cleared. A batch never outlives its world: leaving the world clears the one being filled.
	 */
	public static void onFrameStart(Minecraft client) {
		if (client.level == null || client.gameRenderer == null) {
			cameraSet = false;
			if (filling != null) filling.clear(); // drop references to the old world's entities
			waveWorld = null; // otherwise the closed ClientWorld (all its chunks) stays reachable in menus
			return;
		}
		Vec3 cam = client.gameRenderer.getMainCamera().getPosition();
		camX = cam.x;
		camY = cam.y;
		camZ = cam.z;
		cameraSet = true;
		trackVelocity(System.nanoTime());

		// statistics of the previous frame, counted on the render thread from the flags it read
		lastEntitiesHidden = countEntities;
		lastBlockEntitiesHidden = countBlockEntities;
		countEntities = 0;
		countBlockEntities = 0;
		BlockEntityDistance.endFrame(blockEntitiesSeen);
		blockEntitiesSeen = 0;

		long now = System.nanoTime();
		double wdx = camX - waveCamX, wdy = camY - waveCamY, wdz = camZ - waveCamZ;
		if (blocksChanged) {
			// a block near the player was placed or broken: every result before this wave is suspect
			blocksChanged = false;
			newWave(client.level, now);
			trustedFromWave = wave;
		} else if (client.level != waveWorld || now - waveStart >= WAVE_NANOS || wdx * wdx + wdy * wdy + wdz * wdz > WAVE_MOVE_SQ) {
			newWave(client.level, now);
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
				newWave(client.level, System.nanoTime());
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
			double speed = Math.sqrt(velX * velX + velY * velY + velZ * velZ);
			double ahead = speed < 1.0 ? 0.0 : Math.min(EYE_AHEAD_MAX, speed * EYE_AHEAD_S) / speed;
			filling.eyeX = camX + velX * ahead;
			filling.eyeY = camY + velY * ahead;
			filling.eyeZ = camZ + velZ * ahead;
			filling.world = client.level;
		}
		if (filling != null) filling.wave = wave;
	}

	/** Smoothed camera velocity (about 0.15 s); teleports reset it. */
	private static void trackVelocity(long now) {
		double dt = lastCamNanos == 0 ? 0 : (now - lastCamNanos) / 1e9;
		double dx = camX - lastCamX, dy = camY - lastCamY, dz = camZ - lastCamZ;
		lastCamX = camX;
		lastCamY = camY;
		lastCamZ = camZ;
		lastCamNanos = now;
		if (dt <= 1e-4 || dt > 0.5 || dx * dx + dy * dy + dz * dz > 100) {
			velX = velY = velZ = 0;
			return;
		}
		double k = Math.min(1.0, dt / 0.15);
		velX += (dx / dt - velX) * k;
		velY += (dy / dt - velY) * k;
		velZ += (dz / dt - velZ) * k;
	}

	/**
	 * A block was placed or broken near the player (render thread, from the section rebuild it
	 * causes). The next frame starts a new wave and stops trusting older results, so whatever a broken
	 * wall hid is drawn at once. At most every 50 ms: a stream of updates (water, a farm) cannot keep
	 * culling off.
	 */
	public static void onBlockChanged() {
		long now = System.nanoTime();
		if (now - lastBlockChange < 50_000_000L) return;
		lastBlockChange = now;
		blocksChanged = true;
	}

	/** Whether the object's last result hides it this frame (fresh enough to be trusted). */
	private static boolean hidden(Cullable c) {
		int r = c.nitrogenium$result();
		if ((r & 1) == 0) return false;
		int tested = r >> 1;
		// the result of this wave or the previous one, and not from before the last block change
		return tested >= wave - 1 && tested >= trustedFromWave;
	}

	private static void newWave(net.minecraft.world.level.Level world, long now) {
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
		if (entity instanceof Player && !NitrogeniumConfig.get().cullPlayers) return true;
		if (entity.isCurrentlyGlowing() || entity.isVehicle() || entity.isPassenger()) return true;
		Cullable c = (Cullable) entity;
		if (filling != null && c.nitrogenium$needsTest(wave, entity.getX(), entity.getY(), entity.getZ())) {
			AABB box = entity.getBoundingBox();
			if (!filling.add(entity, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ)) {
				c.nitrogenium$setOccluded(false); // not tested this round: draw it
				c.nitrogenium$needsTest(wave - 1, 0, 0, 0); // and queue it again next frame
				return true;
			}
		}
		if (hidden(c)) {
			countEntities++;
			return false;
		}
		return true;
	}

	/** Block entities: Nitrogenium distance limit, then occlusion. */
	public static boolean filterBlockEntity(BlockEntity be, boolean vanilla) {
		if (!vanilla) return false;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		BlockPos pos = be.getBlockPos();
		Cullable c = (Cullable) be;
		blockEntitiesSeen++;
		if (cameraSet) {
			double max = BlockEntityDistance.effectiveLimit(cfg.blockEntityDistance);
			double dx = pos.getX() + 0.5 - camX, dy = pos.getY() + 0.5 - camY, dz = pos.getZ() + 0.5 - camZ;
			double d2 = dx * dx + dy * dy + dz * dz;
			BlockEntityDistance.observe(d2);
			if (max < BlockEntityDistance.UNLIMITED) {
				boolean hide = BlockEntityDistance.beyond(d2, max, c.nitrogenium$distanceHidden());
				c.nitrogenium$setDistanceHidden(hide);
				if (hide) return false;
			} else {
				c.nitrogenium$setDistanceHidden(false);
			}
		}
		if (!cfg.blockEntityCulling) return true;
		// these draw far outside their block (beams, structure outlines)
		if (be instanceof BeaconBlockEntity || be instanceof TheEndGatewayBlockEntity || be instanceof StructureBlockEntity) {
			return true;
		}
		if (filling != null && c.nitrogenium$needsTest(wave, pos.getX(), pos.getY(), pos.getZ())
				&& !filling.add(be, pos.getX(), pos.getY(), pos.getZ(), pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1)) {
			c.nitrogenium$setOccluded(false); // not tested this round: draw it
			c.nitrogenium$needsTest(wave - 1, 0, 0, 0); // and queue it again next frame
			return true;
		}
		if (hidden(c)) {
			countBlockEntities++;
			return false;
		}
		return true;
	}

	/**
	 * Particle distance limit (particles are already frustum-tested by vanilla). Over the last quarter
	 * of the range particles thin out instead of ending at a hard line: each particle has a fixed
	 * threshold from its identity, so a given particle does not flicker while the distance hardly
	 * changes, and a cloud fades out particle by particle as it moves away.
	 */
	public static boolean particleVisible(Object particle, double x, double y, double z) {
		int max = NitrogeniumConfig.get().particleDistance;
		if (!cameraSet || max >= 128) return true;
		double dx = x - camX, dy = y - camY, dz = z - camZ;
		double d2 = dx * dx + dy * dy + dz * dz;
		double full = max * 0.75;
		if (d2 <= full * full) return true;
		if (d2 > (double) max * max) return false;
		double t = (Math.sqrt(d2) - full) / (max - full); // 0 at the band start, 1 at the limit
		return stableFraction(particle) >= t;
	}

	/** A fixed number in [0, 1) per object, from its identity hash (well mixed). */
	static double stableFraction(Object o) {
		int h = System.identityHashCode(o) * 0x9E3779B9;
		h ^= h >>> 16;
		return (h & 0xFFFFFF) / (double) 0x1000000;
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
					if (batch.targets[i] instanceof Cullable c) c.nitrogenium$setResult(false, batch.wave);
				}
			} finally {
				tracer.end();
			}
			batch.clear();
			if (!FREE.compareAndSet(null, batch)) SPARE.set(batch);
		}
	}

	private static void process(Batch batch, Tracer tracer) {
		ClientLevel world = batch.world;
		// the player left or changed worlds since the batch was filled: its results mean nothing now
		if (world == null || world != Minecraft.getInstance().level) return;
		tracer.begin(world);
		double ex = batch.eyeX - batch.camX, ey = batch.eyeY - batch.camY, ez = batch.eyeZ - batch.camZ;
		boolean secondEye = ex * ex + ey * ey + ez * ez > 0.09;
		boolean cameraInWall = tracer.opaque((int) Math.floor(batch.camX), (int) Math.floor(batch.camY), (int) Math.floor(batch.camZ))
				|| secondEye && tracer.opaque((int) Math.floor(batch.eyeX), (int) Math.floor(batch.eyeY), (int) Math.floor(batch.eyeZ));
		for (int i = 0; i < batch.size; i++) {
			Object o = batch.targets[i];
			if (!(o instanceof Cullable c)) continue;
			int b = i * 6;
			boolean visible = cameraInWall || tracer.boxVisibleMemo(batch, batch.boxes[b], batch.boxes[b + 1], batch.boxes[b + 2],
					batch.boxes[b + 3], batch.boxes[b + 4], batch.boxes[b + 5], secondEye);
			c.nitrogenium$setResult(!visible, batch.wave);
		}
	}

	/**
	 * Voxel ray caster reading block states straight from chunk sections. The last section is
	 * cached (rays walk through the same section for many steps), missing chunks and empty sections
	 * are see-through without touching any block data.
	 */
	static final class Tracer {
		private ClientLevel world;
		private int secX = Integer.MIN_VALUE, secY, secZ;
		private LevelChunkSection section;
		private int chunkX = Integer.MIN_VALUE, chunkZ;
		private LevelChunk chunk;

		void begin(ClientLevel world) {
			this.world = world;
			forget();
			memoGeneration++;
			if (memoGeneration == 0) {
				java.util.Arrays.fill(memoStamp, 0);
				memoGeneration = 1;
			}
		}

		// per-batch memo: whole-block boxes (relative to the camera block) and their result
		private static final int MEMO_SIZE = 1024; // power of two
		private final long[] memoKey = new long[MEMO_SIZE];
		private final int[] memoStamp = new int[MEMO_SIZE];
		private final boolean[] memoValue = new boolean[MEMO_SIZE];
		private int memoGeneration;

		/**
		 * Box test with the box rounded outwards to whole blocks (a larger box is only more likely to
		 * count as visible), so boxes in the same blocks share one result within a batch.
		 */
		boolean boxVisibleMemo(Batch batch, double x0, double y0, double z0, double x1, double y1, double z1, boolean secondEye) {
			int bx0 = (int) Math.floor(x0), by0 = (int) Math.floor(y0), bz0 = (int) Math.floor(z0);
			int bx1 = (int) Math.ceil(x1), by1 = (int) Math.ceil(y1), bz1 = (int) Math.ceil(z1);
			int ox = (int) Math.floor(batch.camX), oy = (int) Math.floor(batch.camY), oz = (int) Math.floor(batch.camZ);
			int rx = bx0 - ox, ry = by0 - oy, rz = bz0 - oz;
			int sx = bx1 - bx0, sy = by1 - by0, sz = bz1 - bz0;
			boolean memo = rx > -256 && rx < 256 && ry > -256 && ry < 256 && rz > -256 && rz < 256
					&& sx < 16 && sy < 16 && sz < 16;
			long key = 0;
			int slot = 0;
			if (memo) {
				key = ((long) (rx + 256) << 30) | ((long) (ry + 256) << 21) | ((long) (rz + 256) << 12)
						| ((long) sx << 8) | ((long) sy << 4) | sz;
				slot = (int) ((key * 0x9E3779B97F4A7C15L) >>> 54) & (MEMO_SIZE - 1);
				if (memoStamp[slot] == memoGeneration && memoKey[slot] == key) return memoValue[slot];
			}
			boolean v = boxVisible(batch.camX, batch.camY, batch.camZ, bx0, by0, bz0, bx1, by1, bz1)
					|| secondEye && boxVisible(batch.eyeX, batch.eyeY, batch.eyeZ, bx0, by0, bz0, bx1, by1, bz1);
			if (memo) {
				memoKey[slot] = key;
				memoStamp[slot] = memoGeneration;
				memoValue[slot] = v;
			}
			return v;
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
			LevelChunkSection s = section;
			if (s == null) return false;
			try {
				return s.getBlockState(x & 15, y & 15, z & 15).isSolidRender(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, net.minecraft.core.BlockPos.ZERO);
			} catch (RuntimeException e) {
				return false; // section changed under us: treat as see-through
			}
		}

		private LevelChunkSection sectionAt(int sx, int sy, int sz) {
			if (sx != chunkX || sz != chunkZ) {
				chunkX = sx;
				chunkZ = sz;
				try {
					chunk = world.getChunkSource().getChunk(sx, sz, ChunkStatus.FULL, false);
				} catch (RuntimeException e) {
					chunk = null;
				}
			}
			LevelChunk c = chunk;
			if (c == null) return null;
			LevelChunkSection[] sections = c.getSections();
			int index = sy - (c.getMinBuildHeight() >> 4);
			if (index < 0 || index >= sections.length) return null;
			LevelChunkSection s = sections[index];
			return s == null || s.hasOnlyAir() ? null : s;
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
