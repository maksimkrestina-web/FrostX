package dev.nitrogenium.far;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.util.Ui;
import dev.nitrogenium.util.map.FullMapScreen;
import dev.nitrogenium.util.map.MapMarks;
import dev.nitrogenium.util.map.WaypointKeys;
import dev.nitrogenium.util.map.WaypointScreen;
import dev.nitrogenium.util.map.Waypoints;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import com.mojang.blaze3d.platform.InputConstants;

/**
 * The world as a model one can fly around: the camera leaves the player's head, rises above the land and circles whatever
 * one drags into the middle. Shows all that has ever been seen in this world ({@link Far}).
 */
public final class FarScreen extends Screen {
	private static final float FLIGHT = 1.7f, BACK = 0.6f, NEAREST = 12f, FARTHEST = 9000f;
	private static float keptPitch = 48f, keptDistance = 260f;

	private final Screen parent;
	/** The way from the player's eyes, 0, to the map, 1. */
	private float flight;
	private boolean started, leaving;
	private long opened, last;

	/** What is in the middle and from where it is seen; the camera follows softly. */
	private double x, y, z, toX, toZ;
	private float yaw, toYaw, pitch, toPitch, distance, toDistance;
	private double speedX, speedZ;
	private boolean dragging, turning, home;
	private long dragged;

	/** Where the flight begins: at the eyes, or above what is over the player's head; how much higher than its curve the camera is. */
	private double base;
	private boolean covered;
	private float lift;
	private int waited;
	private final double[] at = new double[3];

	private final FarView.Eye eye = new FarView.Eye();
	private final Matrix4f see = new Matrix4f();
	private double mouseX = -1, mouseY = -1;
	private final double[] hit = new double[3];

	private FarScreen(Screen parent) {
		super(Component.translatable("nitrogenium.map3d.title"));
		this.parent = parent;
	}

	/** The map that opens: this one, or the flat one if that was used last. */
	public static Screen map(Screen parent) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		return cfg.map3d && cfg.rememberWorld && Far.world() != null ? new FarScreen(parent) : new FullMapScreen(parent);
	}

	@Override
	protected void init() {
		if (minecraft.player == null || minecraft.level == null) {
			minecraft.gui.setScreen(parent);
			return;
		}
		if (opened == 0) {
			opened = last = System.nanoTime();
			toX = x = minecraft.player.getX();
			toZ = z = minecraft.player.getZ();
			y = minecraft.player.getY();
			toYaw = yaw = minecraft.player.getYRot();
			toPitch = pitch = keptPitch;
			toDistance = distance = keptDistance;
			Far.World w = Far.world();
			Nodes.cut(w != null && w.roof ? (minecraft.player.getBlockY() + 8 + 7) / 8 * 8 : 9999);
		}
		int right = width - 4;
		right -= 70;
		addRenderableWidget(new CryoButton(right, 4, 70, 20, Component.translatable("nitrogenium.waypoint.title"), b -> minecraft.gui.setScreen(new WaypointScreen(this))));
		right -= 58;
		addRenderableWidget(new CryoButton(right, 4, 56, 20, Component.translatable("nitrogenium.map.center"), b -> home()).primary());
		right -= 30;
		addRenderableWidget(new CryoButton(right, 4, 28, 20, Component.literal("2D"), b -> {
			NitrogeniumConfig.get().map3d = false;
			NitrogeniumConfig.save();
			minecraft.gui.setScreen(new FullMapScreen(parent));
		}));
		// for fingers: there is no right button on a phone
		int bottom = height - 40;
		addRenderableWidget(new CryoButton(width - 26, bottom, 22, 20, Component.literal("\u2212"), b -> zoom(1.6f)));
		addRenderableWidget(new CryoButton(width - 26, bottom - 22, 22, 20, Component.literal("+"), b -> zoom(1 / 1.6f)));
		addRenderableWidget(new CryoButton(width - 74, bottom, 22, 20, Component.literal("<"), b -> toYaw -= 30f));
		addRenderableWidget(new CryoButton(width - 50, bottom, 22, 20, Component.literal(">"), b -> toYaw += 30f));
		addRenderableWidget(new CryoButton(width - 50, bottom - 22, 22, 20, Component.literal("\u2227"), b -> tilt(12f)));
		addRenderableWidget(new CryoButton(width - 74, bottom - 22, 22, 20, Component.literal("\u2228"), b -> tilt(-12f)));
	}

	private void home() {
		home = true;
		speedX = speedZ = 0;
	}

	private void zoom(float factor) {
		toDistance = Math.max(NEAREST, Math.min(FARTHEST, toDistance * factor));
	}

	private void tilt(float by) {
		toPitch = Math.max(8f, Math.min(89f, toPitch + by));
	}

	// ---------------------------------------------------------------- the camera

	private static float smooth(float t) {
		return t * t * t * (t * (t * 6 - 15) + 10);
	}

	private void move(float dt, float partial) {
		var player = minecraft.player;
		if (!started && (Nodes.settled(Nodes.MAP) && System.nanoTime() - opened > 250_000_000L || System.nanoTime() - opened > 2_500_000_000L)) started = true;
		// a frame that took long must not make the camera jump
		float even = Math.min(dt, 1 / 30f);
		if (leaving) flight = Math.max(0f, flight - even / BACK);
		else if (started) flight = Math.min(1f, flight + even / FLIGHT);
		float k = 1f - (float) Math.exp(-9f * dt);
		if (home) {
			toX = player.getX();
			toZ = player.getZ();
			if (Math.abs(toX - x) + Math.abs(toZ - z) < 0.5) home = false;
		}
		if (!dragging && (speedX != 0 || speedZ != 0)) {
			toX += speedX * dt;
			toZ += speedZ * dt;
			double slower = Math.exp(-4.0 * dt);
			speedX *= slower;
			speedZ *= slower;
			if (Math.abs(speedX) + Math.abs(speedZ) < distance * 0.004) speedX = speedZ = 0;
		}
		float quick = dragging ? 1f - (float) Math.exp(-30f * dt) : k;
		x += (toX - x) * quick;
		z += (toZ - z) * quick;
		yaw += (toYaw - yaw) * (turning ? quick : k);
		pitch += (toPitch - pitch) * (turning ? quick : k);
		distance *= (float) Math.exp(Math.log(toDistance / distance) * k);
		int ground = Nodes.ground(x, z, Integer.MIN_VALUE);
		if (ground != Integer.MIN_VALUE) y += (ground - y) * (1f - (float) Math.exp(-3f * dt));

		float e = smooth(flight);
		double px = player.getX(partial), pz = player.getZ(partial), head = player.getEyeY();
		if (flight < 0.02f || flight >= 1f) {
			// under a tree or in a cave there is no way up from the eyes: the flight begins above
			int over = highest(px, pz, 0.6);
			covered = over != Integer.MIN_VALUE && over > head;
			base = covered ? over + 2.5 : head;
		} else if (!covered) base = head;
		eye.fov = minecraft.options.fov().get() * (1f - e) + 50f * e;
		eye.yaw = player.getYRot() + wrap(yaw - player.getYRot()) * e;
		eye.pitch = player.getXRot() * (1f - e) + pitch * e;
		// what is on the way has to be flown over: the camera rises before it gets there
		double higher = 0;
		for (int i = flight >= 1f ? 0 : 5; i >= 0; i--) {
			place(leaving ? Math.max(0f, flight - i * 0.05f) : Math.min(1f, flight + i * 0.04f), px, pz, player.getYRot(), player.getXRot());
			double around = Math.max(1.2, Math.min(24, distance * smooth(flight) * 0.05));
			int land = highest(at[0], at[2], around);
			if (land != Integer.MIN_VALUE) higher = Math.max(higher, land + 1.7 + Math.min(4, around * 0.3) - at[1]);
		}
		higher *= Math.min(1f, flight / 0.08f);
		lift += (float) ((higher - lift) * (1 - Math.exp(-(higher > lift ? 14 : 5) * dt)));
		eye.x = at[0];
		eye.y = at[1] + lift;
		eye.z = at[2];
		int here = Nodes.ground(eye.x, eye.z, Integer.MIN_VALUE);
		if (here != Integer.MIN_VALUE && flight > 0.03f && eye.y < here + 1) eye.y = here + 1;
		int land = highest(eye.x, eye.z, 5);
		eye.near = land == Integer.MIN_VALUE ? 0.5f : (float) Math.max(0.05, Math.min(20, (eye.y - land) * 0.3));
		eye.far = (float) Math.max(1600, distance * 7);
	}

	/** Where the camera would be at a moment of the flight if the land were flat: into {@link #at}. */
	private void place(float flight, double px, double pz, float headYaw, float headPitch) {
		float e = smooth(flight);
		double yr = Math.toRadians(headYaw + wrap(yaw - headYaw) * e), pr = Math.toRadians(headPitch * (1f - e) + pitch * e);
		double away = e <= 0f ? 0 : Math.exp(Math.log(0.3) * (1 - e) + Math.log(distance) * e) - 0.3 * (1 - e);
		at[0] = px + (x - px) * e + Math.sin(yr) * Math.cos(pr) * away;
		at[1] = base + (y - base) * e + Math.abs(Math.sin(pr)) * away;
		at[2] = pz + (z - pz) * e - Math.cos(yr) * Math.cos(pr) * away;
	}

	/** The highest ground within that many blocks. */
	private static int highest(double x, double z, double around) {
		int most = Nodes.ground(x, z, Integer.MIN_VALUE);
		for (int i = 0; i < 8; i++) {
			double a = i * Math.PI / 4;
			most = Math.max(most, Nodes.ground(x + Math.cos(a) * around, z + Math.sin(a) * around, Integer.MIN_VALUE));
			if (around > 3) most = Math.max(most, Nodes.ground(x + Math.cos(a + 0.4) * around * 0.5, z + Math.sin(a + 0.4) * around * 0.5, Integer.MIN_VALUE));
		}
		return most;
	}

	private static float wrap(float degrees) {
		degrees %= 360f;
		return degrees > 180f ? degrees - 360f : degrees < -180f ? degrees + 360f : degrees;
	}

	// ---------------------------------------------------------------- drawing

	private final Vector3f sun = new Vector3f();
	private final float[] light = new float[9];
	private final int[] sky = new int[2];

	@Override
	public void extractBackground(GuiGraphicsExtractor c) {
		int mouseX = c.mouseX(), mouseY = c.mouseY();
		float delta = c.partialTicks();
		Far.World w = Far.world();
		if (w == null || minecraft.player == null) return;
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - last) / 1e9f);
		last = now;
		move(dt, delta);
		if (leaving && flight == 0f) {
			minecraft.gui.setScreen(parent);
			return;
		}
		FarView.light(minecraft.level, sun, light, sky);
		var window = minecraft.getWindow();
		float reach = Math.max(60f, distance * smooth(flight));
		boolean drawn = FarView.MAP.draw(w, eye, window.getWidth(), window.getHeight(), sun, light, x, y, z, reach, !started && ++waited > 2);
		see.setPerspective((float) Math.toRadians(eye.fov), (float) window.getWidth() / window.getHeight(), 0.05f, eye.far * 2f).mul(FarView.turn(new Matrix4f(), eye));
		int alpha = Math.round(255 * FarView.step(0f, 0.12f, flight));
		if (alpha > 0) {
			c.fillGradient(0, 0, width, height, sky[0] & 0xFFFFFF | alpha << 24, sky[1] & 0xFFFFFF | alpha << 24);
			if (drawn) Ui.drawn(c, FarView.MAP.id, 0, 0, width, height);
		}
		float over = FarView.step(0.75f, 1f, flight);
		for (var w0 : children()) if (w0 instanceof net.minecraft.client.gui.components.AbstractWidget b) Ui.show(b, over > 0.3f);
		if (over > 0.05f) marks(c, over);
		String text;
		if (!started) text = Component.translatable("nitrogenium.map3d.waiting").getString();
		else if (over > 0.9f && mouseY >= 0 && pick(mouseX, mouseY)) text = "X " + (int) Math.floor(hit[0]) + "   Y " + (int) hit[1] + "   Z " + (int) Math.floor(hit[2]);
		else text = "";
		int py = height - 16;
		if (!text.isEmpty()) {
			CryoTheme.tag(c, 6, py, font.width(text) + 12, 12, 0xC00A0F16);
			Ui.text(c, font, text, 12, py + 2, CryoTheme.TEXT, false);
		}
		if (started) {
			String hint = CryoTheme.fit(font, Component.translatable("nitrogenium.map3d.hint").getString(), Math.max(0, width - 190));
			int hw = font.width(hint);
			CryoTheme.tag(c, width - hw - 18, py, hw + 12, 12, 0x900A0F16);
			Ui.text(c, font, hint, width - hw - 12, py + 2, CryoTheme.TEXT_DIM, false);
		}
	}

	private final Vector4f v = new Vector4f();

	/** Where a place is on the screen; false if it is behind the camera. */
	private boolean project(double px, double py, double pz) {
		see.transform(v.set((float) (px - eye.x), (float) (py - eye.y), (float) (pz - eye.z), 1f));
		if (v.w < 0.05f) return false;
		v.x = (v.x / v.w * 0.5f + 0.5f) * width;
		v.y = (0.5f - v.y / v.w * 0.5f) * height;
		return v.x > -60 && v.y > -30 && v.x < width + 60 && v.y < height + 30;
	}

	private void marks(GuiGraphicsExtractor c, float over) {
		var player = minecraft.player;
		int white = Math.round(255 * over) << 24 | 0xFFFFFF;
		boolean art = MapMarks.ready(minecraft);
		if (!art) return;
		String dimension = Waypoints.dimension(minecraft);
		for (Waypoints.Waypoint w : Waypoints.all()) {
			if (!w.visible || !dimension.equals(w.dimension) || !project(w.x + 0.5, w.y + 1, w.z + 0.5)) continue;
			int sx = Math.round(v.x), sy = Math.round(v.y);
			MapMarks.pin(c, sx, sy, w.color & 0xFFFFFF | white & 0xFF000000, white);
			int tw = font.width(w.name);
			CryoTheme.tag(c, sx - tw / 2 - 4, sy + 6, tw + 8, 11, 0xB80A0F16);
			Ui.text(c, font, w.name, sx - tw / 2, sy + 8, CryoTheme.TEXT, false);
		}
		double a = Math.toRadians(player.getYRot()), ahead = Math.max(1, distance * 0.03);
		double px = player.getX(), py = player.getY() + 1, pz = player.getZ();
		if (project(px - Math.sin(a) * ahead, py, pz + Math.cos(a) * ahead)) {
			float fx = v.x, fy = v.y;
			if (project(px, py, pz)) MapMarks.arrow(c, v.x, v.y, (float) (Math.atan2(fy - v.y, fx - v.x) + Math.PI / 2), white);
		}
	}

	/** The ground under a point of the screen. */
	private boolean pick(double sx, double sy) {
		float tan = (float) Math.tan(Math.toRadians(eye.fov) / 2);
		Vector3f d = new Vector3f((float) (sx / width * 2 - 1) * tan * width / height, (float) (1 - sy / height * 2) * tan, -1f).normalize();
		FarView.turn(new Matrix4f(), eye).transpose().transformDirection(d);
		double t = 0;
		for (int i = 0; i < 700 && t < eye.far; i++) {
			double px = eye.x + d.x * t, py = eye.y + d.y * t, pz = eye.z + d.z * t;
			int g = Nodes.ground(px, pz, Integer.MIN_VALUE);
			if (g != Integer.MIN_VALUE && py <= g) {
				hit[0] = px;
				hit[1] = g - 1;
				hit[2] = pz;
				return true;
			}
			t += Math.max(0.4, g == Integer.MIN_VALUE ? distance * 0.01 : Math.min(distance * 0.02, (py - g) * 0.4));
		}
		return false;
	}

	// ---------------------------------------------------------------- hands

	@Override
	public void mouseMoved(double mx, double my) {
		mouseX = mx;
		mouseY = my;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean twice) {
		if (super.mouseClicked(click, twice)) return true;
		if (leaving) return true;
		if (click.button() == 0) {
			if (twice && pick(click.x(), click.y())) {
				Waypoints.Waypoint w = Waypoints.addAt(minecraft, Waypoints.nextName(), (int) Math.floor(hit[0]), (int) hit[1] + 1, (int) Math.floor(hit[2]));
				if (w != null && minecraft.gui != null) minecraft.gui.hud.setOverlayMessage(Component.translatable("nitrogenium.waypoint.added", w.name), false);
			}
			dragging = true;
			home = false;
			speedX = speedZ = 0;
			dragged = System.nanoTime();
		} else {
			turning = true;
		}
		return true;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
		if (super.mouseDragged(click, dx, dy)) return true;
		if (turning) {
			toYaw += (float) (dx * 0.45);
			tilt((float) (dy * 0.35));
			return true;
		}
		if (!dragging) return false;
		// the ground stays under the finger
		double one = 2 * Math.tan(Math.toRadians(25)) * distance / height, deep = one / Math.max(0.35, Math.sin(Math.toRadians(pitch)));
		double a = Math.toRadians(yaw), sin = Math.sin(a), cos = Math.cos(a);
		double mx = dx * one * cos - dy * deep * sin, mz = dx * one * sin + dy * deep * cos;
		toX += mx;
		toZ += mz;
		long now = System.nanoTime();
		double seconds = Math.max(1e-3, (now - dragged) / 1e9);
		dragged = now;
		speedX = speedX * 0.5 + mx / seconds * 0.5;
		speedZ = speedZ * 0.5 + mz / seconds * 0.5;
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent click) {
		if (System.nanoTime() - dragged > 80_000_000L) speedX = speedZ = 0;
		dragging = turning = false;
		return super.mouseReleased(click);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double across, double up) {
		if (up != 0) zoom((float) Math.pow(1.22, -Math.signum(up)));
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent input) {
		int key = input.input();
		double step = distance * 0.12, a = Math.toRadians(yaw);
		if (WaypointKeys.isMapKey(input)) onClose();
		else if (key == InputConstants.KEY_W || input.isUp()) go(-Math.sin(a) * step, Math.cos(a) * step);
		else if (key == InputConstants.KEY_S || input.isDown()) go(Math.sin(a) * step, -Math.cos(a) * step);
		else if (key == InputConstants.KEY_A || input.isLeft()) go(Math.cos(a) * step, Math.sin(a) * step);
		else if (key == InputConstants.KEY_D || input.isRight()) go(-Math.cos(a) * step, -Math.sin(a) * step);
		else if (key == InputConstants.KEY_Q) toYaw -= 15f;
		else if (key == InputConstants.KEY_E) toYaw += 15f;
		else if (key == InputConstants.KEY_R) tilt(8f);
		else if (key == InputConstants.KEY_F) tilt(-8f);
		else if (key == InputConstants.KEY_EQUALS || key == InputConstants.KEY_ADD) zoom(1 / 1.4f);
		else if (key == InputConstants.KEY_MINUS || key == 86 /* minus of the number pad */) zoom(1.4f);
		else if (key == InputConstants.KEY_C) home();
		else return super.keyPressed(input);
		return true;
	}

	private void go(double dx, double dz) {
		home = false;
		speedX = speedZ = 0;
		toX += dx;
		toZ += dz;
	}

	/** Back into the player's head; at once if asked twice. */
	@Override
	public void onClose() {
		if (leaving || flight < 0.05f) minecraft.gui.setScreen(parent);
		leaving = true;
	}

	@Override
	public void removed() {
		super.removed();
		keptPitch = toPitch;
		keptDistance = toDistance;
		FarView.MAP.close();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	/** Whether nothing of the real world can be seen behind the map: then it need not be drawn. */
	public static boolean covers(Minecraft client) {
		return client.gui.screen() instanceof FarScreen f && (f.flight > 0.14f);
	}

	/** For tests: puts the camera somewhere at once. */
	public void look(double x, double z, float yaw, float pitch, float distance) {
		this.x = toX = x;
		this.z = toZ = z;
		this.yaw = toYaw = yaw;
		this.pitch = toPitch = pitch;
		this.distance = toDistance = distance;
		started = true;
		flight = 1f;
	}

	public static String state() {
		return Nodes.state(Nodes.MAP);
	}

	public static boolean settled() {
		return Nodes.settled(Nodes.MAP);
	}

	/** For tests: how far the flight has come, and where the camera is above the ground. */
	public static float flight() {
		return Minecraft.getInstance().gui.screen() instanceof FarScreen f ? f.flight : 0f;
	}

	public static String where() {
		if (!(Minecraft.getInstance().gui.screen() instanceof FarScreen f)) return "closed";
		return String.format(java.util.Locale.ROOT, "%.2f: %.1f %.1f %.1f, ground %d, near %.2f, lift %.1f, %s", f.flight, f.eye.x, f.eye.y, f.eye.z, Nodes.ground(f.eye.x, f.eye.z, -999), f.eye.near, f.lift, f.covered ? "from above" : "from the eyes");
	}
}
