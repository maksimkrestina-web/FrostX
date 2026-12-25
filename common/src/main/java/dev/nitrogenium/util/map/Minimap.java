package dev.nitrogenium.util.map;

import com.mojang.blaze3d.platform.NativeImage;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.far.FarDisc;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.util.hud.CompassBar;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.system.MemoryUtil;

/**
 * Round HUD minimap, north up or turning with the player. The ground comes from the shared tiles ({@link MapTiles}) in the
 * blocks' own colours; the frame, arrow, dots and markers are smooth art from {@link MapArt}. The full map is
 * {@link FullMapScreen}.
 * <p>
 * The picture is finer than the blocks: at zoom 1 a block is two pixels wide, at zoom 4 eight, and from there on steps
 * between blocks get a light or a dark edge. It is put together once per tick around the place the player really is, and
 * between ticks moved along by what is left, so the ground glides under the arrow.
 */
public final class Minimap {
	/** Blocks across at zoom 1, pixels of the picture for each of them, pixels across. */
	private static final int BLOCKS = 128, FINE = 2, SIZE = BLOCKS * FINE, PAD = 7;
	/** Chunks around the player the minimap keeps fresh (its 64 blocks plus one). */
	private static final int RADIUS_CHUNKS = 5;
	private static final Identifier ID = Identifier.fromNamespaceAndPath(Nitrogenium.MOD_ID, "minimap");
	private static DynamicTexture texture;
	private static boolean failed;
	/** The ground with a border of one block, and the heights to it. */
	private static final int WIDE = BLOCKS + 3;
	private static final int[] GROUND = new int[WIDE * WIDE], HEIGHT = new int[WIDE * WIDE];
	private static final int[] COLUMN = new int[SIZE], INSIDE = new int[SIZE];
	private static final boolean[] MASK = new boolean[SIZE * SIZE];
	private static double shownX = Double.NaN, shownZ; // middle of the finished picture
	private static int composedRevision = -1;
	private static TileStore composedStore;
	private static int composedZoom;
	private static final double[] AT = new double[3];
	private static final float[] SPOT = new float[2];

	static {
		float half = SIZE / 2f, r2 = (half + 1.5f) * (half + 1.5f);
		for (int row = 0; row < SIZE; row++) {
			for (int col = 0; col < SIZE; col++) {
				float dx = col + 0.5f - half, dz = row + 0.5f - half;
				MASK[row * SIZE + col] = dx * dx + dz * dz <= r2;
			}
		}
	}

	// coordinates text, rebuilt only when the block position changes
	private static int coordsX = Integer.MIN_VALUE, coordsY, coordsZ, coordsW;
	private static String coordsText = "";

	private Minimap() {
	}

	// ---------------------------------------------------------------- texture (client tick)

	public static void onTick(Minecraft client) {
		if (!NitrogeniumConfig.get().minimap || failed || client.level == null || client.player == null) return;
		try {
			if (texture == null) {
				texture = new DynamicTexture(() -> "nitrogenium minimap", SIZE, SIZE, false);
				client.getTextureManager().register(ID, texture);
			}
			NativeImage img = texture.getPixels();
			if (img == null) return;
			MapTiles.update(client, RADIUS_CHUNKS);
			TileStore store = MapTiles.current(client);
			double px = client.player.getX(), pz = client.player.getZ();
			int zoom = NitrogeniumConfig.get().minimapZoom;
			if (store == null || (store == composedStore && zoom == composedZoom && store.revision == composedRevision && px == shownX && pz == shownZ)) return;
			compose(store, img, px, pz, zoom);
			texture.upload();
			shownX = px;
			shownZ = pz;
			composedRevision = store.revision;
			composedStore = store;
			composedZoom = zoom;
		} catch (Throwable t) {
			failed = true;
			Nitrogenium.LOGGER.error("[Nitrogenium] Minimap disabled", t);
			dev.nitrogenium.core.Faults.report("minimap");
		}
	}

	private static void compose(TileStore store, NativeImage img, double px, double pz, int zoom) {
		int fine = FINE * zoom, across = BLOCKS / zoom + 3;
		double x0 = px - BLOCKS / 2.0 / zoom, z0 = pz - BLOCKS / 2.0 / zoom;
		int bx = (int) Math.floor(x0) - 1, bz = (int) Math.floor(z0) - 1;
		store.compose(GROUND, bx, bz, across, across);
		boolean edges = fine >= 4;
		if (edges) store.heights(HEIGHT, bx, bz, across, across);
		for (int col = 0; col < SIZE; col++) {
			double x = (x0 - bx) * fine + col;
			COLUMN[col] = (int) (x / fine);
			INSIDE[col] = (int) x - COLUMN[col] * fine;
		}
		long at = img.getPointer();
		for (int row = 0, i = 0; row < SIZE; row++) {
			double z = (z0 - bz) * fine + row;
			int line = (int) (z / fine), below = (int) z - line * fine;
			for (int col = 0; col < SIZE; col++, i++) {
				int c = 0;
				if (MASK[i]) {
					int k = line * across + COLUMN[col];
					c = GROUND[k];
					if (edges && c != 0) {
						int h = HEIGHT[k], d = 0;
						if (below == 0) d = step(h, HEIGHT[k - across]);
						if (d == 0 && INSIDE[col] == 0) d = step(h, HEIGHT[k - 1]);
						if (d != 0) c = c & 0xFF000000 | MapPainter.scale(c, d > 0 ? 1.13f : 0.84f);
					}
				}
				MemoryUtil.memPutInt(at + i * 4L, c & 0xFF00FF00 | c >> 16 & 255 | (c & 255) << 16);
			}
		}
	}

	/** Up 1, down -1, level (or unknown) 0. */
	private static int step(int h, int next) {
		return h == MapPainter.NONE || next == MapPainter.NONE ? 0 : Integer.compare(h, next);
	}

	// ---------------------------------------------------------------- HUD

	public static void render(GuiGraphics c, Minecraft client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (cfg.waypoints) Waypoints.renderMarkers(c, client);
		if (!cfg.minimap || failed || texture == null || composedStore == null || Double.isNaN(shownX) || client.player == null) return;
		Font tr = client.font;
		int size = cfg.minimapSize;
		int box = size + 2 * PAD;
		int boxH = box + 12;
		int pw = HudLayout.scaled(box);
		int defX = c.guiWidth() - pw - 4;
		int below = HudLayout.bottomOfTopPanel(HudLayout.Panel.TELEMETRY, defX, defX + pw);
		int defY = below > 0 ? below + 3 : 4;
		int s = MapArt.density(client, true);
		if (!MapArt.sprites(client, s) || !MapArt.frame(client, size, PAD, s, HudLayout.bg(0xF00A0F16))) return;

		HudLayout.begin(c, HudLayout.Panel.MINIMAP, defX, defY, box, boxH);
		float cx = PAD + size / 2f, cy = PAD + size / 2f;
		float radius = size / 2f;
		float scale = size / (float) BLOCKS * composedZoom;
		float yaw = client.player.getYRot();
		boolean rotate = cfg.minimapRotate;
		// map rotation: with "rotate", the player's heading points up
		float ang = rotate ? (float) Math.toRadians(-(yaw + 180f)) : 0f;
		float cos = (float) Math.cos(ang), sin = (float) Math.sin(ang);

		// between two ticks the player is on his way: the ground follows, as far as the frame hides its edge
		Vec3 now = client.player.getPosition(client.getDeltaTracker().getGameTimeDeltaPartialTick(true));
		double px = now.x, pz = now.z, py = now.y;
		float gx = Math.clamp((float) (shownX - px) * scale, -1.5f, 1.5f), gz = Math.clamp((float) (shownZ - pz) * scale, -1.5f, 1.5f);

		// the same land as a model, if that is wanted
		Identifier model = null;
		if (cfg.minimap3d && FarDisc.possible()) {
			int points = Math.clamp(Math.round(size * (float) HudLayout.scale() * client.getWindow().getGuiScale()), 96, 512);
			model = FarDisc.draw(now, points, BLOCKS / 2f / composedZoom, rotate ? yaw : 180f);
		} else FarDisc.close();
		boolean solid = model != null;
		if (solid && rotate) {
			ang = (float) Math.toRadians(-(FarDisc.yaw() + 180f));
			cos = (float) Math.cos(ang);
			sin = (float) Math.sin(ang);
		}

		MapArt.drawFrame(c, false);
		var m = c.pose();
		if (solid) c.blit(model, PAD, PAD, PAD + size, PAD + size, 0f, 1f, 1f, 0f);
		else {
			m.pushMatrix();
			m.translate(cx, cy);
			if (rotate) m.rotate(ang);
			m.translate(gx - cx, gz - cy);
			c.blit(RenderPipelines.GUI_TEXTURED, ID, PAD, PAD, 0f, 0f, size, size, SIZE, SIZE, SIZE, SIZE);
			m.popMatrix();
		}

		// the block under the middle of the map
		double ox = shownX - gx / scale, oz = shownZ - gz / scale;

		// entities: soft-shadowed dots, faded when far above or below
		double range = (BLOCKS / 2.0 - 3) / composedZoom;
		for (Entity e : client.level.entitiesForRendering()) {
			if (e == client.player) continue;
			double dx = e.getX() - ox, dz = e.getZ() - oz;
			if (dx * dx + dz * dz > range * range) continue;
			int col;
			if (e instanceof Player) col = 0xFFFFFFFF;
			else if (e instanceof Monster) col = 0xFFFF5C7A;
			else if (e instanceof AgeableMob) col = 0xFF9BE15D;
			else continue;
			float k = Math.abs(e.getY() - py) > 8 ? 0.5f : 1f;
			float sx = (float) dx * scale, sz = (float) dz * scale;
			int ex = Math.round(cx + sx * cos - sz * sin), ez = Math.round(cy + sx * sin + sz * cos);
			if (solid) {
				if (!FarDisc.project(e.getX(), e.getY() + e.getBbHeight() / 2, e.getZ(), SPOT) || SPOT[0] * SPOT[0] + SPOT[1] * SPOT[1] > 0.93f) continue;
				ex = Math.round(cx + SPOT[0] * radius);
				ez = Math.round(cy + SPOT[1] * radius);
			}
			MapArt.spriteCentered(c, MapArt.DOT_SHADOW, ex, ez, CryoTheme.withAlpha(0xFFFFFFFF, k));
			MapArt.spriteCentered(c, MapArt.DOT, ex, ez, CryoTheme.withAlpha(col, k));
		}

		// waypoints: diamonds at their place, or pinned inside the rim when out of range
		if (cfg.waypoints) {
			String dim = Waypoints.dimension(client);
			for (Waypoints.Waypoint w : Waypoints.all()) {
				if (!w.visible || !Waypoints.place(w, dim, AT)) continue;
				float dx = (float) ((AT[0] + 0.5 - ox) * scale), dz = (float) ((AT[2] + 0.5 - oz) * scale);
				float d = (float) Math.sqrt(dx * dx + dz * dz), max = radius - 4;
				if (solid && FarDisc.project(AT[0] + 0.5, AT[1] + 0.5, AT[2] + 0.5, SPOT) && SPOT[0] * SPOT[0] + SPOT[1] * SPOT[1] < 0.85f) {
					// its place in the picture, turned back as below it is turned with the map
					float rx = SPOT[0] * radius, rz = SPOT[1] * radius;
					dx = rx * cos + rz * sin;
					dz = rz * cos - rx * sin;
				} else if (d > max || solid) {
					dx *= max / Math.max(d, 0.01f);
					dz *= max / Math.max(d, 0.01f);
				}
				int wx = Math.round(cx + dx * cos - dz * sin), wz = Math.round(cy + dx * sin + dz * cos);
				MapArt.spriteCentered(c, MapArt.PIN_SHADOW, wx, wz, 0xFFFFFFFF);
				MapArt.spriteCentered(c, MapArt.PIN, wx, wz, w.color | 0xFF000000);
			}
		}

		MapArt.drawFrame(c, true);

		// compass: badges riding on the rim; N in red
		compass(c, tr, cx, cy, radius, 0f, -1f, cos, sin, CompassBar.side(client, 0), 0xFFE11D48, 0xFFFFFFFF);
		compass(c, tr, cx, cy, radius, 1f, 0f, cos, sin, CompassBar.side(client, 2), 0xF0101822, CryoTheme.TEXT_DIM);
		compass(c, tr, cx, cy, radius, 0f, 1f, cos, sin, CompassBar.side(client, 4), 0xF0101822, CryoTheme.TEXT_DIM);
		compass(c, tr, cx, cy, radius, -1f, 0f, cos, sin, CompassBar.side(client, 6), 0xF0101822, CryoTheme.TEXT_DIM);

		// player arrow: in the middle, except at high speed
		float ax = (float) ((px - ox) * scale), az = (float) ((pz - oz) * scale);
		float sx = cx + ax * cos - az * sin, sz = cy + ax * sin + az * cos;
		if (solid && FarDisc.project(px, py + 1, pz, SPOT)) {
			sx = cx + SPOT[0] * radius;
			sz = cy + SPOT[1] * radius;
		}
		m.pushMatrix();
		m.translate(sx, sz);
		if (!rotate) m.rotate((float) Math.toRadians(yaw + 180f));
		MapArt.sprite(c, MapArt.ARROW, -MapArt.ARROW[1] / 2, -MapArt.ARROW[1] / 2, dev.nitrogenium.egg.Eggs.arrow(0xFFFFFFFF));
		m.popMatrix();

		// coordinates under the map
		var p = client.player.blockPosition();
		if (p.getX() != coordsX || p.getY() != coordsY || p.getZ() != coordsZ) {
			coordsX = p.getX();
			coordsY = p.getY();
			coordsZ = p.getZ();
			coordsText = coordsX + " " + coordsY + " " + coordsZ;
			coordsW = tr.width(coordsText);
		}
		int pillW = coordsW + 12;
		int pillX = (box - pillW) / 2, pillY = box - 2;
		CryoTheme.tag(c, pillX, pillY, pillW, 12, HudLayout.bg(0xE60A0F16));
		c.fill(pillX + 3, pillY, pillX + pillW - 3, pillY + 1, 0x33FFFFFF);
		c.drawString(tr, coordsText, (box - coordsW) / 2, pillY + 2, CryoTheme.TEXT, false);
		HudLayout.end(c);
	}

	private static void compass(GuiGraphics c, Font tr, float cx, float cy, float radius, float dx, float dz,
			float cos, float sin, String s, int badge, int text) {
		float r = radius + 0.5f;
		int x = Math.round(cx + (dx * cos - dz * sin) * r), y = Math.round(cy + (dx * sin + dz * cos) * r);
		MapArt.spriteCentered(c, MapArt.BADGE, x, y, badge);
		int w = tr.width(s);
		c.drawString(tr, s, x - w / 2 + (w % 2 == 0 ? 0 : 1), y - 3, text, false);
	}

	/** Leaving the world: the next one is composed from scratch (the tile cache is cleared too). */
	public static void reset() {
		FarDisc.close();
		composedRevision = -1;
		composedStore = null;
		shownX = shownZ = Double.NaN;
	}

	/**
	 * Resource reload (F3+T) or a lost texture: the texture object is created again on the next
	 * tick instead of drawing a destroyed one.
	 */
	public static void dropTexture(Minecraft client) {
		if (texture != null) {
			client.getTextureManager().release(ID);
			texture = null;
		}
		reset();
	}
}
