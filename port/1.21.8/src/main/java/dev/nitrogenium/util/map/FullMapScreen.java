package dev.nitrogenium.util.map;

import com.mojang.blaze3d.platform.NativeImage;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoScreen;
import dev.nitrogenium.gui.cryo.CryoTheme;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import dev.nitrogenium.compat.input.KeyEvent;
import dev.nitrogenium.compat.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;

/**
 * Full-screen map of everything explored this session (the shared {@link MapTiles} cache, so
 * chunks that have unloaded stay on the map).
 * <ul>
 *   <li>Drag to pan; a flick keeps gliding and slows down. Wheel, the +/− buttons or the +/− keys
 *       zoom smoothly around the pointer (exponential in log space, same speed in and out).
 *       Arrow keys / WASD pan, C centres on the player (animated), a double tap sets a waypoint.</li>
 *   <li>The texture is a window around the view; only chunks whose tile changed are copied into
 *       it (a few hundred per frame at most), it is uploaded at most 6 times per second, and it
 *       re-centres when the view nears its edge. Opening the map never freezes the game.</li>
 * </ul>
 */
public final class FullMapScreen extends CryoScreen {
	private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(Nitrogenium.MOD_ID, "fullmap");
	private static final float MIN_ZOOM = 0.25f, MAX_ZOOM = 12f;
	private static final long SAMPLE_BUDGET_NANOS = 3_000_000L;
	private static final int TILES_PER_FRAME = 400;
	private static final long UPLOAD_INTERVAL_NANOS = 166_000_000L;
	private static float rememberedZoom = 2f;

	private DynamicTexture texture;
	private int n;                    // texture side in blocks
	private int originX, originZ;     // world block at texture pixel (0, 0)
	private final Map<Long, Integer> composed = new HashMap<>();
	private boolean pendingUpload;
	private long lastUpload;
	private boolean failed;
	private final int[] tilePixels = new int[256];

	private double camX, camZ;        // world position at the centre of the view
	private float zoom = rememberedZoom, zoomTarget = rememberedZoom;
	private double anchorSX = Double.NaN, anchorSY, anchorWX, anchorWZ;
	private double velX, velZ;        // pan inertia, blocks per second
	private boolean dragging, centering;
	private long lastDragNanos;
	private final long[] lastNanos = new long[1];
	private double hoverX = Double.NaN, hoverZ;

	public FullMapScreen(Screen parent) {
		super(Component.translatable("nitrogenium.map.title"), parent);
	}

	private int top() {
		return HEADER + 2;
	}

	@Override
	protected void init() {
		if (minecraft.player == null || minecraft.level == null) {
			onClose();
			return;
		}
		if (texture == null && !failed) {
			boolean android;
			try {
				android = EnvironmentDetector.get().android();
			} catch (Throwable t) {
				android = false;
			}
			n = android ? 512 : 1024;
			camX = minecraft.player.getX();
			camZ = minecraft.player.getZ();
			recentre();
			try {
				texture = new DynamicTexture(() -> "nitrogenium full map", n, n, false);
				NativeImage img = texture.getPixels();
				if (img != null) img.fillRect(0, 0, n, n, 0);
				minecraft.getTextureManager().register(ID, texture);
			} catch (Throwable t) {
				failed = true;
				Nitrogenium.LOGGER.warn("[Nitrogenium] Full map unavailable", t);
				dev.nitrogenium.core.Faults.report("map");
			}
		}
		int bw = 22, y = 1;
		int x = width - 4;
		x -= 70;
		addRenderableWidget(new CryoButton(x, y, 70, 20, Component.translatable("nitrogenium.waypoint.title"),
				b -> minecraft.setScreen(new WaypointScreen(this))));
		x -= 58;
		addRenderableWidget(new CryoButton(x, y, 56, 20, Component.translatable("nitrogenium.map.center"), b -> centering = true).primary());
		x -= bw + 2;
		addRenderableWidget(new CryoButton(x, y, bw, 20, Component.literal("+"), b -> zoomAround(1.5f, width / 2.0, midY())));
		x -= bw + 2;
		addRenderableWidget(new CryoButton(x, y, bw, 20, Component.literal("\u2212"), b -> zoomAround(1 / 1.5f, width / 2.0, midY())));
	}

	/** Puts the texture window around the camera (aligned to chunks); every tile is copied again. */
	private void recentre() {
		originX = (((int) Math.floor(camX) - n / 2) >> 4) << 4;
		originZ = (((int) Math.floor(camZ) - n / 2) >> 4) << 4;
		composed.clear();
		NativeImage img = texture != null ? texture.getPixels() : null;
		if (img != null) img.fillRect(0, 0, n, n, 0);
		pendingUpload = true;
	}

	private double midY() {
		return (top() + height) / 2.0;
	}

	private double toWorldX(double sx) {
		return camX + (sx - width / 2.0) / zoom;
	}

	private double toWorldZ(double sy) {
		return camZ + (sy - midY()) / zoom;
	}

	private float toScreenX(double wx) {
		return (float) (width / 2.0 + (wx - camX) * zoom);
	}

	private float toScreenY(double wz) {
		return (float) (midY() + (wz - camZ) * zoom);
	}

	/** Multiplies the zoom target, keeping the block under (sx, sy) in place while it animates. */
	private void zoomAround(float factor, double sx, double sy) {
		zoomTarget = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoomTarget * factor));
		anchorSX = sx;
		anchorSY = sy;
		anchorWX = toWorldX(sx);
		anchorWZ = toWorldZ(sy);
		rememberedZoom = zoomTarget;
	}

	// ---------------------------------------------------------------- animation and painting

	private void animate(float dt) {
		// zoom: exponential approach in log space
		if (zoom != zoomTarget) {
			float k = 1f - (float) Math.exp(-14f * dt);
			zoom = (float) Math.exp(Math.log(zoom) + (Math.log(zoomTarget) - Math.log(zoom)) * k);
			if (Math.abs(zoom - zoomTarget) < zoomTarget * 0.002f) zoom = zoomTarget;
			if (!Double.isNaN(anchorSX)) {
				camX = anchorWX - (anchorSX - width / 2.0) / zoom;
				camZ = anchorWZ - (anchorSY - midY()) / zoom;
			}
		} else {
			anchorSX = Double.NaN;
		}
		if (centering && minecraft.player != null) {
			float k = 1f - (float) Math.exp(-10f * dt);
			camX += (minecraft.player.getX() - camX) * k;
			camZ += (minecraft.player.getZ() - camZ) * k;
			if (Math.abs(minecraft.player.getX() - camX) < 0.05 && Math.abs(minecraft.player.getZ() - camZ) < 0.05) centering = false;
		}
		if (!dragging && (velX != 0 || velZ != 0)) {
			camX += velX * dt;
			camZ += velZ * dt;
			double decay = Math.exp(-5.0 * dt);
			velX *= decay;
			velZ *= decay;
			if (Math.abs(velX) + Math.abs(velZ) < 0.5) velX = velZ = 0;
		}
	}

	private void paint() {
		if (failed || texture == null || minecraft.level == null) return;
		NativeImage img = texture.getPixels();
		if (img == null) return;
		int view = minecraft.options.getEffectiveRenderDistance();
		MapTiles.update(minecraft, view, SAMPLE_BUDGET_NANOS);
		TileStore store = MapTiles.current(minecraft);
		if (store == null) return;
		// re-centre the texture window when the view gets near its edge
		double margin = n / 4.0;
		if (camX - originX < margin || originX + n - camX < margin || camZ - originZ < margin || originZ + n - camZ < margin) recentre();
		int budget = TILES_PER_FRAME;
		int cx0 = originX >> 4, cz0 = originZ >> 4, chunks = n >> 4;
		// visible chunks first, then the rest of the window
		int vx0 = Math.max(cx0, (int) Math.floor(toWorldX(0)) >> 4), vx1 = Math.min(cx0 + chunks - 1, (int) Math.floor(toWorldX(width)) >> 4);
		int vz0 = Math.max(cz0, (int) Math.floor(toWorldZ(top())) >> 4), vz1 = Math.min(cz0 + chunks - 1, (int) Math.floor(toWorldZ(height)) >> 4);
		budget = copyTiles(store, img, vx0, vx1, vz0, vz1, budget);
		if (budget > 0) copyTiles(store, img, cx0, cx0 + chunks - 1, cz0, cz0 + chunks - 1, budget);
		long now = System.nanoTime();
		if (pendingUpload && now - lastUpload >= UPLOAD_INTERVAL_NANOS) {
			texture.upload();
			pendingUpload = false;
			lastUpload = now;
		}
	}

	/** Copies changed tiles of the chunk range into the image; returns the budget left. */
	private int copyTiles(TileStore store, NativeImage img, int cx0, int cx1, int cz0, int cz1, int budget) {
		for (int cz = cz0; cz <= cz1 && budget > 0; cz++) {
			for (int cx = cx0; cx <= cx1 && budget > 0; cx++) {
				TileStore.Tile t = store.get(cx, cz);
				if (t == null) continue;
				int[] argb = store.shaded(t);
				long key = TileStore.key(cx, cz);
				int stamp = (int) (t.shadedStamp ^ (t.shadedStamp >>> 32));
				Integer done = composed.get(key);
				if (done != null && done == stamp) continue;
				System.arraycopy(argb, 0, tilePixels, 0, 256);
				int px = (cx << 4) - originX, pz = (cz << 4) - originZ;
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) img.setPixel(px + x, pz + z, tilePixels[z * 16 + x]);
				}
				composed.put(key, stamp);
				pendingUpload = true;
				budget--;
			}
		}
		return budget;
	}

	// ---------------------------------------------------------------- drawing

	@Override
	protected void drawContent(GuiGraphics c, int mouseX, int mouseY, float delta) {
		float dt = CryoTheme.frameDelta(lastNanos);
		animate(dt);
		paint();
		int top = top();
		c.enableScissor(0, top, width, height);
		c.fill(0, top, width, height, 0xFF0A0F16);
		if (zoom >= 1f) {
			// faint chunk grid over unexplored ground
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
		var m = c.pose();
		if (texture != null && !failed) {
			// sub-pixel placement and scale: smooth while zooming and gliding
			m.pushMatrix();
			m.translate(toScreenX(originX), toScreenY(originZ));
			m.scale(zoom, zoom);
			c.blit(RenderPipelines.GUI_TEXTURED, ID, 0, 0, 0f, 0f, n, n, n, n, n, n);
			m.popMatrix();
		}
		int s = MapArt.density(minecraft, false);
		boolean art = MapArt.sprites(minecraft, s);
		var player = minecraft.player;
		if (art && player != null && minecraft.level != null) {
			for (Entity e : minecraft.level.entitiesForRendering()) {
				if (e == player) continue;
				int col;
				if (e instanceof Player) col = 0xFFFFFFFF;
				else if (e instanceof Monster) col = 0xFFFF5C7A;
				else if (e instanceof AgeableMob) col = 0xFF9BE15D;
				else continue;
				int ex = Math.round(toScreenX(e.getX())), ey = Math.round(toScreenY(e.getZ()));
				if (ex < -4 || ey < top - 4 || ex > width + 4 || ey > height + 4) continue;
				MapArt.spriteCentered(c, MapArt.DOT_SHADOW, ex, ey, 0xFFFFFFFF);
				MapArt.spriteCentered(c, MapArt.DOT, ex, ey, col);
			}
			String dim = Waypoints.dimension(minecraft);
			for (Waypoints.Waypoint w : Waypoints.all()) {
				if (!w.visible || !dim.equals(w.dimension)) continue;
				int wx = Math.round(toScreenX(w.x + 0.5)), wy = Math.round(toScreenY(w.z + 0.5));
				if (wx < -40 || wy < top - 12 || wx > width + 40 || wy > height + 12) continue;
				MapArt.spriteCentered(c, MapArt.PIN_SHADOW, wx, wy, 0xFFFFFFFF);
				MapArt.spriteCentered(c, MapArt.PIN, wx, wy, w.color | 0xFF000000);
				int tw = font.width(w.name);
				int lx = wx - tw / 2 - 4, ly = wy + 6;
				CryoTheme.tag(c, lx, ly, tw + 8, 11, 0xD80A0F16);
				c.drawString(font, w.name, lx + 4, ly + 2, CryoTheme.TEXT, false);
			}
			m.pushMatrix();
			m.translate(toScreenX(player.getX()), toScreenY(player.getZ()));
			m.scale(1.3f, 1.3f);
			m.rotate((float) Math.toRadians(player.getYRot() + 180f));
			MapArt.sprite(c, MapArt.ARROW, -MapArt.ARROW[1] / 2, -MapArt.ARROW[1] / 2, 0xFFFFFFFF);
			m.popMatrix();
		}
		c.disableScissor();

		int nx = 14, ny = top + 14;
		if (art) {
			MapArt.spriteCentered(c, MapArt.BADGE, nx, ny, 0xFFE11D48);
			c.drawString(font, "N", nx - 2, ny - 3, 0xFFFFFFFF, false);
		}
		if (mouseY >= top) {
			hoverX = toWorldX(mouseX);
			hoverZ = toWorldZ(mouseY);
		}
		String info = "";
		if (!Double.isNaN(hoverX)) {
			int bx = (int) Math.floor(hoverX), bz = (int) Math.floor(hoverZ);
			TileStore store = MapTiles.current(minecraft);
			int h = store != null ? store.heightAt(bx, bz) : MapPainter.NONE;
			info = "X " + bx + (h != MapPainter.NONE ? "   Y " + h : "") + "   Z " + bz;
		}
		Component hint = Component.translatable("nitrogenium.map.hint");
		int iw = font.width(info);
		int py = height - 16;
		if (!info.isEmpty()) {
			CryoTheme.tag(c, 6, py, iw + 12, 12, 0xE00A0F16);
			c.drawString(font, info, 12, py + 2, CryoTheme.TEXT, false);
		}
		String hs = CryoTheme.fit(font, hint.getString(), Math.max(0, width - iw - 48));
		int hw = font.width(hs);
		if (hw > 0) {
			CryoTheme.tag(c, width - hw - 18, py, hw + 12, 12, 0xC00A0F16);
			c.drawString(font, hs, width - hw - 12, py + 2, CryoTheme.TEXT_DIM, false);
		}
		TileStore store = MapTiles.current(minecraft);
		if (store != null && store.size() == 0) {
			Component loading = Component.translatable("nitrogenium.map.waiting");
			int lw = font.width(loading);
			CryoTheme.tag(c, (width - lw) / 2 - 6, top + 6, lw + 12, 12, 0xE00A0F16);
			c.drawString(font, loading, (width - lw) / 2, top + 8, CryoTheme.ICE, false);
		}
	}

	// ---------------------------------------------------------------- input

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		return mouseClicked(new MouseButtonEvent(mouseX, mouseY, button), false);
	}

	private boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		if (super.mouseClicked(click.x(), click.y(), click.button())) return true;
		if (click.y() < top()) return false;
		dragging = true;
		centering = false;
		velX = velZ = 0;
		lastDragNanos = System.nanoTime();
		if (doubled && minecraft.level != null) {
			int bx = (int) Math.floor(toWorldX(click.x())), bz = (int) Math.floor(toWorldZ(click.y()));
			Waypoints.Waypoint w = Waypoints.addAt(minecraft, Waypoints.nextName(), bx, groundY(bx, bz), bz);
			if (w != null && minecraft.gui != null) {
				minecraft.gui.setOverlayMessage(Component.translatable("nitrogenium.waypoint.added", w.name), false);
			}
		}
		return true;
	}

	private int groundY(int bx, int bz) {
		TileStore store = MapTiles.current(minecraft);
		int h = store != null ? store.heightAt(bx, bz) : MapPainter.NONE;
		if (h != MapPainter.NONE) return h + 1;
		return minecraft.player != null ? minecraft.player.getBlockY() : 64;
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double offsetX, double offsetY) {
		return mouseDragged(new MouseButtonEvent(mouseX, mouseY, button), offsetX, offsetY);
	}

	private boolean mouseDragged(MouseButtonEvent click, double offsetX, double offsetY) {
		if (super.mouseDragged(click.x(), click.y(), click.button(), offsetX, offsetY)) return true;
		if (!dragging) return false;
		double dx = -offsetX / zoom, dz = -offsetY / zoom;
		camX += dx;
		camZ += dz;
		anchorSX = Double.NaN;
		long now = System.nanoTime();
		double secs = Math.max(1e-3, (now - lastDragNanos) / 1e9);
		lastDragNanos = now;
		velX = velX * 0.5 + dx / secs * 0.5;
		velZ = velZ * 0.5 + dz / secs * 0.5;
		return true;
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		return mouseReleased(new MouseButtonEvent(mouseX, mouseY, button));
	}

	private boolean mouseReleased(MouseButtonEvent click) {
		if (dragging && System.nanoTime() - lastDragNanos > 80_000_000L) velX = velZ = 0; // held still: no fling
		dragging = false;
		return super.mouseReleased(click.x(), click.y(), click.button());
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (verticalAmount != 0) zoomAround((float) Math.pow(1.25, Math.signum(verticalAmount)), mouseX, mouseY);
		return true;
	}

	@Override
	public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
		return keyPressed(new KeyEvent(keyCode, scanCode, modifiers));
	}

	private boolean keyPressed(KeyEvent input) {
		int key = input.input();
		double step = 48 / zoom;
		if (input.isLeft() || key == GLFW.GLFW_KEY_A) camX -= step;
		else if (input.isRight() || key == GLFW.GLFW_KEY_D) camX += step;
		else if (input.isUp() || key == GLFW.GLFW_KEY_W) camZ -= step;
		else if (input.isDown() || key == GLFW.GLFW_KEY_S) camZ += step;
		else if (key == GLFW.GLFW_KEY_EQUAL || key == GLFW.GLFW_KEY_KP_ADD) zoomAround(1.5f, width / 2.0, midY());
		else if (key == GLFW.GLFW_KEY_MINUS || key == GLFW.GLFW_KEY_KP_SUBTRACT) zoomAround(1 / 1.5f, width / 2.0, midY());
		else if (key == GLFW.GLFW_KEY_C) centering = true;
		else return super.keyPressed(input.key(), input.scancode(), input.modifiers());
		velX = velZ = 0;
		return true;
	}

	@Override
	public void removed() {
		super.removed();
		if (texture != null) {
			minecraft.getTextureManager().release(ID);
			texture = null;
		}
		composed.clear();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
