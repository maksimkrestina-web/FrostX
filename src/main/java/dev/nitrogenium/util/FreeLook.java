package dev.nitrogenium.util;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.Perspective;
import net.minecraft.entity.Entity;

/**
 * Free look: while active the camera orbits the player in third person and the mouse (or touch
 * drag) turns only the camera, so you can look around while walking or flying straight.
 */
public final class FreeLook {
	private static boolean active;
	private static float yaw;
	private static float pitch;
	private static Perspective previous = Perspective.FIRST_PERSON;

	private FreeLook() {
	}

	/** Per frame, render thread. */
	static void update(MinecraftClient client, boolean want) {
		Entity cam = client.getCameraEntity();
		if (want && cam != null && !active) {
			active = true;
			yaw = cam.getYaw();
			pitch = cam.getPitch();
			previous = client.options.getPerspective();
			if (previous.isFirstPerson()) client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
		} else if ((!want || cam == null) && active) {
			active = false;
			client.options.setPerspective(previous);
		}
	}

	public static boolean isActive() {
		return active;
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
