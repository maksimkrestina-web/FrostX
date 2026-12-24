package dev.nitrogenium.util.map;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.core.Faults;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.mesh.TopView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The explored map, shared by the minimap and the full map: one {@link TileStore} per dimension.
 * <p>
 * {@link #update} goes through the loaded chunks in rings around the player and hands those that are new, that have
 * (re)loaded or that were looked at a while ago to a thread of its own. There {@link MapPainter} reads the blocks the way
 * the chunk builder does, so the map costs the picture nothing. Finished chunks are taken over at the next update. What has
 * been seen stays, also when its chunk is gone, until the player leaves the server.
 */
public final class MapTiles {
	private static final long NEAR_REFRESH_MS = 1000, MIDDLE_REFRESH_MS = 5000, FAR_REFRESH_MS = 20_000;
	/** Chunks waiting for the thread at once, and errors in a row after which it gives up. */
	private static final int WAITING = 24, ERRORS = 20;
	/** Main thread, per update: time for blocks nobody has seen yet. */
	private static final long LOOK_NANOS = 1_000_000L;

	private static final Map<String, TileStore> STORES = new HashMap<>();
	private static final ConcurrentLinkedQueue<Done> DONE = new ConcurrentLinkedQueue<>();
	private static final MapPainter PAINTER = new MapPainter();
	private static ExecutorService thread;
	private static int waiting, errors, session, views;
	private static int capacity = -1;

	/** A painted chunk on its way back. */
	private record Done(TileStore store, TileStore.Tile tile, int session, int views, boolean whole, int[] height, int[] rgb, byte[] flags, Throwable error) {
	}

	private MapTiles() {
	}

	/** Chunks kept per dimension (about 3.5 KB each): fewer on phones. */
	private static int capacity() {
		if (capacity < 0) {
			boolean android;
			try {
				android = EnvironmentDetector.get().android();
			} catch (Throwable t) {
				android = false;
			}
			capacity = android ? 2048 : 8192;
		}
		return capacity;
	}

	static TileStore store(String dimension) {
		return STORES.computeIfAbsent(dimension, d -> new TileStore(capacity()));
	}

	/** Store of the dimension the player is in, or null outside a world. */
	static TileStore current(Minecraft client) {
		if (client.level == null) return null;
		return store(Waypoints.dimension(client));
	}

	/** A chunk was (re)loaded: its tile is painted again on the next pass. */
	public static void onChunkLoad(ClientLevel world, int cx, int cz) {
		TileStore s = STORES.get(world.dimension().identifier().toString());
		if (s != null) s.markDirty(cx, cz);
	}

	/** Leaving the server or world: everything explored belongs to it. */
	public static void clear() {
		STORES.clear();
		session++;
		TopView.clear();
	}

	/** Takes over what is finished and asks for what is missing within {@code radius} chunks of the player. Client thread. */
	static void update(Minecraft client, int radius) {
		ClientLevel world = client.level;
		if (world == null || client.player == null) return;
		TopView.work(world, LOOK_NANOS);
		TileStore store = current(client);
		if (views != TopView.generation()) { // other textures
			views = TopView.generation();
			store.allDirty();
		}
		for (Done d; (d = DONE.poll()) != null; ) take(d);
		if (errors >= ERRORS) return;
		long now = System.currentTimeMillis();
		int pcx = client.player.getBlockX() >> 4, pcz = client.player.getBlockZ() >> 4;
		int from = world.dimension() == Level.NETHER ? client.player.getBlockY() + 1 : MapPainter.NONE;
		for (int r = 0; r <= radius; r++) {
			// ring r: the square's border, nearest chunks first
			for (int i = -r; i <= r; i++) {
				for (int side = 0; side < 4; side++) {
					if (waiting >= WAITING) return;
					if (r == 0 && side > 0 || side > 1 && (i == -r || i == r)) continue;
					int cx = side == 2 ? pcx - r : side == 3 ? pcx + r : pcx + i;
					int cz = side == 0 ? pcz - r : side == 1 ? pcz + r : pcz + i;
					if (!world.getChunkSource().hasChunk(cx, cz)) continue;
					TileStore.Tile t = store.getOrCreate(cx, cz);
					if (t.waiting || !needs(t, r, now, from)) continue;
					t.waiting = true;
					t.dirty = false;
					t.sampledAt = now;
					t.sampledY = from;
					waiting++;
					ask(world, world.getChunk(cx, cz), store, t, from);
				}
			}
		}
	}

	private static boolean needs(TileStore.Tile t, int ring, long now, int from) {
		if (t.dirty || t.sampledAt == 0) return true;
		if (now - t.sampledAt >= (ring <= 1 ? NEAR_REFRESH_MS : ring <= 5 ? MIDDLE_REFRESH_MS : FAR_REFRESH_MS)) return true;
		// under a roof of bedrock the view depends on the player's height
		return from != MapPainter.NONE && ring <= 5 && Math.abs(t.sampledY - from) > 3;
	}

	private static void ask(ClientLevel world, LevelChunk chunk, TileStore store, TileStore.Tile t, int from) {
		if (thread == null) {
			thread = Executors.newSingleThreadExecutor(r -> {
				Thread h = new Thread(r, "Nitrogenium map");
				h.setDaemon(true);
				h.setPriority(Thread.MIN_PRIORITY + 1);
				return h;
			});
		}
		int session = MapTiles.session, views = MapTiles.views;
		thread.execute(() -> {
			Done d;
			try {
				boolean whole = PAINTER.paint(world, chunk, from);
				d = new Done(store, t, session, views, whole, PAINTER.height.clone(), PAINTER.rgb.clone(), PAINTER.flags.clone(), null);
			} catch (Throwable e) { // the chunk changed under its hands: again
				d = new Done(store, t, session, views, false, null, null, null, e);
			}
			DONE.add(d);
		});
	}

	private static void take(Done d) {
		waiting--;
		TileStore.Tile t = d.tile;
		t.waiting = false;
		if (d.error != null) {
			t.dirty = true;
			if (++errors == ERRORS) {
				Nitrogenium.LOGGER.error("[Nitrogenium] The map stopped", d.error);
				Faults.report("minimap");
			}
			return;
		}
		errors = 0;
		if (d.session != session || d.views != views) {
			t.dirty = true;
			return;
		}
		// blocks nobody has seen yet: shown when their colours are known
		if (!d.whole) {
			t.dirty = true;
			if (t.version != 0) return;
		}
		if (t.version != 0 && java.util.Arrays.equals(t.flags, d.flags) && java.util.Arrays.equals(t.height, d.height) && java.util.Arrays.equals(t.rgb, d.rgb)) return;
		boolean dirty = t.dirty;
		t.height = d.height;
		t.rgb = d.rgb;
		t.flags = d.flags;
		d.store.changed(t);
		t.dirty = dirty;
	}

	/** Whether everything asked for so far is there (tests). */
	static boolean idle() {
		return waiting == 0;
	}
}
