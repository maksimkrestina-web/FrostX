package dev.nitrogenium.far;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.Faults;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.mesh.Swatch;
import dev.nitrogenium.util.map.Waypoints;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.LevelChunk;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Remembers the world the player has seen: every chunk that is loaded or changed is taken a moment later, on a thread of
 * its own, and kept on the disk. The 3D map is drawn from it.
 */
public final class Far {
	/** From a change until the chunk is taken: light and neighbours need a moment, and changes come in crowds. */
	private static final long DELAY = 2_000L, SOON = 400L, LONGEST = 12_000L, SPREAD = 1_000L, SAVE = 5_000L;
	private static final int WAITING = 6, ERRORS = 40;

	/** One dimension of one world. */
	static final class World {
		final ClientLevel level;
		final String name;
		final int floor;
		final boolean roof;
		volatile Store store;
		volatile Palette palette;

		World(ClientLevel level, String name) {
			this.level = level;
			this.name = name;
			floor = level.getMinY();
			roof = level.dimensionType().hasCeiling();
		}

		boolean ready() {
			return store != null;
		}
	}

	/** Chunks to be taken: when, and when that was first wanted. */
	private static final LinkedHashMap<Long, long[]> DUE = new LinkedHashMap<>();
	/** Chunks that have just come: land nobody knows yet is taken at once, or it would stay a hole when the player flies on. */
	private static final LinkedHashMap<Long, Long> FRESH = new LinkedHashMap<>();
	private static final java.util.ArrayList<Long> DARK = new java.util.ArrayList<>();
	private static ExecutorService thread;
	private static Taker taker;
	private static World world;
	private static final java.util.concurrent.atomic.AtomicInteger WAIT = new java.util.concurrent.atomic.AtomicInteger();
	private static volatile int errors;
	private static long nextSpread, nextSave;
	private static volatile boolean spreading;
	private static volatile long taken, nanos;

	private Far() {
	}

	private static Boolean android;

	public static boolean android() {
		if (android == null) {
			try {
				android = EnvironmentDetector.get().android();
			} catch (Throwable t) {
				return false;
			}
		}
		return android;
	}

	/** What is being remembered now, null outside a world or if it is switched off. */
	static World world() {
		return world;
	}

	public static void chunkLoaded(int x, int z) {
		if (world == null) return;
		due(x, z);
		FRESH.put((long) x << 32 | z & 0xffffffffL, System.currentTimeMillis() + SOON);
		// they had an open side until now
		due(x - 1, z);
		due(x + 1, z);
		due(x, z - 1);
		due(x, z + 1);
	}

	/** Something in a chunk has changed. Client thread. */
	public static void dirty(int x, int z) {
		if (world != null) due(x, z);
	}

	private static void due(int x, int z) {
		long k = (long) x << 32 | z & 0xffffffffL, now = System.currentTimeMillis();
		long[] d = DUE.get(k);
		// while it goes on changing it can wait, but not for ever
		if (d != null && (now - d[1] > LONGEST || d[0] - now > DELAY - 200)) return;
		if (d == null) d = new long[]{0, now};
		else DUE.remove(k);
		d[0] = now + DELAY;
		DUE.put(k, d);
	}

	public static void onTick(Minecraft client) {
		ClientLevel level = client.level;
		if (level == null || client.player == null || !NitrogeniumConfig.get().rememberWorld || errors >= ERRORS) {
			if (world != null) leave();
			return;
		}
		if (world == null || world.level != level) enter(client, level);
		World w = world;
		if (!w.ready()) return;
		FarView.prepare();
		Swatch.work(level, 1_000_000L, Pictures::add);
		long now = System.currentTimeMillis();
		for (var i = FRESH.entrySet().iterator(); i.hasNext() && WAIT.get() < WAITING; ) {
			var e = i.next();
			if (e.getValue() > now) break;
			int x = (int) (e.getKey() >> 32), z = (int) (long) e.getKey();
			LevelChunk c = chunk(level, x, z);
			if (c != null && !level.getLightEngine().lightOnInColumn(SectionPos.getZeroNode(x, z))) continue;
			i.remove();
			if (c != null) take(w, level, c, x, z, true);
		}
		for (var i = DUE.entrySet().iterator(); i.hasNext() && WAIT.get() < WAITING; ) {
			var e = i.next();
			if (e.getValue()[0] > now) break;
			i.remove();
			int x = (int) (e.getKey() >> 32), z = (int) (long) e.getKey();
			LevelChunk c = chunk(level, x, z);
			if (c == null) continue;
			if (!level.getLightEngine().lightOnInColumn(SectionPos.getZeroNode(x, z))) { // its light is still on the way: everything would be black
				DARK.add(e.getKey());
				continue;
			}
			FRESH.remove(e.getKey());
			take(w, level, c, x, z, false);
		}
		for (long k : DARK) due((int) (k >> 32), (int) k);
		DARK.clear();
		if (now >= nextSpread && !spreading) {
			nextSpread = now + SPREAD;
			spreading = true;
			run(() -> {
				try {
					w.store.spread(w.palette, w.palette::known);
				} finally {
					spreading = false;
				}
			});
		}
		if (now >= nextSave) {
			nextSave = now + SAVE;
			run(() -> {
				w.palette.save();
				w.store.save(64);
			});
		}
	}

	/** @param unknown only if nothing is known there yet */
	private static void take(World w, ClientLevel level, LevelChunk c, int x, int z, boolean unknown) {
		LevelChunk[] around = {chunk(level, x, z - 1), chunk(level, x, z + 1), chunk(level, x - 1, z), chunk(level, x + 1, z)};
		boolean[] corners = {chunk(level, x - 1, z - 1) != null, chunk(level, x + 1, z - 1) != null, chunk(level, x - 1, z + 1) != null, chunk(level, x + 1, z + 1) != null};
		WAIT.incrementAndGet();
		run(() -> {
			if (unknown && knows(x, z)) WAIT.decrementAndGet();
			else take(w, c, around, corners, x, z);
		});
	}

	private static LevelChunk chunk(ClientLevel level, int x, int z) {
		return level.getChunkSource().hasChunk(x, z) ? level.getChunk(x, z) : null;
	}

	private static void take(World w, LevelChunk c, LevelChunk[] around, boolean[] corners, int x, int z) {
		long t = System.nanoTime();
		try {
			if (taker == null) taker = new Taker();
			w.store.put(x >> 2, z >> 2, (x & 3) << 4, (z & 3) << 4, taker.take(w.level, c, around, corners, w.palette));
			errors = 0;
		} catch (RuntimeException e) { // it changed under its hands: again
			if (++errors == ERRORS) {
				Nitrogenium.LOGGER.error("[Nitrogenium] The world is no longer remembered", e);
				Faults.report("map3d");
			}
			Minecraft.getInstance().execute(() -> dirty(x, z));
		} finally {
			nanos += System.nanoTime() - t;
			taken++;
			WAIT.decrementAndGet();
		}
	}

	private static void run(Runnable r) {
		if (thread == null) {
			thread = Executors.newSingleThreadExecutor(q -> {
				Thread t = new Thread(q, "Nitrogenium far");
				t.setDaemon(true);
				t.setPriority(Thread.MIN_PRIORITY + 1);
				return t;
			});
		}
		thread.execute(() -> {
			try {
				r.run();
			} catch (Throwable e) {
				if (errors < ERRORS) Nitrogenium.LOGGER.error("[Nitrogenium] The remembered world", e);
				errors = ERRORS;
			}
		});
	}

	private static void enter(Minecraft client, ClientLevel level) {
		if (world != null) leave();
		World w = new World(level, Waypoints.dimension(client));
		Path folder = Waypoints.folder(client).resolve(w.name.replace(':', '.').replace('/', '-'));
		int kept = android() ? 96 : 400;
		world = w;
		// after the one before has been closed: it could be the same
		run(() -> {
			w.palette = new Palette(folder.resolve("blocks.txt"));
			w.store = new Store(folder, kept);
		});
		int cx = client.player.getBlockX() >> 4, cz = client.player.getBlockZ() >> 4, r = client.options.getEffectiveRenderDistance() + 1;
		for (int i = 0; i <= r; i++) for (int z = -i; z <= i; z++) for (int x = -i; x <= i; x++) if (Math.max(Math.abs(x), Math.abs(z)) == i) due(cx + x, cz + z);
	}

	/** The world is left, or something else begins. */
	public static void leave() {
		World w = world;
		world = null;
		DUE.clear();
		FRESH.clear();
		Nodes.forget();
		if (w == null) return;
		run(() -> {
			if (w.store == null) return;
			w.store.spread(w.palette, w.palette::known);
			w.palette.save();
			w.store.close();
		});
	}

	/** The game ends: nothing may be lost. */
	public static void stop() {
		leave();
		if (thread == null) return;
		thread.shutdown();
		try {
			if (!thread.awaitTermination(8, TimeUnit.SECONDS)) Nitrogenium.LOGGER.warn("[Nitrogenium] The remembered world could not be written in time");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** Chunks that will be taken next (tests); -1 if nothing is being remembered. */
	public static int pending() {
		return world == null || !world.ready() ? -1 : DUE.size() + WAIT.get();
	}

	/** Whether a chunk has ever been remembered (tests). */
	public static boolean knows(int x, int z) {
		return world != null && world.ready() && world.store.get(0, x >> 2, z >> 2).height((x & 3) << 4 | 8, (z & 3) << 4 | 8, Integer.MIN_VALUE) != Integer.MIN_VALUE;
	}

	/** Chunks that have been remembered since the game was started. */
	public static long taken() {
		return taken;
	}

	/** For tests and the report. */
	public static String state() {
		World w = world;
		if (w == null || !w.ready()) return "off";
		return String.format(java.util.Locale.ROOT, "%s; %d chunks taken, %.2f ms each; %d blocks", w.store.state(), taken, taken == 0 ? 0 : nanos / 1e6 / taken, w.palette.size());
	}
}
