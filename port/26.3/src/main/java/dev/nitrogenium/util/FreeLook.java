package dev.nitrogenium.util;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;

/**
 * Free look: while active the camera orbits the player in third person and the mouse (or touch
 * drag) turns only the camera, so you can look around while walking or flying straight.
 * <p>
 * Releasing it does not snap: the camera glides back to where the player looks (exponential
 * approach on the shortest way round, about a fifth of a second) and only then hands control back.
 * The perspective is put back only if it is still the one free look chose; if the player pressed
 * F5 in the meantime, their choice stays. The mouse wheel moves the camera closer or further away.
 * Leaving the world, death or a camera change end it at
 * once.
 */
public final class FreeLook {
	private static final float RETURN_SPEED = 18f;
	private static boolean active;
	private static boolean returning;
	private static float yaw;
	private static float pitch;
	private static CameraType previous = CameraType.FIRST_PERSON;
	/** The perspective free look switched to, or null if it did not switch. */
	private static CameraType switchedTo;
	private static long lastNanos;
	/** Camera distance chosen with the wheel, relative to the game's. */
	private static float distance = 1f, shownDistance = 1f;

	private FreeLook() {
	}

	/** Per frame, render thread. */
	static void update(Minecraft client, boolean want) {
		Entity cam = client.getCameraEntity();
		long now = System.nanoTime();
		float dt = lastNanos == 0 ? 0f : Math.min(0.1f, (now - lastNanos) / 1e9f);
		lastNanos = now;
		if (cam == null) {
			if (active || returning) end(client);
			return;
		}
		if (active && cam instanceof net.minecraft.world.entity.LivingEntity living && living.isDeadOrDying()) {
			end(client);
			return;
		}
		shownDistance += ((active ? distance : 1f) - shownDistance) * (1f - (float) Math.exp(-14f * dt));
		if (want && !active) {
			if (!returning) {
				distance = shownDistance = 1f;
				yaw = cam.getYRot();
				pitch = cam.getXRot();
				previous = client.options.getCameraType();
				switchedTo = null;
				if (previous.isFirstPerson()) {
					switchedTo = CameraType.THIRD_PERSON_BACK;
					client.options.setCameraType(switchedTo);
				}
			}
			active = true;
			returning = false;
		} else if (!want && active) {
			active = false;
			returning = true;
		}
		if (returning) {
			float k = 1f - (float) Math.exp(-RETURN_SPEED * dt);
			float dy = Mth.wrapDegrees(cam.getYRot() - yaw);
			float dp = cam.getXRot() - pitch;
			yaw += dy * k;
			pitch += dp * k;
			if (Math.abs(dy) < 0.5f && Math.abs(dp) < 0.5f) end(client);
		}
	}

	/** Ends free look at once and restores the perspective if the player did not change it. */
	private static void end(Minecraft client) {
		active = false;
		returning = false;
		if (switchedTo != null && client.options.getCameraType() == switchedTo) client.options.setCameraType(previous);
		switchedTo = null;
	}

	/** Leaving the world: no free look state carried over. */
	public static void reset(Minecraft client) {
		if (active || returning) end(client);
		lastNanos = 0;
	}

	/** True while the mouse turns only the camera. */
	public static boolean isActive() {
		return active;
	}

	/** True while the camera uses the free-look angles (active or gliding back). */
	public static boolean overridesCamera() {
		return active || returning;
	}

	/** Mouse wheel during free look; true when used. */
	public static boolean onScroll(double amount) {
		if (!active || amount == 0) return false;
		distance = Math.max(0.5f, Math.min(6f, distance * (amount > 0 ? 0.85f : 1.18f)));
		return true;
	}

	/** Factor for the third-person camera distance. */
	public static float distance() {
		return overridesCamera() ? shownDistance : 1f;
	}

	public static float yaw() {
		return yaw;
	}

	public static float pitch() {
		return pitch;
	}

	/** Same scaling as {@code Entity.changeLookDirection}. */
	public static void turn(double dx, double dy) {
		yaw += (float) dx * 0.15f;
		pitch = Math.max(-90f, Math.min(90f, pitch + (float) dy * 0.15f));
	}
}
