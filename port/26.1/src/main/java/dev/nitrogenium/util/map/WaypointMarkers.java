package dev.nitrogenium.util.map;

import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.joml.Matrix4f;
import org.joml.Vector4f;

import java.util.Locale;

/**
 * The marks in the world: a small sign over each, with its distance; the one that is looked at unfolds its name. The one the player
 * wants to go to waits at the edge of the screen with an arrow while it cannot be seen.
 */
public final class WaypointMarkers {
	/** How a mark looked in the last frame, so that it changes softly, and its texts, made only when they change. */
	static final class Look {
		private float open;
		private String name, far;
		private long shown = Long.MIN_VALUE;
		private int nameW, farW;
	}

	private static final Matrix4f VIEW_PROJ = new Matrix4f();
	private static final Vector4f V = new Vector4f();
	private static final double[] AT = new double[3];
	private static double camX, camY, camZ;
	private static boolean ready;
	private static long clock;

	private WaypointMarkers() {
	}

	/** Render thread, right after the world: how it was seen. */
	public static void capture(Minecraft client, Matrix4f[] matrices) {
		Matrix4f proj = null, view = null;
		for (Matrix4f m : matrices) {
			if (m == null) continue;
			if (proj == null && Math.abs(m.m23() + 1f) < 1e-3f && Math.abs(m.m33()) < 1e-5f) proj = m;
			else if (view == null && Math.abs(m.m33() - 1f) < 1e-5f && Math.abs(m.m30()) + Math.abs(m.m31()) + Math.abs(m.m32()) < 1e-5f) view = m;
		}
		ready = proj != null;
		if (!ready) return;
		VIEW_PROJ.set(proj);
		if (view != null) VIEW_PROJ.mul(view);
		var cam = client.gameRenderer.getMainCamera().position();
		camX = cam.x;
		camY = cam.y;
		camZ = cam.z;
	}

	static void forget() {
		ready = false;
	}

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		if (!ready || Waypoints.all().isEmpty() || client.player == null) return;
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - clock) / 1e9f);
		clock = now;
		String here = Waypoints.dimension(client);
		// those with a name over the others
		for (int pass = 0; pass < 2; pass++) {
			for (Waypoints.Waypoint p : Waypoints.all()) {
				if (!p.visible || !Waypoints.place(p, here, AT)) continue;
				if (p.look == null) p.look = new Look();
				if (pass == (p.look.open > 0.3f ? 1 : 0)) mark(c, client.font, p, p.look, dt);
			}
		}
	}

	private static void mark(GuiGraphicsExtractor c, Font font, Waypoints.Waypoint p, Look k, float dt) {
		int sw = c.guiWidth(), sh = c.guiHeight();
		double dx = AT[0] + 0.5 - camX, dy = Double.isNaN(AT[1]) ? 0 : AT[1] + 1.2 - camY, dz = AT[2] + 0.5 - camZ;
		double far = Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (far < 2.5) return;
		VIEW_PROJ.transform(V.set((float) dx, (float) dy, (float) dz, 1f));
		float w = Math.max(0.0001f, Math.abs(V.w)), nx = V.x / w, ny = V.y / w;
		boolean front = V.w > 0.05f, seen = front && Math.abs(nx) < 1f && Math.abs(ny) < 1f;
		if (!seen && !(front && Math.abs(nx) < 1.1f && Math.abs(ny) < 1.1f)) {
			k.open = 0f;
			if (p.target) edge(c, font, p, k, nx, ny, far);
			return;
		}
		texts(font, p, k, far);
		int x = Math.round((nx * 0.5f + 0.5f) * sw), y = Math.round((0.5f - ny * 0.5f) * sh);
		k.open = CryoTheme.approach(k.open, p.target || Math.abs(nx) < 0.16f && Math.abs(ny) < 0.28f ? 1f : 0f, 14f, dt);
		// it does not stand in the way when one is almost there
		float there = (float) Math.min(1.0, (far - 2.5) / 3.0);
		sign(c, p, x, y, there * (0.72f + 0.28f * k.open));
		int half = Math.round((k.nameW + 6 + k.farW) / 2f + 5), wide = Math.round(half * CryoTheme.easeOutCubic(k.open));
		if (k.open > 0.05f) {
			int top = y - 21;
			CryoTheme.glass(c, x - wide, top, wide * 2, 13, CryoTheme.fade(0xD0000000 | CryoTheme.OBSIDIAN & 0xffffff, there * k.open), CryoTheme.fade(CryoTheme.alpha(p.color, 0xA0), there * k.open));
			c.enableScissor(x - wide, top, x + wide, top + 13);
			Ui.text(c, font, k.name, x - half + 5, top + 3, CryoTheme.fade(CryoTheme.TEXT, there * k.open), false);
			Ui.text(c, font, k.far, x + half - 5 - k.farW, top + 3, CryoTheme.fade(CryoTheme.lerpColor(p.color, 0xFFFFFFFF, 0.35f), there * k.open), false);
			c.disableScissor();
		}
		float small = there * (1f - k.open) * 0.8f;
		if (small > 0.06f) Ui.text(c, font, k.far, x - k.farW / 2, y - 14, CryoTheme.fade(0xFFE0F2FE, small), true);
	}

	private static Glyph glyph(Waypoints.Waypoint p) {
		return p.death ? Glyph.SKULL : p.target ? Glyph.FLAG : Glyph.MARK;
	}

	/** The sign with a dark one behind it: to be seen over snow and in a cave. */
	private static void sign(GuiGraphicsExtractor c, Waypoints.Waypoint p, int x, int y, float there) {
		Glyph g = glyph(p);
		int dark = CryoTheme.fade(0xB0000000, there);
		g.draw(c, x - 5, y - 4, dark);
		g.draw(c, x - 3, y - 4, dark);
		g.draw(c, x - 4, y - 5, dark);
		g.draw(c, x - 4, y - 3, dark);
		g.draw(c, x - 4, y - 4, CryoTheme.fade(p.color, there));
	}

	/** Out of sight: at the edge of the screen, on the side one has to turn to. */
	private static void edge(GuiGraphicsExtractor c, Font font, Waypoints.Waypoint p, Look k, float nx, float ny, double far) {
		texts(font, p, k, far);
		int sw = c.guiWidth(), sh = c.guiHeight();
		float vx = nx * sw, vy = -ny * sh, l = (float) Math.sqrt(vx * vx + vy * vy);
		if (l < 1e-3f) {
			vy = 1f;
			l = 1f;
		}
		vx /= l;
		vy /= l;
		float ax = sw / 2f - 22, ay = sh / 2f - 34, t = Math.min(ax / Math.max(1e-3f, Math.abs(vx)), ay / Math.max(1e-3f, Math.abs(vy)));
		int x = Math.round(sw / 2f + vx * t), y = Math.round(sh / 2f + vy * t);
		CryoTheme.glass(c, x - 8, y - 8, 16, 16, CryoTheme.OBSIDIAN, CryoTheme.alpha(p.color, 0xC0));
		glyph(p).draw(c, x - 4, y - 4, p.color);
		Ui.push(c);
		Ui.move(c, x + vx * 15, y + vy * 15);
		Ui.turn(c, (float) Math.atan2(vx, -vy));
		Glyph.UP.draw(c, -4, -4, p.color);
		Ui.pop(c);
		int tx = Math.max(2, Math.min(sw - k.farW - 2, x - k.farW / 2));
		Ui.text(c, font, k.far, tx, vy > 0.5f ? y - 19 : y + 11, CryoTheme.TEXT, true);
	}

	private static void texts(Font font, Waypoints.Waypoint p, Look k, double far) {
		// whole blocks to a thousand, then tenths of a thousand
		long now = far < 1000 ? Math.round(far) : -1L - Math.round(far / 100.0);
		if (now != k.shown) {
			k.shown = now;
			k.far = distance(far);
			k.farW = font.width(k.far);
		}
		if (!p.name.equals(k.name)) {
			k.name = p.name;
			k.nameW = font.width(k.name);
		}
	}

	static String distance(double far) {
		return far < 1000 ? net.minecraft.network.chat.Component.translatable("nitrogenium.info.blocks", Math.round(far)).getString()
				: net.minecraft.network.chat.Component.translatable("nitrogenium.info.kilo", String.format(Locale.ROOT, "%.1f", far / 1000)).getString();
	}
}
