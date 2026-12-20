package dev.nitrogenium.util.map;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoScreen;
import dev.nitrogenium.gui.cryo.CryoTheme;
import net.minecraft.client.gl.RenderPipelines;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.world.World;

/**
 * Full-screen map of everything loaded around the player. Drag to pan (finger or mouse), pinch-free
 * zoom with the +/− buttons or the wheel, "centre" jumps back to the player, a double tap puts a
 * waypoint on that block. The terrain is painted a few rows per frame within a small time budget,
 * so opening the map never freezes the game, and repainted continuously while it stays open.
 */
public final class FullMapScreen extends CryoScreen {
	private static final Identifier ID = Identifier.of(Nitrogenium.MOD_ID, "fullmap");
	private static final float[] ZOOMS = {0.5f, 1f, 1.5f, 2f, 3f, 4f, 6f, 8f};
	private static final long BUDGET_NS = 4_000_000L;
	private static int zoomIndex = 3; // remembered between openings

	private NativeImageBackedTexture texture;
	private MapPainter painter;
	private int n;                    // texture side in blocks
	private int originX, originZ;     // world block at texture pixel (0, 0)
	private int row;
	private boolean firstPassDone, failed;
	private double camX, camZ;        // world position at the centre of the view
	private boolean dragged;
	private double hoverX = Double.NaN, hoverZ;

	public FullMapScreen(Screen parent) {
		super(Text.translatable("nitrogenium.map.title"), parent);
	}

	private int top() {
		return HEADER + 2;
	}

	private float zoom() {
		return ZOOMS[zoomIndex];
	}

	@Override
	protected void init() {
		if (client.player == null || client.world == null) {
			close();
			return;
		}
		if (texture == null) {
			int view = client.options.getClampedViewDistance();
			n = Math.min(1024, (view + 1) * 32);
			originX = client.player.getBlockX() - n / 2;
			originZ = client.player.getBlockZ() - n / 2;
			camX = client.player.getX();
			camZ = client.player.getZ();
			try {
				texture = new NativeImageBackedTexture(() -> "nitrogenium full map", n, n, false);
				NativeImage img = texture.getImage();
				if (img != null) img.fillRect(0, 0, n, n, 0);
				client.getTextureManager().registerTexture(ID, texture);
				painter = new MapPainter(n, n);
			} catch (Throwable t) {
				failed = true;
				Nitrogenium.LOGGER.warn("[Nitrogenium] Full map unavailable", t);
			}
		}
		int bw = 22, y = 1;
		int x = width - 4;
		x -= 70;
		addDrawableChild(new CryoButton(x, y, 70, 20, Text.translatable("nitrogenium.waypoint.title"),
				b -> client.setScreen(new WaypointScreen(this))));
		x -= 58;
		addDrawableChild(new CryoButton(x, y, 56, 20, Text.translatable("nitrogenium.map.center"), b -> center()).primary());
		x -= bw + 2;
		addDrawableChild(new CryoButton(x, y, bw, 20, Text.literal("+"), b -> zoomBy(1, width / 2.0, (top() + height) / 2.0)));
		x -= bw + 2;
		addDrawableChild(new CryoButton(x, y, bw, 20, Text.literal("\u2212"), b -> zoomBy(-1, width / 2.0, (top() + height) / 2.0)));
	}

	private void center() {
		if (client.player == null) return;
		camX = client.player.getX();
		camZ = client.player.getZ();
	}

	private void zoomBy(int step, double sx, double sy) {
		int ni = Math.max(0, Math.min(ZOOMS.length - 1, zoomIndex + step));
		if (ni == zoomIndex) return;
		// keep the block under the pointer where it is
		double wx = toWorldX(sx), wz = toWorldZ(sy);
		zoomIndex = ni;
		camX = wx - (sx - width / 2.0) / zoom();
		camZ = wz - (sy - midY()) / zoom();
	}

	private double midY() {
		return (top() + height) / 2.0;
	}

	private double toWorldX(double sx) {
		return camX + (sx - width / 2.0) / zoom();
	}

	private double toWorldZ(double sy) {
		return camZ + (sy - midY()) / zoom();
	}

	private float toScreenX(double wx) {
		return (float) (width / 2.0 + (wx - camX) * zoom());
	}

	private float toScreenY(double wz) {
		return (float) (midY() + (wz - camZ) * zoom());
	}

	// ---------------------------------------------------------------- painting

	private void paint() {
		if (failed || texture == null || client.world == null || client.player == null) return;
		NativeImage img = texture.getImage();
		if (img == null) return;
		ClientWorld world = client.world;
		boolean nether = world.getRegistryKey() == World.NETHER;
		int playerY = client.player.getBlockY();
		long end = System.nanoTime() + (firstPassDone ? BUDGET_NS / 3 : BUDGET_NS);
		boolean changed = false;
		try {
			while (System.nanoTime() < end) {
				int wz = originZ + row;
				for (int col = 0; col < n; col++) img.setColorArgb(col, row, painter.paint(world, originX + col, wz, col, row, nether, playerY));
				changed = true;
				if (++row >= n) {
					row = 0;
					firstPassDone = true;
				}
			}
		} catch (Throwable t) {
			failed = true;
			Nitrogenium.LOGGER.warn("[Nitrogenium] Full map painting stopped", t);
		}
		if (changed) texture.upload();
	}

	// ---------------------------------------------------------------- drawing

	@Override
	protected void drawContent(DrawContext c, int mouseX, int mouseY, float delta) {
		paint();
		int top = top();
		c.enableScissor(0, top, width, height);
		// unexplored: dark with a faint chunk grid
		c.fill(0, top, width, height, 0xFF0A0F16);
		float z = zoom();
		if (z >= 1f) {
			double gx0 = Math.floor(toWorldX(0) / 16) * 16;
			for (double gx = gx0; toScreenX(gx) < width; gx += 16) {
				int sx = Math.round(toScreenX(gx));
				c.fill(sx, top, sx + 1, height, 0x0FFFFFFF);
			}
			double gz0 = Math.floor(toWorldZ(top) / 16) * 16;
			for (double gz = gz0; toScreenY(gz) < height; gz += 16) {
				int sy = Math.round(toScreenY(gz));
				c.fill(0, sy, width, sy + 1, 0x0FFFFFFF);
			}
		}
		if (texture != null && !failed) {
			int x0 = Math.round(toScreenX(originX)), y0 = Math.round(toScreenY(originZ));
			int side = Math.round(n * z);
			c.drawTexture(RenderPipelines.GUI_TEXTURED, ID, x0, y0, 0f, 0f, side, side, n, n, n, n);
		}
		int s = MapArt.density(client, false);
		boolean art = MapArt.sprites(client, s);
		var player = client.player;
		if (art && player != null && client.world != null) {
			// mobs and players
			for (Entity e : client.world.getEntities()) {
				if (e == player) continue;
				int col;
				if (e instanceof PlayerEntity) col = 0xFFFFFFFF;
				else if (e instanceof HostileEntity) col = 0xFFFF5C7A;
				else if (e instanceof PassiveEntity) col = 0xFF9BE15D;
				else continue;
				int ex = Math.round(toScreenX(e.getX())), ey = Math.round(toScreenY(e.getZ()));
				if (ex < -4 || ey < top - 4 || ex > width + 4 || ey > height + 4) continue;
				MapArt.spriteCentered(c, MapArt.DOT_SHADOW, ex, ey, 0xFFFFFFFF);
				MapArt.spriteCentered(c, MapArt.DOT, ex, ey, col);
			}
			// waypoints with names
			String dim = Waypoints.dimension(client);
			for (Waypoints.Waypoint w : Waypoints.all()) {
				if (!w.visible || !w.dimension.equals(dim)) continue;
				int wx = Math.round(toScreenX(w.x + 0.5)), wy = Math.round(toScreenY(w.z + 0.5));
				if (wx < -40 || wy < top - 12 || wx > width + 40 || wy > height + 12) continue;
				MapArt.spriteCentered(c, MapArt.PIN_SHADOW, wx, wy, 0xFFFFFFFF);
				MapArt.spriteCentered(c, MapArt.PIN, wx, wy, w.color | 0xFF000000);
				int tw = textRenderer.getWidth(w.name);
				int lx = wx - tw / 2 - 4, ly = wy + 6;
				CryoTheme.pill(c, lx, ly, tw + 8, 11, 0xD80A0F16);
				c.drawText(textRenderer, w.name, lx + 4, ly + 2, CryoTheme.TEXT, false);
			}
			// player arrow
			var m = c.getMatrices();
			m.pushMatrix();
			m.translate(toScreenX(player.getX()), toScreenY(player.getZ()));
			m.scale(1.3f, 1.3f);
			m.rotate((float) Math.toRadians(player.getYaw() + 180f));
			MapArt.sprite(c, MapArt.ARROW, -MapArt.ARROW[1] / 2, -MapArt.ARROW[1] / 2, 0xFFFFFFFF);
			m.popMatrix();
		}
		c.disableScissor();

		// compass rose (north is always up here) and the hovered block
		int nx = 14, ny = top + 14;
		if (art) {
			MapArt.spriteCentered(c, MapArt.BADGE, nx, ny, 0xFFE11D48);
			c.drawText(textRenderer, "N", nx - 2, ny - 3, 0xFFFFFFFF, false);
		}
		if (mouseY >= top) {
			hoverX = toWorldX(mouseX);
			hoverZ = toWorldZ(mouseY);
		}
		String info;
		if (!Double.isNaN(hoverX)) {
			int bx = (int) Math.floor(hoverX), bz = (int) Math.floor(hoverZ);
			info = "X " + bx + "   Z " + bz;
		} else {
			info = "";
		}
		Text hint = Text.translatable("nitrogenium.map.hint");
		int iw = textRenderer.getWidth(info), hw = textRenderer.getWidth(hint);
		int py = height - 16;
		if (!info.isEmpty()) {
			CryoTheme.pill(c, 6, py, iw + 12, 12, 0xE00A0F16);
			c.drawText(textRenderer, info, 12, py + 2, CryoTheme.TEXT, false);
		}
		CryoTheme.pill(c, width - hw - 18, py, hw + 12, 12, 0xC00A0F16);
		c.drawText(textRenderer, hint, width - hw - 12, py + 2, CryoTheme.TEXT_DIM, false);
		if (!firstPassDone) {
			Text loading = Text.translatable("nitrogenium.map.loading", Math.round(row * 100f / Math.max(1, n)));
			int lw = textRenderer.getWidth(loading);
			CryoTheme.pill(c, (width - lw) / 2 - 6, top + 6, lw + 12, 12, 0xE00A0F16);
			c.drawText(textRenderer, loading, (width - lw) / 2, top + 8, CryoTheme.ICE, false);
		}
	}

	// ---------------------------------------------------------------- input

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		if (super.mouseClicked(click, doubled)) return true;
		if (click.y() < top()) return false;
		dragged = false;
		if (doubled && client.world != null) {
			int bx = (int) Math.floor(toWorldX(click.x())), bz = (int) Math.floor(toWorldZ(click.y()));
			int by = groundY(bx, bz);
			Waypoints.Waypoint w = Waypoints.addAt(client, Waypoints.nextName(), bx, by, bz);
			if (w != null && client.inGameHud != null) {
				client.inGameHud.setOverlayMessage(Text.translatable("nitrogenium.waypoint.added", w.name), false);
			}
			return true;
		}
		return true;
	}

	private int groundY(int bx, int bz) {
		int col = bx - originX, r = bz - originZ;
		if (painter != null && col >= 0 && r >= 0 && col < n && r < n) {
			int h = painter.heights[r * n + col];
			if (h != MapPainter.NONE) return h + 1;
		}
		return client.player != null ? client.player.getBlockY() : 64;
	}

	@Override
	public boolean mouseDragged(Click click, double offsetX, double offsetY) {
		if (super.mouseDragged(click, offsetX, offsetY)) return true;
		if (click.y() < top()) return false;
		camX -= offsetX / zoom();
		camZ -= offsetY / zoom();
		dragged = true;
		return true;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (verticalAmount != 0) zoomBy(verticalAmount > 0 ? 1 : -1, mouseX, mouseY);
		return true;
	}

	@Override
	public void removed() {
		super.removed();
		if (texture != null) {
			client.getTextureManager().destroyTexture(ID);
			texture = null;
			painter = null;
		}
	}

	@Override
	public boolean shouldPause() {
		return false;
	}
}
