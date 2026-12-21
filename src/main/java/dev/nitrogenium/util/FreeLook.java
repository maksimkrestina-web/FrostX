package dev.nitrogenium.util;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.Perspective;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;

/**
 * Free look: while active the camera orbits the player in third person and the mouse (or touch
 * drag) turns only the camera, so you can look around while walking or flying straight.
 * <p>
 * Releasing it does not snap: the camera glides back to where the player looks (exponential
 * approach on the shortest way round, about a fifth of a second) and only then hands control back.
 * The perspective is put back only if it is still the one free look chose; if the player pressed
 * F5 in the meantime, their choice stays. Leaving the world, death or a camera change end it at
 * once.
 */
public final class FreeLook {
	private static final float RETURN_SPEED = 18f;
	private static boolean active;
	private static boolean returning;
	private static float yaw;
	private static float pitch;
	private static Perspective previous = Perspective.FIRST_PERSON;
	/** The perspective free look switched to, or null if it did not switch. */
	private static Perspective switchedTo;
	private static long lastNanos;

	private FreeLook() {
	}

	/** Per frame, render thread. */
	static void update(MinecraftClient client, boolean want) {
		Entity cam = client.getCameraEntity();
		long now = System.nanoTime();
		float dt = lastNanos == 0 ? 0f : Math.min(0.1f, (now - lastNanos) / 1e9f);
		lastNanos = now;
		if (cam == null) {
			if (active || returning) end(client);
			return;
		}
		if (want && !active) {
			if (!returning) {
				yaw = cam.getYaw();
				pitch = cam.getPitch();
				previous = client.options.getPerspective();
				switchedTo = null;
				if (previous.isFirstPerson()) {
					switchedTo = Perspective.THIRD_PERSON_BACK;
					client.options.setPerspective(switchedTo);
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
			float dy = MathHelper.wrapDegrees(cam.getYaw() - yaw);
			float dp = cam.getPitch() - pitch;
			yaw += dy * k;
			pitch += dp * k;
			if (Math.abs(dy) < 0.5f && Math.abs(dp) < 0.5f) end(client);
		}
	}

	/** Ends free look at once and restores the perspective if the player did not change it. */
	private static void end(MinecraftClient client) {
		active = false;
		returning = false;
		if (switchedTo != null && client.options.getPerspective() == switchedTo) client.options.setPerspective(previous);
		switchedTo = null;
	}

	/** Leaving the world: no free look state carried over. */
	public static void reset(MinecraftClient client) {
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
