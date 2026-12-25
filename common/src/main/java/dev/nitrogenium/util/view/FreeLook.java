package dev.nitrogenium.util.view;

import dev.nitrogenium.util.Ui;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * Looking around while one goes on straight ahead: the camera leaves the head and circles the player, the mouse turns only it, the
 * wheel brings it nearer. When it is let go it glides back the short way and gives the view back as it was, unless the player has
 * chosen another in the meantime.
 */
public final class FreeLook {
	private static final float BACK = 16f;
	private static boolean active, returns;
	private static float yaw, pitch;
	/** Distance the wheel has chosen, as a part of the game's, and the one on its way there. */
	private static float distance = 1f, near = 1f;
	private static CameraType before = CameraType.FIRST_PERSON;
	/** The view this has switched to, null if it did not. */
	private static CameraType switched;
	private static long last;

	private FreeLook() {
	}

	/** Render thread, every frame. */
	static void update(Minecraft client, boolean want) {
		Entity eye = client.getCameraEntity();
		long now = System.nanoTime();
		float dt = last == 0 ? 0f : Math.min(0.1f, (now - last) / 1e9f);
		last = now;
		if (eye == null || active && eye instanceof LivingEntity l && l.isDeadOrDying()) {
			end(client);
			return;
		}
		near += ((active ? distance : 1f) - near) * (1f - (float) Math.exp(-12f * dt));
		if (want && !active) begin(client, eye);
		else if (!want && active) {
			active = false;
			returns = true;
		}
		if (!returns) return;
		float k = 1f - (float) Math.exp(-BACK * dt), dy = Mth.wrapDegrees(eye.getYRot() - yaw), dp = eye.getXRot() - pitch;
		yaw += dy * k;
		pitch += dp * k;
		if (Math.abs(dy) < 0.4f && Math.abs(dp) < 0.4f && Math.abs(near - 1f) < 0.05f) end(client);
	}

	private static void begin(Minecraft client, Entity eye) {
		active = true;
		// taken up again on its way back: it goes on from there
		if (returns) {
			returns = false;
			return;
		}
		distance = near = 1f;
		yaw = eye.getYRot();
		pitch = eye.getXRot();
		before = client.options.getCameraType();
		switched = null;
		if (before.isFirstPerson()) client.options.setCameraType(switched = CameraType.THIRD_PERSON_BACK);
	}

	private static void end(Minecraft client) {
		if (!active && !returns) return;
		active = returns = false;
		if (switched != null && client.options.getCameraType() == switched) client.options.setCameraType(before);
		switched = null;
	}

	/** Leaving the world. */
	public static void reset(Minecraft client) {
		end(client);
		last = 0;
	}

	/** The mouse turns only the camera. */
	public static boolean isActive() {
		return active;
	}

	/** The camera has angles of its own, also on its way back. */
	public static boolean overridesCamera() {
		return active || returns;
	}

	/** The wheel; true if it was meant for this. */
	public static boolean onScroll(double amount) {
		if (!active || amount == 0) return false;
		distance = Math.max(0.4f, Math.min(6f, distance * (amount > 0 ? 0.85f : 1.18f)));
		return true;
	}

	/** Part of the game's distance between player and camera. */
	public static float distance() {
		return overridesCamera() ? near : 1f;
	}

	public static float yaw() {
		return yaw;
	}

	public static float pitch() {
		return pitch;
	}

	/** As far as the game itself would turn. */
	public static void turn(double dx, double dy) {
		yaw += (float) dx * 0.15f;
		pitch = Math.clamp(pitch + (float) dy * 0.15f, -90f, 90f);
	}
}
