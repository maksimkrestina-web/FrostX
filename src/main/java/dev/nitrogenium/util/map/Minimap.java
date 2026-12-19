package dev.nitrogenium.util.map;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import net.minecraft.block.BlockState;
import net.minecraft.block.MapColor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

/**
 * Top-down minimap, north up, one block per pixel over 128×128 blocks around the player. Colours
 * are the game's own map colours with map-style height shading. 16 rows are recomputed per client
 * tick (the whole map twice a second), so the cost stays flat; in the Nether the roof is skipped and
 * the map shows the level the player is on.
 */
public final class Minimap {
	private static final int SIZE = 128, ROWS_PER_TICK = 16, MARGIN = 6;
	private static final Identifier ID = Identifier.of(Nitrogenium.MOD_ID, "minimap");
	private static NativeImageBackedTexture texture;
	private static boolean failed;
	private static final int[] heights = new int[SIZE * SIZE];
	private static int row;
	private static int centerX, centerZ;
	private static final BlockPos.Mutable POS = new BlockPos.Mutable();

	private Minimap() {
	}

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
				// the map recentres once per full pass, so a pass is always consistent
				centerX = client.player.getBlockX();
				centerZ = client.player.getBlockZ();
			}
			ClientWorld world = client.world;
			boolean nether = world.getRegistryKey() == World.NETHER;
			int playerY = client.player.getBlockY();
			for (int r = 0; r < ROWS_PER_TICK && row < SIZE; r++, row++) {
				int wz = centerZ - SIZE / 2 + row;
				for (int col = 0; col < SIZE; col++) {
					int wx = centerX - SIZE / 2 + col;
					img.setColorArgb(col, row, pixel(world, wx, wz, col, row, nether, playerY));
				}
			}
			if (row >= SIZE) row = 0;
			texture.upload();
		} catch (Throwable t) {
			failed = true;
			Nitrogenium.LOGGER.error("[Nitrogenium] Minimap disabled", t);
		}
	}

	private static int pixel(ClientWorld world, int wx, int wz, int col, int row, boolean nether, int playerY) {
		if (!world.getChunkManager().isChunkLoaded(wx >> 4, wz >> 4)) {
			heights[row * SIZE + col] = Integer.MIN_VALUE;
			return 0xFF101418;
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
		// glass, air and other "clear" tops: look one block lower
		if (mc == MapColor.CLEAR && y > world.getBottomY()) {
			y--;
			state = world.getBlockState(POS.set(wx, y, wz));
			mc = state.getMapColor(world, POS);
		}
		heights[row * SIZE + col] = y;
		int rgb = mc.color;
		double shade;
		if (!state.getFluidState().isEmpty()) {
			// water: darker the deeper it is
			int depth = 0;
			while (depth < 12 && !world.getBlockState(POS.set(wx, y - depth - 1, wz)).getFluidState().isEmpty()) depth++;
			shade = 1.0 - depth * 0.035;
		} else {
			int north = row > 0 ? heights[(row - 1) * SIZE + col] : y;
			if (north == Integer.MIN_VALUE) north = y;
			shade = y > north ? 1.0 : y < north ? 0.72 : 0.86;
		}
		int r = (int) (((rgb >> 16) & 0xFF) * shade), g = (int) (((rgb >> 8) & 0xFF) * shade), b = (int) ((rgb & 0xFF) * shade);
		return 0xFF000000 | (r << 16) | (g << 8) | b;
	}

	public static void render(DrawContext c, MinecraftClient client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (cfg.waypoints) Waypoints.renderMarkers(c, client);
		if (!cfg.minimap || failed || texture == null) return;
		int size = cfg.minimapSize;
		int frame = size + 4;
		int pw = HudLayout.scaled(frame);
		int defX = c.getScaledWindowWidth() - pw - 4;
		int below = HudLayout.bottomOfTopPanel(HudLayout.Panel.TELEMETRY, defX, defX + pw);
		int defY = below > 0 ? below + 3 : 4;
		HudLayout.begin(c, HudLayout.Panel.MINIMAP, defX, defY, frame, frame + 11);
		CryoTheme.glass(c, 0, 0, frame, frame + 11, HudLayout.bg(0xB00B1017), HudLayout.border(CryoTheme.BORDER));
		// the texture is centred on the pass centre: show the window around where the player is now
		// (a margin of MARGIN pixels covers the movement between two passes)
		float scale = size / (float) (SIZE - 2 * MARGIN);
		float u = (float) Math.max(0, Math.min(2 * MARGIN, MARGIN + client.player.getX() - (centerX + 0.5)));
		float v = (float) Math.max(0, Math.min(2 * MARGIN, MARGIN + client.player.getZ() - (centerZ + 0.5)));
		c.drawTexture(RenderPipelines.GUI_TEXTURED, ID, 2, 2, u, v, size, size, SIZE - 2 * MARGIN, SIZE - 2 * MARGIN, SIZE, SIZE);
		int cx = 2 + size / 2, cy = 2 + size / 2;
		// waypoints
		if (cfg.waypoints) {
			String dim = Waypoints.dimension(client);
			for (Waypoints.Waypoint w : Waypoints.all()) {
				if (!w.visible || !w.dimension.equals(dim)) continue;
				double dx = (w.x + 0.5 - client.player.getX()) * scale, dz = (w.z + 0.5 - client.player.getZ()) * scale;
				int half = size / 2 - 2;
				dx = Math.max(-half, Math.min(half, dx));
				dz = Math.max(-half, Math.min(half, dz));
				int wx = cx + (int) Math.round(dx), wy = cy + (int) Math.round(dz);
				c.fill(wx - 2, wy - 2, wx + 2, wy + 2, 0xFF000000);
				c.fill(wx - 1, wy - 1, wx + 1, wy + 1, w.color);
			}
		}
		// player arrow, turned with the view
		var m = c.getMatrices();
		m.pushMatrix();
		m.translate(cx, cy);
		m.rotate((float) Math.toRadians(client.player.getYaw() + 180f));
		c.fill(-1, -4, 1, 3, 0xFFFFFFFF);
		c.fill(-2, -2, 2, 0, 0xFFFFFFFF);
		c.fill(-3, 0, 3, 1, 0xFFFFFFFF);
		c.fill(0, -4, 1, -3, 0xFFFF4444);
		m.popMatrix();
		c.drawText(client.textRenderer, "N", cx - 2, 3, 0xFFFF6B6B, true);
		var p = client.player.getBlockPos();
		String coords = p.getX() + " " + p.getY() + " " + p.getZ();
		int tw = client.textRenderer.getWidth(coords);
		c.drawText(client.textRenderer, coords, (frame - tw) / 2, frame + 1, 0xFFE0F2FE, true);
		HudLayout.end(c);
	}
}
