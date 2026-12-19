package dev.nitrogenium.util.map;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import net.minecraft.block.BlockState;
import net.minecraft.block.MapColor;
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
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

/**
 * Round minimap in the Nitrogenium style: north up, one block per pixel over a 128-block circle.
 * Terrain uses the game's map colours with soft relief shading lit from the north-west, water gets
 * deeper blue with depth, unloaded chunks stay dark. Players, hostile and passive mobs are dots,
 * waypoints sit on the rim when they are out of range.
 * <p>
 * The texture is rebuilt in 4 ticks (32 rows per tick) around the player; between passes the map
 * stays still and the arrow moves off-centre by the distance walked, so the circle never wobbles.
 */
public final class Minimap {
	private static final int SIZE = 128, ROWS_PER_TICK = 32;
	private static final Identifier ID = Identifier.of(Nitrogenium.MOD_ID, "minimap");
	private static NativeImageBackedTexture texture;
	private static boolean failed;
	private static final int[] heights = new int[SIZE * SIZE];
	private static int row;
	private static int passX, passZ;   // centre of the pass being built
	private static int shownX, shownZ; // centre of the finished image on screen
	private static final BlockPos.Mutable POS = new BlockPos.Mutable();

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
			float r2 = (SIZE / 2f) * (SIZE / 2f);
			for (int r = 0; r < ROWS_PER_TICK && row < SIZE; r++, row++) {
				int wz = passZ - SIZE / 2 + row;
				for (int col = 0; col < SIZE; col++) {
					float dx = col + 0.5f - SIZE / 2f, dz = row + 0.5f - SIZE / 2f;
					float d2 = dx * dx + dz * dz;
					if (d2 > r2) {
						img.setColorArgb(col, row, 0);
						continue;
					}
					int argb = pixel(world, passX - SIZE / 2 + col, wz, col, row, nether, playerY);
					// soft 1px edge and a gentle darkening towards the rim
					float edge = (float) Math.sqrt(d2) / (SIZE / 2f);
					int a = edge > 0.985f ? (int) (255 * Math.max(0f, (1f - edge) / 0.015f)) : 255;
					float rim = 1f - 0.18f * Math.max(0f, edge - 0.7f) / 0.3f;
					img.setColorArgb(col, row, (a << 24) | scale(argb, rim));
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

	private static int scale(int rgb, float k) {
		int r = Math.min(255, (int) (((rgb >> 16) & 0xFF) * k));
		int g = Math.min(255, (int) (((rgb >> 8) & 0xFF) * k));
		int b = Math.min(255, (int) ((rgb & 0xFF) * k));
		return (r << 16) | (g << 8) | b;
	}

	private static int pixel(ClientWorld world, int wx, int wz, int col, int row, boolean nether, int playerY) {
		int idx = row * SIZE + col;
		if (!world.getChunkManager().isChunkLoaded(wx >> 4, wz >> 4)) {
			heights[idx] = Integer.MIN_VALUE;
			return ((wx >> 2) + (wz >> 2) & 1) == 0 ? 0x151D29 : 0x111823;
		}
		int y;
		if (nether) {
			y = playerY + 1;
			int bottom = playerY - 48;
			while (y > bottom && world.getBlockState(POS.set(wx, y, wz)).isAir()) y--;
		} else {
			y = world.getTopY(Heightmap.Type.WORLD_SURFACE, wx, wz) - 1;
		}
		BlockState state = world.getBlockState(POS.set(wx, y, wz));
		MapColor mc = state.getMapColor(world, POS);
		for (int i = 0; i < 3 && mc == MapColor.CLEAR && y > world.getBottomY(); i++) {
			y--;
			state = world.getBlockState(POS.set(wx, y, wz));
			mc = state.getMapColor(world, POS);
		}
		heights[idx] = y;
		int rgb = mc.color;
		if (!state.getFluidState().isEmpty()) {
			int depth = 0;
			while (depth < 16 && !world.getBlockState(POS.set(wx, y - depth - 1, wz)).getFluidState().isEmpty()) depth++;
			// shallow water shows a hint of the bottom colour, deep water is a deep blue
			float k = Math.min(1f, depth / 10f);
			int deep = 0x1E3A8A, shallow = rgb;
			rgb = CryoTheme.lerpColor(0xFF000000 | shallow, 0xFF000000 | deep, k * 0.75f) & 0xFFFFFF;
			return scale(rgb, 1.08f - depth * 0.012f);
		}
		// relief: lit from the north-west, continuous rather than the map item's three steps
		int north = row > 0 ? heights[idx - SIZE] : y;
		int west = col > 0 ? heights[idx - 1] : y;
		if (north == Integer.MIN_VALUE) north = y;
		if (west == Integer.MIN_VALUE) west = y;
		float slope = (y - north) * 0.07f + (y - west) * 0.05f;
		float k = 0.94f + Math.max(-0.26f, Math.min(0.16f, slope));
		return saturate(scale(rgb, k));
	}

	/** Map colours are muted: a little more saturation so the map reads at a glance. */
	private static int saturate(int rgb) {
		int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
		int l = (r * 54 + g * 183 + b * 19) >> 8;
		r = Math.max(0, Math.min(255, l + (r - l) * 5 / 4));
		g = Math.max(0, Math.min(255, l + (g - l) * 5 / 4));
		b = Math.max(0, Math.min(255, l + (b - l) * 5 / 4));
		return (r << 16) | (g << 8) | b;
	}

	// ---------------------------------------------------------------- HUD

	public static void render(DrawContext c, MinecraftClient client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (cfg.waypoints) Waypoints.renderMarkers(c, client);
		if (!cfg.minimap || failed || texture == null || client.player == null) return;
		TextRenderer tr = client.textRenderer;
		int size = cfg.minimapSize;
		int pad = 6;
		int box = size + 2 * pad;
		int boxH = box + 13;
		int pw = HudLayout.scaled(box);
		int defX = c.getScaledWindowWidth() - pw - 4;
		int below = HudLayout.bottomOfTopPanel(HudLayout.Panel.TELEMETRY, defX, defX + pw);
		int defY = below > 0 ? below + 3 : 4;
		HudLayout.begin(c, HudLayout.Panel.MINIMAP, defX, defY, box, boxH);
		float cx = pad + size / 2f, cy = pad + size / 2f;
		float radius = size / 2f;

		// glow and dark disc behind the map
		ring(c, cx, cy, radius + 3, 3, CryoTheme.alpha(CryoTheme.CYAN, (int) (0x30 * Math.min(1.0, NitrogeniumConfig.get().hudOpacity / 0.7))));
		disc(c, cx, cy, radius + 1, HudLayout.bg(0xE00B1017));
		c.drawTexture(RenderPipelines.GUI_TEXTURED, ID, pad, pad, 0f, 0f, size, size, SIZE, SIZE, SIZE, SIZE);
		ring(c, cx, cy, radius + 1, 1.5f, CryoTheme.BORDER_HI);

		float scale = size / (float) SIZE;
		double px = client.player.getX(), pz = client.player.getZ();
		// player offset from the image centre since the last finished pass
		float ax = cx + (float) ((px - (shownX + 0.5)) * scale);
		float az = cy + (float) ((pz - (shownZ + 0.5)) * scale);

		// entities
		double range = (SIZE / 2.0) - 2;
		for (Entity e : client.world.getEntities()) {
			if (e == client.player) continue;
			double dx = e.getX() - (shownX + 0.5), dz = e.getZ() - (shownZ + 0.5);
			if (dx * dx + dz * dz > range * range) continue;
			int col;
			if (e instanceof PlayerEntity) col = 0xFFFFFFFF;
			else if (e instanceof HostileEntity) col = CryoTheme.ROSE;
			else if (e instanceof PassiveEntity) col = CryoTheme.LIME;
			else continue;
			int ex = Math.round(cx + (float) dx * scale), ez = Math.round(cy + (float) dz * scale);
			c.fill(ex - 1, ez - 1, ex + 2, ez + 2, 0xC0000000);
			c.fill(ex, ez, ex + 1, ez + 1, col);
		}

		// waypoints: inside the circle at their place, otherwise pinned to the rim
		if (cfg.waypoints) {
			String dim = Waypoints.dimension(client);
			for (Waypoints.Waypoint w : Waypoints.all()) {
				if (!w.visible || !w.dimension.equals(dim)) continue;
				double dx = (w.x + 0.5 - (shownX + 0.5)) * scale, dz = (w.z + 0.5 - (shownZ + 0.5)) * scale;
				double d = Math.sqrt(dx * dx + dz * dz), max = radius - 3;
				if (d > max) {
					dx *= max / d;
					dz *= max / d;
				}
				int wx = Math.round(cx + (float) dx), wz = Math.round(cy + (float) dz);
				CryoTheme.rounded(c, wx - 3, wz - 3, 6, 6, 0xE0000000);
				CryoTheme.rounded(c, wx - 2, wz - 2, 4, 4, w.color);
			}
		}

		// compass letters on the rim
		compass(c, tr, cx, cy - radius - 1, "N", CryoTheme.ROSE);
		compass(c, tr, cx + radius + 1, cy, "E", CryoTheme.TEXT_DIM);
		compass(c, tr, cx, cy + radius + 1, "S", CryoTheme.TEXT_DIM);
		compass(c, tr, cx - radius - 1, cy, "W", CryoTheme.TEXT_DIM);

		// player arrow
		var m = c.getMatrices();
		m.pushMatrix();
		m.translate(ax, az);
		m.rotate((float) Math.toRadians(client.player.getYaw() + 180f));
		arrow(c, 0xF0000000, 1);
		arrow(c, CryoTheme.ICE, 0);
		c.fill(0, -1, 1, 0, 0xFFFFFFFF);
		m.popMatrix();

		// coordinates pill
		var p = client.player.getBlockPos();
		String coords = p.getX() + "  " + p.getY() + "  " + p.getZ();
		int tw = tr.getWidth(coords);
		int pillW = tw + 10;
		CryoTheme.glass(c, (box - pillW) / 2, box - 1, pillW, 13, HudLayout.bg(0xD00B1017), HudLayout.border(CryoTheme.BORDER));
		c.drawText(tr, coords, (box - tw) / 2, box + 2, CryoTheme.TEXT, false);
		HudLayout.end(c);
	}

	/** Arrowhead pointing up (towards -y before rotation); {@code grow} widens it for the outline. */
	private static void arrow(DrawContext c, int color, int grow) {
		int[][] spans = {{-5, 0, 1}, {-4, -1, 2}, {-3, -1, 2}, {-2, -2, 3}, {-1, -2, 3}, {0, -3, 4}, {1, -3, 4}, {2, -3, -1}, {2, 2, 4}, {3, -4, -2}, {3, 3, 5}};
		for (int[] s : spans) {
			c.fill(s[1] - grow, s[0] - grow, s[2] + grow, s[0] + 1 + grow, color);
		}
	}

	private static void compass(DrawContext c, TextRenderer tr, float x, float y, String s, int color) {
		int w = tr.getWidth(s);
		int bx = Math.round(x) - 5, by = Math.round(y) - 5;
		CryoTheme.rounded(c, bx, by, 10, 10, 0xE00B1017);
		CryoTheme.outline(c, bx, by, 10, 10, CryoTheme.alpha(color, 0xA0));
		c.drawText(tr, s, Math.round(x) - w / 2 + (w % 2 == 0 ? 0 : 1), by + 1, color, false);
	}

	/** Filled circle from horizontal spans. */
	private static void disc(DrawContext c, float cx, float cy, float r, int color) {
		int top = (int) Math.floor(cy - r), bottom = (int) Math.ceil(cy + r);
		for (int y = top; y < bottom; y++) {
			float dy = y + 0.5f - cy;
			float hw = (float) Math.sqrt(Math.max(0f, r * r - dy * dy));
			if (hw <= 0f) continue;
			c.fill(Math.round(cx - hw), y, Math.round(cx + hw), y + 1, color);
		}
	}

	/** Ring of the given thickness from horizontal spans (outer disc minus inner disc, per row). */
	private static void ring(DrawContext c, float cx, float cy, float r, float thickness, int color) {
		float ri = r - thickness;
		int top = (int) Math.floor(cy - r), bottom = (int) Math.ceil(cy + r);
		for (int y = top; y < bottom; y++) {
			float dy = y + 0.5f - cy;
			float ho = (float) Math.sqrt(Math.max(0f, r * r - dy * dy));
			if (ho <= 0f) continue;
			float hi = ri > Math.abs(dy) ? (float) Math.sqrt(ri * ri - dy * dy) : 0f;
			int xo0 = Math.round(cx - ho), xo1 = Math.round(cx + ho);
			int xi0 = Math.round(cx - hi), xi1 = Math.round(cx + hi);
			if (hi <= 0f) {
				c.fill(xo0, y, xo1, y + 1, color);
			} else {
				c.fill(xo0, y, Math.max(xo0 + 1, xi0), y + 1, color);
				c.fill(Math.min(xo1 - 1, xi1), y, xo1, y + 1, color);
			}
		}
	}
}
