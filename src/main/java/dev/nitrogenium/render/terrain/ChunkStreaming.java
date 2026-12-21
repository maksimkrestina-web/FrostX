package dev.nitrogenium.render.terrain;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.governor.PerformanceGovernor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import org.joml.Vector3fc;

import java.util.Queue;

/**
 * Zero-stutter chunk streaming on top of the vanilla section pipeline.
 * <ul>
 * <li>Time-budgeted GPU uploads: vanilla uploads every finished chunk mesh in the same frame,
 * which is what causes the hitch when many chunks arrive at once. Nitrogenium uploads until the per
 * frame budget is used, and the rest waits for the next frame.</li>
 * <li>Camera-priority rebuilds: chunk meshes in front of the camera are built before the ones
 * behind it.</li>
 * </ul>
 * The budget follows the backlog smoothly (no step from one frame to the next when the queue
 * crosses a threshold), shrinks for a frame after a long one (so a spike is not followed by a heavy
 * upload frame), and an upload only starts when the estimated cost of an average upload still fits
 * (a big mesh no longer runs right at the end of the budget). While flying fast, sections near the
 * point the camera will reach in a moment are built first.
 */
public final class ChunkStreaming {
	/** Camera position and look direction, published by the render thread for the build workers. */
	private static volatile double camX, camY, camZ;
	private static volatile float lookX, lookY, lookZ = 1f;
	private static volatile boolean lookValid;
	/** Where the camera will be in {@link #LOOKAHEAD_S} at its current speed (blocks); valid while moving fast. */
	private static volatile double aheadX, aheadY, aheadZ;
	private static volatile boolean aheadValid;
	/** Lookahead time and its longest distance; below {@link #FAST_SPEED} blocks/s there is no lookahead. */
	private static final double LOOKAHEAD_S = 0.75, LOOKAHEAD_MAX = 64.0, FAST_SPEED = 12.0;
	// render thread: smoothed camera velocity
	private static double lastCamX, lastCamY, lastCamZ;
	private static long lastCamNanos;
	private static double velX, velY, velZ;

	/**
	 * Uploads of sections the player just changed that are still queued. While any is pending the
	 * frame's upload budget is raised, so the queue reaches it within a few frames instead of after
	 * the whole streaming backlog. Incremented by build workers, decremented when the upload runs.
	 */
	private static final java.util.concurrent.atomic.AtomicInteger URGENT_QUEUED = new java.util.concurrent.atomic.AtomicInteger();
	/** Budget while an urgent upload is queued: at least this many ms, or 4x the normal budget. */
	private static final double URGENT_MIN_MS = 8.0;

	private static final class UrgentUpload implements Runnable {
		private final Runnable upload;

		UrgentUpload(Runnable upload) {
			this.upload = upload;
		}

		@Override
		public void run() {
			try {
				upload.run();
			} finally {
				URGENT_QUEUED.decrementAndGet();
			}
		}
	}

	/** Build worker: wraps the upload of a section the player changed. */
	public static Runnable urgent(Runnable upload) {
		URGENT_QUEUED.incrementAndGet();
		return new UrgentUpload(upload);
	}

	private static volatile int lastUploadsThisFrame;
	private static volatile int lastDeferred;

	private ChunkStreaming() {
	}

	/** Render thread, once per frame. */
	public static void updateCamera(MinecraftClient client) {
		if (client.gameRenderer == null) return;
		Camera camera = client.gameRenderer.getCamera();
		if (camera == null || !camera.isReady()) {
			lookValid = false;
			return;
		}
		Vector3fc f = camera.getHorizontalPlane();
		lookX = f.x();
		lookY = f.y();
		lookZ = f.z();
		double x = camera.getCameraPos().x, y = camera.getCameraPos().y, z = camera.getCameraPos().z;
		camX = x;
		camY = y;
		camZ = z;
		lookValid = true;
		updateVelocity(x, y, z, System.nanoTime());
	}

	/** Smoothed velocity (about 0.2 s), and from it the lookahead point. Teleports reset it. */
	static void updateVelocity(double x, double y, double z, long now) {
		double dt = lastCamNanos == 0 ? 0 : (now - lastCamNanos) / 1e9;
		double dx = x - lastCamX, dy = y - lastCamY, dz = z - lastCamZ;
		lastCamX = x;
		lastCamY = y;
		lastCamZ = z;
		lastCamNanos = now;
		if (dt <= 1e-4 || dt > 0.5 || dx * dx + dy * dy + dz * dz > 64 * 64) {
			velX = velY = velZ = 0;
			aheadValid = false;
			return;
		}
		double k = Math.min(1.0, dt / 0.2);
		velX += (dx / dt - velX) * k;
		velY += (dy / dt - velY) * k;
		velZ += (dz / dt - velZ) * k;
		double speed = Math.sqrt(velX * velX + velY * velY + velZ * velZ);
		if (speed < FAST_SPEED) {
			aheadValid = false;
			return;
		}
		double reach = Math.min(LOOKAHEAD_MAX, speed * LOOKAHEAD_S) / speed;
		aheadX = x + velX * reach;
		aheadY = y + velY * reach;
		aheadZ = z + velZ * reach;
		aheadValid = true;
	}

	/** Upload budget for this frame in nanoseconds; tighter while the governor is degrading quality. */
	public static long uploadBudgetNanos() {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		double ms = cfg.chunkUploadBudgetMs;
		// only CPU trouble shrinks the upload budget; a GPU-bound frame does not get faster from it
		int level = PerformanceGovernor.get().cpuLevel();
		if (level > 0) ms = Math.max(0.5, ms * (1.0 - 0.15 * level));
		return (long) (ms * 1_000_000.0);
	}

	private static long frameStart;
	private static long frameBudget;
	private static int uploadsThisFrame;
	private static boolean budgetSized;
	private static boolean enabled;
	/** Budget of the previous frame, the start point of this frame's (smoothing, ns). */
	private static double smoothedBudget = -1;
	/** Average time between frames and of one upload (ns, exponential averages). */
	private static double avgFrameNanos = 16_666_667, avgUploadNanos = 150_000;
	private static long lastFrameStart, lastPoll;
	private static boolean longFrame;

	/** Called at the start of vanilla {@code ChunkBuilder#upload()} (render thread). */
	public static void beginFrame() {
		lastUploadsThisFrame = uploadsThisFrame;
		// Only spread uploads while actually playing. On loading screens and menus the game waits
		// for terrain, so everything is uploaded at once there (otherwise slow devices load longer).
		MinecraftClient client = MinecraftClient.getInstance();
		enabled = NitrogeniumConfig.get().budgetedChunkUploads && client.world != null && client.currentScreen == null;
		long now = System.nanoTime();
		long interval = lastFrameStart == 0 ? 0 : now - lastFrameStart;
		lastFrameStart = now;
		// a frame clearly longer than usual (GC, a hitch): this one uploads less so the next frames recover
		longFrame = interval > 0 && interval < 1_000_000_000L && interval > avgFrameNanos * 1.6;
		if (interval > 0 && interval < 250_000_000L) avgFrameNanos += (interval - avgFrameNanos) * 0.05;
		frameStart = now;
		lastPoll = 0;
		frameBudget = uploadBudgetNanos();
		uploadsThisFrame = 0;
		budgetSized = false;
	}

	/** Backlog factor: 1 for an empty queue, rising smoothly to 3 at 320 queued uploads. */
	static double backlogFactor(int backlog) {
		return 1.0 + Math.min(2.0, backlog / 160.0);
	}

	/**
	 * Decides whether one more queued upload may run this frame. At least two run every frame so
	 * the queue always drains, and a large backlog raises the budget so loading never stalls.
	 */
	public static boolean mayUploadMore(Queue<?> queue) {
		if (!enabled) return true;
		long now = System.nanoTime();
		// the time since the last poll is the previous upload's cost
		if (lastPoll != 0 && uploadsThisFrame > 0) {
			long cost = now - lastPoll;
			if (cost > 0 && cost < 50_000_000L) avgUploadNanos += (cost - avgUploadNanos) * 0.1;
		}
		lastPoll = now;
		if (!budgetSized) {
			budgetSized = true;
			int backlog = queue.size();
			double target = frameBudget * backlogFactor(backlog);
			// half the way up, a quarter down per frame: a growing queue is met quickly, a draining one
			// does not make the budget fall off a cliff (values chosen on a model of streaming bursts)
			if (smoothedBudget < 0) smoothedBudget = target;
			else smoothedBudget += (target - smoothedBudget) * (target > smoothedBudget ? 0.5 : 0.25);
			double budget = smoothedBudget;
			if (longFrame) budget *= 0.75;
			if (URGENT_QUEUED.get() > 0) {
				// a queue emptied without running (world change, builder stopped) cannot leave the count stuck
				if (backlog == 0) URGENT_QUEUED.set(0);
				else budget = Math.max(budget * 4, URGENT_MIN_MS * 1_000_000.0);
			}
			frameBudget = (long) budget;
		}
		// start another upload only if an average one still fits in what is left
		boolean allowed = uploadsThisFrame < 2 || now - frameStart + (long) (avgUploadNanos * 0.5) < frameBudget;
		if (allowed) {
			uploadsThisFrame++;
		} else {
			lastDeferred = queue.size();
		}
		return allowed;
	}

	/**
	 * Rebuild priority score: squared distance, divided down for sections in front of the camera,
	 * so the view direction fills in first. Smaller = sooner.
	 */
	public static double priorityScore(int originX, int originY, int originZ, double camPosX, double camPosY, double camPosZ) {
		double dx = originX + 8 - camPosX;
		double dy = originY + 8 - camPosY;
		double dz = originZ + 8 - camPosZ;
		double distSq = dx * dx + dy * dy + dz * dz;
		if (aheadValid) {
			// flying fast: the area the camera reaches next counts as near as where it is now
			double ax = originX + 8 - aheadX, ay = originY + 8 - aheadY, az = originZ + 8 - aheadZ;
			distSq = Math.min(distSq, ax * ax + ay * ay + az * az);
		}
		if (!lookValid || distSq < 1.0) return distSq;
		double inv = 1.0 / Math.sqrt(dx * dx + dy * dy + dz * dz + 1e-9);
		double dot = (dx * lookX + dy * lookY + dz * lookZ) * inv;
		return distSq / (1.0 + Math.max(0.0, dot) * 3.0);
	}

	public static int lastUploadsThisFrame() {
		return lastUploadsThisFrame;
	}

	public static int lastDeferred() {
		return lastDeferred;
	}
}
