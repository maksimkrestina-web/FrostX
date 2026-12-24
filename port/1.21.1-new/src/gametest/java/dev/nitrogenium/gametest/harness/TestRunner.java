package dev.nitrogenium.gametest.harness;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.gametest.Bench;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;

/**
 * Fabric's client game test API starts with 1.21.4. This is the small part of it the test needs: the
 * test runs on its own thread, hands work to the client thread and waits for ticks and frames.
 */
public final class TestRunner implements ClientModInitializer {
	private static final Object LOCK = new Object();
	private static long ticks, frames;

	@Override
	public void onInitializeClient() {
		if (System.getProperty("fabric.client.gametest") == null) return;
		ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
			Thread t = new Thread(TestRunner::run, "Test thread");
			t.setDaemon(true);
			t.start();
		});
	}

	private static void run() {
		int code = 0;
		try {
			ClientGameTestContext context = new ClientGameTestContext();
			context.waitForTitleScreen();
			new Bench().runTest(context);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] all tests passed");
		} catch (Throwable t) {
			Nitrogenium.LOGGER.error("[Nitrogenium-Test] FAILED", t);
			code = 1;
		}
		try {
			Thread.sleep(500); // let the log reach the file
		} catch (InterruptedException ignored) {
			// exiting anyway
		}
		try {
			for (jdk.jfr.Recording r : jdk.jfr.FlightRecorder.getFlightRecorder().getRecordings()) r.dump(java.nio.file.Path.of("nitrogenium.jfr"));
		} catch (java.io.IOException e) {
			// no profile then
		}
		Runtime.getRuntime().halt(code);
	}

	public static void tick() {
		synchronized (LOCK) {
			ticks++;
			LOCK.notifyAll();
		}
	}

	public static void frame() {
		synchronized (LOCK) {
			frames++;
			LOCK.notifyAll();
		}
	}

	/** Waits until {@code n} more ticks and {@code n} more whole frames have passed. */
	static void await(int n) {
		synchronized (LOCK) {
			// one extra frame: the current one may have started before the caller's change
			long tick = ticks + n, frame = frames + n + 1;
			long deadline = System.nanoTime() + 300_000_000_000L;
			while (ticks < tick || frames < frame) {
				if (System.nanoTime() > deadline) throw new AssertionError("Client stopped ticking while waiting for " + n + " ticks");
				try {
					LOCK.wait(1000);
				} catch (InterruptedException e) {
					throw new IllegalStateException(e);
				}
			}
		}
	}
}
