package dev.nitrogenium.util.map;

import dev.nitrogenium.core.detect.EnvironmentDetector;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.Map;

/**
 * Shared terrain cache of the minimap and the full map, one {@link TileStore} per dimension.
 * <p>
 * The world can only be read safely on the client thread, so sampling happens there, but never all
 * at once: {@link #update} walks the loaded chunks in rings around the player and samples only the
 * chunks that are new, marked dirty (a chunk (re)load), or old (around the player every 1.5 s,
 * further out every 15 s), and stops when its time budget is used. Everything already sampled is
 * reused, including chunks that have since unloaded, so the full map keeps the explored area and
 * the minimap no longer repaints 16 000 columns every four ticks. Cleared when leaving the server.
 */
public final class MapTiles {
	private static final long NEAR_REFRESH_MS = 1500, FAR_REFRESH_MS = 15_000;
	private static final Map<String, TileStore> STORES = new HashMap<>();
	private static final MapPainter PAINTER = new MapPainter();
	private static int capacity = -1;

	private MapTiles() {
	}

	/** Chunks kept per dimension (about 2.3 KB each): fewer on phones. */
	private static int capacity() {
		if (capacity < 0) {
			boolean android;
			try {
				android = EnvironmentDetector.get().android();
			} catch (Throwable t) {
				android = false;
			}
			capacity = android ? 2048 : 6144;
		}
		return capacity;
	}

	static TileStore store(String dimension) {
		return STORES.computeIfAbsent(dimension, d -> new TileStore(capacity()));
	}

	/** Store of the dimension the player is in, or null outside a world. */
	static TileStore current(MinecraftClient client) {
		if (client.world == null) return null;
		return store(Waypoints.dimension(client));
	}

	/** A chunk was (re)loaded: its tile is sampled again on the next pass. */
	public static void onChunkLoad(ClientWorld world, int cx, int cz) {
		TileStore s = STORES.get(world.getRegistryKey().getValue().toString());
		if (s != null) s.markDirty(cx, cz);
	}

	/** Leaving the server or world: everything explored belongs to it. */
	public static void clear() {
		STORES.clear();
	}

	/**
	 * Samples what needs sampling within {@code radius} chunks of the player, for at most
	 * {@code budgetNanos}. Client thread.
	 */
	static void update(MinecraftClient client, int radius, long budgetNanos) {
		ClientWorld world = client.world;
		if (world == null || client.player == null) return;
		TileStore store = current(client);
		long start = System.nanoTime();
		long now = System.currentTimeMillis();
		int pcx = client.player.getBlockX() >> 4, pcz = client.player.getBlockZ() >> 4;
		boolean nether = world.getRegistryKey() == World.NETHER;
		int playerY = client.player.getBlockY();
		for (int r = 0; r <= radius; r++) {
			// ring r: the square's border, nearest chunks first
			for (int i = -r; i <= r; i++) {
				for (int side = 0; side < 4; side++) {
					int cx, cz;
					switch (side) {
						case 0 -> { cx = pcx + i; cz = pcz - r; }
						case 1 -> { cx = pcx + i; cz = pcz + r; if (r == 0) continue; }
						case 2 -> { cx = pcx - r; cz = pcz + i; if (i == -r || i == r) continue; }
						default -> { cx = pcx + r; cz = pcz + i; if (i == -r || i == r || r == 0) continue; }
					}
					if (!world.getChunkManager().isChunkLoaded(cx, cz)) continue;
					TileStore.Tile t = store.get(cx, cz);
					if (t != null && !needsSample(t, r, now, nether, playerY)) continue;
					sample(store, world, cx, cz, nether, playerY, now);
					if (System.nanoTime() - start >= budgetNanos) return;
				}
			}
		}
	}

	private static boolean needsSample(TileStore.Tile t, int ring, long now, boolean nether, int playerY) {
		if (t.dirty) return true;
		long age = now - t.sampledAt;
		if (age >= (ring <= 2 ? NEAR_REFRESH_MS : FAR_REFRESH_MS)) return true;
		// the nether view depends on the player's height (it looks below the bedrock roof)
		return nether && ring <= 4 && Math.abs(t.sampledY - playerY) > 6;
	}

	private static void sample(TileStore store, ClientWorld world, int cx, int cz, boolean nether, int playerY, long now) {
		TileStore.Tile t = store.getOrCreate(cx, cz);
		boolean changed = t.version == 0;
		int bx = cx << 4, bz = cz << 4;
		for (int z = 0; z < 16; z++) {
			for (int x = 0; x < 16; x++) {
				int i = z * 16 + x;
				byte flags;
				int h, rgb;
				if (PAINTER.sample(world, bx + x, bz + z, nether, playerY)) {
					flags = (byte) (TileStore.KNOWN | (PAINTER.water ? MapPainter.WATER : 0));
					h = PAINTER.height;
					rgb = PAINTER.rgb;
				} else {
					flags = 0;
					h = MapPainter.NONE;
					rgb = 0;
				}
				if (t.flags[i] != flags || t.height[i] != h || t.rgb[i] != rgb) {
					t.flags[i] = flags;
					t.height[i] = h;
					t.rgb[i] = rgb;
					changed = true;
				}
			}
		}
		t.sampledAt = now;
		t.sampledY = playerY;
		if (changed) store.changed(t);
		else t.dirty = false;
	}
}
