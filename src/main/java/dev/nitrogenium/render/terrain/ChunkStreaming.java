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
 */
public final class ChunkStreaming {
	/** Camera position and look direction, published by the render thread for the build workers. */
	private static volatile double camX, camY, camZ;
	private static volatile float lookX, lookY, lookZ = 1f;
	private static volatile boolean lookValid;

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
		camX = camera.getCameraPos().x;
		camY = camera.getCameraPos().y;
		camZ = camera.getCameraPos().z;
		lookValid = true;
	}

	/** Upload budget for this frame in nanoseconds; tighter while the governor is degrading quality. */
	public static long uploadBudgetNanos() {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		double ms = cfg.chunkUploadBudgetMs;
		int level = PerformanceGovernor.get().level();
		if (level > 0) ms = Math.max(0.5, ms * (1.0 - 0.12 * level));
		return (long) (ms * 1_000_000.0);
	}

	private static long frameStart;
	private static long frameBudget;
	private static int uploadsThisFrame;
	private static boolean budgetSized;
	private static boolean enabled;

	/** Called at the start of vanilla {@code ChunkBuilder#upload()} (render thread). */
	public static void beginFrame() {
		lastUploadsThisFrame = uploadsThisFrame;
		// Only spread uploads while actually playing. On loading screens and menus the game waits
		// for terrain, so everything is uploaded at once there (otherwise slow devices load longer).
		MinecraftClient client = MinecraftClient.getInstance();
		enabled = NitrogeniumConfig.get().budgetedChunkUploads && client.world != null && client.currentScreen == null;
		frameStart = System.nanoTime();
		frameBudget = uploadBudgetNanos();
		uploadsThisFrame = 0;
		budgetSized = false;
	}

	/**
	 * Decides whether one more queued upload may run this frame. At least two run every frame so
	 * the queue always drains, and a large backlog raises the budget so loading never stalls.
	 */
	public static boolean mayUploadMore(Queue<?> queue) {
		if (!enabled) return true;
		if (!budgetSized) {
			budgetSized = true;
			int backlog = queue.size();
			if (backlog > 256) frameBudget *= 3;
			else if (backlog > 96) frameBudget *= 2;
		}
		boolean allowed = uploadsThisFrame < 2 || System.nanoTime() - frameStart < frameBudget;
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
		if (!lookValid || distSq < 1.0) return distSq;
		double inv = 1.0 / Math.sqrt(distSq);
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
