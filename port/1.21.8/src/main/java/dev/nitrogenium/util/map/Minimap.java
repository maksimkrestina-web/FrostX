package dev.nitrogenium.util.map;

import com.mojang.blaze3d.platform.NativeImage;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.util.hud.CompassBar;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;

/**
 * Round HUD minimap: one block per pixel over a 128-block circle, north up or turning with the
 * player. Terrain comes from the shared tile cache ({@link MapTiles}); the frame, arrow, dots and
 * markers are smooth anti-aliased art from {@link MapArt}. The full map is {@link FullMapScreen}.
 * <p>
 * Each tick the cache samples what is new or old around the player within a small time budget,
 * and the texture is recomposed from cached tiles only when the player moved to another block or a
 * tile changed. Between recompositions the arrow moves off-centre by the distance walked, so the
 * circle never wobbles.
 */
public final class Minimap {
	private static final int SIZE = 128, PAD = 7;
	/** Chunks around the player the minimap keeps fresh (its 64-block radius plus one). */
	private static final int RADIUS_CHUNKS = 5;
	private static final long SAMPLE_BUDGET_NANOS = 1_500_000L;
	private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(Nitrogenium.MOD_ID, "minimap");
	private static DynamicTexture texture;
	private static boolean failed;
	private static final int[] PIXELS = new int[SIZE * SIZE];
	private static final boolean[] MASK = new boolean[SIZE * SIZE];
	private static int shownX, shownZ; // centre of the finished image on screen
	private static int composedRevision = -1;
	private static TileStore composedStore;
	private static int composedZoom;
	private static final double[] AT = new double[3];

	static {
		float half = SIZE / 2f, r2 = (half + 1f) * (half + 1f);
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
			MapTiles.update(client, RADIUS_CHUNKS, SAMPLE_BUDGET_NANOS);
			TileStore store = MapTiles.current(client);
			int px = client.player.getBlockX(), pz = client.player.getBlockZ();
			int zoom = NitrogeniumConfig.get().minimapZoom, region = SIZE / zoom;
			if (store == null || (store == composedStore && zoom == composedZoom && store.revision == composedRevision && px == shownX && pz == shownZ)) return;
			store.compose(PIXELS, px - region / 2, pz - region / 2, region, region);
			for (int row = 0, i = 0; row < SIZE; row++) {
				for (int col = 0; col < SIZE; col++, i++) img.setPixel(col, row, MASK[i] ? PIXELS[row / zoom * region + col / zoom] : 0);
			}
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

	// ---------------------------------------------------------------- HUD

	public static void render(GuiGraphics c, Minecraft client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (cfg.waypoints) Waypoints.renderMarkers(c, client);
		if (!cfg.minimap || failed || texture == null || composedStore == null || client.player == null) return;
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
		float scale = size / (float) SIZE * composedZoom;
		float yaw = client.player.getYRot();
		boolean rotate = cfg.minimapRotate;
		// map rotation: with "rotate", the player's heading points up
		float ang = rotate ? (float) Math.toRadians(-(yaw + 180f)) : 0f;
		float cos = (float) Math.cos(ang), sin = (float) Math.sin(ang);

		MapArt.drawFrame(c, false);
		var m = c.pose();
		m.pushMatrix();
		m.translate(cx, cy);
		if (rotate) m.rotate(ang);
		m.translate(-cx, -cy);
		c.blit(RenderPipelines.GUI_TEXTURED, ID, PAD, PAD, 0f, 0f, size, size, SIZE, SIZE, SIZE, SIZE);
		m.popMatrix();

		double px = client.player.getX(), pz = client.player.getZ();
		double py = client.player.getY();
		double ox = shownX + 0.5, oz = shownZ + 0.5;

		// entities: soft-shadowed dots, faded when far above or below
		double range = (SIZE / 2.0 - 3) / composedZoom;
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
				if (d > max) {
					dx *= max / d;
					dz *= max / d;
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

		// player arrow, off-centre by the distance walked since the last finished pass
		float ax = (float) ((px - ox) * scale), az = (float) ((pz - oz) * scale);
		float sx = cx + ax * cos - az * sin, sz = cy + ax * sin + az * cos;
		m.pushMatrix();
		m.translate(sx, sz);
		if (!rotate) m.rotate((float) Math.toRadians(yaw + 180f));
		MapArt.sprite(c, MapArt.ARROW, -MapArt.ARROW[1] / 2, -MapArt.ARROW[1] / 2, 0xFFFFFFFF);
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
		composedRevision = -1;
		composedStore = null;
		shownX = shownZ = Integer.MIN_VALUE;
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
