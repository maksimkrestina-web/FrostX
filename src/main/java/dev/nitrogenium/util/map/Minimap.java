package dev.nitrogenium.util.map;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;

/**
 * Round HUD minimap: one block per pixel over a 128-block circle, north up or turning with the
 * player. Terrain comes from {@link MapPainter}; the frame, arrow, dots and markers are smooth
 * anti-aliased art from {@link MapArt}. The full map is {@link FullMapScreen}.
 * <p>
 * The texture is rebuilt in 4 ticks (32 rows per tick) around the player; between passes the map
 * stays still and the arrow moves off-centre by the distance walked, so the circle never wobbles.
 */
public final class Minimap {
	private static final int SIZE = 128, ROWS_PER_TICK = 32, PAD = 7;
	private static final Identifier ID = Identifier.of(Nitrogenium.MOD_ID, "minimap");
	private static NativeImageBackedTexture texture;
	private static boolean failed;
	private static final MapPainter PAINTER = new MapPainter(SIZE, SIZE);
	private static int row;
	private static int passX, passZ;   // centre of the pass being built
	private static int shownX, shownZ; // centre of the finished image on screen

	// coordinates pill text, rebuilt only when the block position changes
	private static int coordsX = Integer.MIN_VALUE, coordsY, coordsZ, coordsW;
	private static String coordsText = "";

	private Minimap() {
	}

	// ---------------------------------------------------------------- texture (client tick)

	public static void onTick(MinecraftClient client) {
		if (!NitrogeniumConfig.get().minimap || failed || client.world == null || client.player == null) return;
		try {
			if (texture == null) {
				texture = new NativeImageBackedTexture(() -> "nitrogenium minimap", SIZE, SIZE, false);
				client.getTextureManager().registerTexture(ID, texture);
			}
			NativeImage img = texture.getImage();
			if (img == null) return;
			if (row == 0) {
				passX = client.player.getBlockX();
				passZ = client.player.getBlockZ();
			}
			ClientWorld world = client.world;
			boolean nether = world.getRegistryKey() == World.NETHER;
			int playerY = client.player.getBlockY();
			float half = SIZE / 2f, r2 = (half + 1f) * (half + 1f);
			for (int r = 0; r < ROWS_PER_TICK && row < SIZE; r++, row++) {
				int wz = passZ - SIZE / 2 + row;
				for (int col = 0; col < SIZE; col++) {
					float dx = col + 0.5f - half, dz = row + 0.5f - half;
					if (dx * dx + dz * dz > r2) {
						img.setColorArgb(col, row, 0);
						continue;
					}
					img.setColorArgb(col, row, PAINTER.paint(world, passX - SIZE / 2 + col, wz, col, row, nether, playerY));
				}
			}
			if (row >= SIZE) {
				row = 0;
				shownX = passX;
				shownZ = passZ;
			}
			texture.upload();
		} catch (Throwable t) {
			failed = true;
			Nitrogenium.LOGGER.error("[Nitrogenium] Minimap disabled", t);
		}
	}

	// ---------------------------------------------------------------- HUD

	public static void render(DrawContext c, MinecraftClient client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (cfg.waypoints) Waypoints.renderMarkers(c, client);
		if (!cfg.minimap || failed || texture == null || client.player == null) return;
		TextRenderer tr = client.textRenderer;
		int size = cfg.minimapSize;
		int box = size + 2 * PAD;
		int boxH = box + 12;
		int pw = HudLayout.scaled(box);
		int defX = c.getScaledWindowWidth() - pw - 4;
		int below = HudLayout.bottomOfTopPanel(HudLayout.Panel.TELEMETRY, defX, defX + pw);
		int defY = below > 0 ? below + 3 : 4;
		int s = MapArt.density(client, true);
		if (!MapArt.sprites(client, s) || !MapArt.frame(client, size, PAD, s, HudLayout.bg(0xF00A0F16))) return;

		HudLayout.begin(c, HudLayout.Panel.MINIMAP, defX, defY, box, boxH);
		float cx = PAD + size / 2f, cy = PAD + size / 2f;
		float radius = size / 2f;
		float scale = size / (float) SIZE;
		float yaw = client.player.getYaw();
		boolean rotate = cfg.minimapRotate;
		// map rotation: with "rotate", the player's heading points up
		float ang = rotate ? (float) Math.toRadians(-(yaw + 180f)) : 0f;
		float cos = (float) Math.cos(ang), sin = (float) Math.sin(ang);

		MapArt.drawFrame(c, false);
		var m = c.getMatrices();
		m.pushMatrix();
		m.translate(cx, cy);
		if (rotate) m.rotate(ang);
		m.translate(-cx, -cy);
		c.drawTexture(RenderPipelines.GUI_TEXTURED, ID, PAD, PAD, 0f, 0f, size, size, SIZE, SIZE, SIZE, SIZE);
		m.popMatrix();

		double px = client.player.getX(), pz = client.player.getZ();
		double py = client.player.getY();
		double ox = shownX + 0.5, oz = shownZ + 0.5;

		// entities: soft-shadowed dots, faded when far above or below
		double range = SIZE / 2.0 - 3;
		for (Entity e : client.world.getEntities()) {
			if (e == client.player) continue;
			double dx = e.getX() - ox, dz = e.getZ() - oz;
			if (dx * dx + dz * dz > range * range) continue;
			int col;
			if (e instanceof PlayerEntity) col = 0xFFFFFFFF;
			else if (e instanceof HostileEntity) col = 0xFFFF5C7A;
			else if (e instanceof PassiveEntity) col = 0xFF9BE15D;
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
				if (!w.visible || !w.dimension.equals(dim)) continue;
				float dx = (float) ((w.x + 0.5 - ox) * scale), dz = (float) ((w.z + 0.5 - oz) * scale);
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
		compass(c, tr, cx, cy, radius, 0f, -1f, cos, sin, "N", 0xFFE11D48, 0xFFFFFFFF);
		compass(c, tr, cx, cy, radius, 1f, 0f, cos, sin, "E", 0xF0101822, CryoTheme.TEXT_DIM);
		compass(c, tr, cx, cy, radius, 0f, 1f, cos, sin, "S", 0xF0101822, CryoTheme.TEXT_DIM);
		compass(c, tr, cx, cy, radius, -1f, 0f, cos, sin, "W", 0xF0101822, CryoTheme.TEXT_DIM);

		// player arrow, off-centre by the distance walked since the last finished pass
		float ax = (float) ((px - ox) * scale), az = (float) ((pz - oz) * scale);
		float sx = cx + ax * cos - az * sin, sz = cy + ax * sin + az * cos;
		m.pushMatrix();
		m.translate(sx, sz);
		if (!rotate) m.rotate((float) Math.toRadians(yaw + 180f));
		MapArt.sprite(c, MapArt.ARROW, -MapArt.ARROW[1] / 2, -MapArt.ARROW[1] / 2, 0xFFFFFFFF);
		m.popMatrix();

		// coordinates pill
		var p = client.player.getBlockPos();
		if (p.getX() != coordsX || p.getY() != coordsY || p.getZ() != coordsZ) {
			coordsX = p.getX();
			coordsY = p.getY();
			coordsZ = p.getZ();
			coordsText = coordsX + " " + coordsY + " " + coordsZ;
			coordsW = tr.getWidth(coordsText);
		}
		int pillW = coordsW + 12;
		int pillX = (box - pillW) / 2, pillY = box - 2;
		CryoTheme.pill(c, pillX, pillY, pillW, 12, HudLayout.bg(0xE60A0F16));
		c.fill(pillX + 3, pillY, pillX + pillW - 3, pillY + 1, 0x33FFFFFF);
		c.drawText(tr, coordsText, (box - coordsW) / 2, pillY + 2, CryoTheme.TEXT, false);
		HudLayout.end(c);
	}

	private static void compass(DrawContext c, TextRenderer tr, float cx, float cy, float radius, float dx, float dz,
			float cos, float sin, String s, int badge, int text) {
		float r = radius + 0.5f;
		int x = Math.round(cx + (dx * cos - dz * sin) * r), y = Math.round(cy + (dx * sin + dz * cos) * r);
		MapArt.spriteCentered(c, MapArt.BADGE, x, y, badge);
		int w = tr.getWidth(s);
		c.drawText(tr, s, x - w / 2 + (w % 2 == 0 ? 0 : 1), y - 3, text, false);
	}

	/** Leaving the world: the next one starts with a fresh pass. */
	public static void reset() {
		row = 0;
	}
}
