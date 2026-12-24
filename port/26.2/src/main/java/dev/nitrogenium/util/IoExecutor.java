package dev.nitrogenium.util;

import dev.nitrogenium.Nitrogenium;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * One low-priority daemon thread for the utilities' file work (screenshot copies, folder listings,
 * thumbnail decoding), so none of it runs on the game thread. Tasks run one after another; the
 * thread ends after 30 idle seconds and starts again on the next task. A failing task is logged and
 * does not stop the next one.
 */
public final class IoExecutor {
	private static final ThreadPoolExecutor EXECUTOR = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
			new LinkedBlockingQueue<>(256), r -> {
				Thread t = new Thread(r, "Nitrogenium-IO");
				t.setDaemon(true);
				t.setPriority(Thread.MIN_PRIORITY);
				return t;
			}, new ThreadPoolExecutor.DiscardOldestPolicy());

	static {
		EXECUTOR.allowCoreThreadTimeOut(true);
	}

	private IoExecutor() {
	}

	public static void submit(Runnable task) {
		EXECUTOR.execute(() -> {
			try {
				task.run();
			} catch (Throwable t) {
				Nitrogenium.LOGGER.warn("[Nitrogenium] Background file task failed: {}", t.toString());
			}
		});
	}
}
