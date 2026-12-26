package dev.nitrogenium.far;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.Faults;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector4f;

/** The minimap as a model: the land around the player, seen from above at a slant, as a round picture. Render thread. */
public final class FarDisc {
	/** Pictures a second: between them the last one is shown. */
	private static final int RATE = 60, RATE_PHONE = 30;
	private static final float FOV = 36f;

	private static final FarView.Eye EYE = new FarView.Eye();
	private static final Vector3f SUN = new Vector3f();
	private static final float[] LIGHT = new float[9];
	private static final int[] SKY = new int[2];
	private static final Vector4f AT = new Vector4f();
	private static long made;
	private static double px, py, pz, height = Double.NaN;
	private static int size;
	private static boolean failed, there;

	private FarDisc() {
	}

	/** Whether the land can be shown like this here: under a roof of bedrock there is nothing to look at from above. */
	public static boolean possible() {
		Far.World w = Far.world();
		return !failed && w != null && w.ready() && !w.roof && !(Minecraft.getInstance().screen instanceof FarScreen);
	}

	/**
	 * Draws the picture if it is time for a new one.
	 *
	 * @param points how wide it is on the screen; @param radius blocks from the middle to the edge; @param yaw what points up
	 * @return its name, or null if there is none
	 */
	public static ResourceLocation draw(Vec3 player, int points, float radius, float yaw) {
		Far.World w = Far.world();
		if (w == null) return null;
		long now = System.nanoTime();
		if (there && points == size && now - made < 1_000_000_000L / (Far.android() ? RATE_PHONE : RATE)) return FarView.SMALL.id;
		float dt = Math.min(0.5f, (now - made) / 1e9f);
		made = now;
		size = points;
		try {
			// jumps and steps do not shake the map
			height = Double.isNaN(height) || Math.abs(height - player.y) > 40 ? player.y : height + (player.y - height) * (1 - Math.exp(-6 * dt));
			px = player.x;
			py = height;
			pz = player.z;
			float tilt = NitrogeniumConfig.get().minimapTilt, away = radius / (float) Math.tan(Math.toRadians(FOV / 2));
			double yr = Math.toRadians(yaw), pr = Math.toRadians(tilt);
			EYE.yaw = yaw;
			EYE.pitch = tilt;
			EYE.fov = FOV;
			EYE.x = px + Math.sin(yr) * Math.cos(pr) * away;
			EYE.y = py + Math.sin(pr) * away;
			EYE.z = pz - Math.cos(yr) * Math.cos(pr) * away;
			// a mountain behind the player: the camera goes over it
			int land = Nodes.ground(EYE.x, EYE.z, Integer.MIN_VALUE);
			if (land != Integer.MIN_VALUE && EYE.y < land + 6) EYE.y = land + 6;
			EYE.near = Math.max(1f, away * 0.04f);
			EYE.far = away + radius * 4.5f;
			FarView.light(w.level, SUN, LIGHT, SKY);
			there = FarView.SMALL.draw(w, EYE, points, points, SUN, LIGHT, px, py, pz, radius);
		} catch (Throwable t) {
			failed = true;
			there = false;
			Nitrogenium.LOGGER.error("[Nitrogenium] The 3D minimap is switched off", t);
			Faults.report("minimap3d");
		}
		return there ? FarView.SMALL.id : null;
	}

	/** Where a place is in the last picture: -1 to 1 to the right and down; false if it is behind the camera. */
	public static boolean project(double x, double y, double z, float[] to) {
		FarView.SMALL.all.transform(AT.set((float) (x - EYE.x), (float) (y - EYE.y), (float) (z - EYE.z), 1f));
		if (AT.w < 0.05f) return false;
		to[0] = AT.x / AT.w;
		to[1] = -AT.y / AT.w;
		return true;
	}

	/** What points up in the last picture. */
	public static float yaw() {
		return EYE.yaw;
	}

	/** It is no longer shown. */
	public static void close() {
		if (!there) return;
		there = false;
		height = Double.NaN;
		FarView.SMALL.close();
	}

	public static String state() {
		return there ? Nodes.state(Nodes.SMALL) : "off";
	}
}
