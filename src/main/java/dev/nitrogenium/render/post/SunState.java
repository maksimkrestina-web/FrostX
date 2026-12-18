package dev.nitrogenium.render.post;

import net.minecraft.client.MinecraftClient;
import org.joml.Vector3f;

/**
 * Where the sun (or, at night, the moon) is, computed once per frame before the world is drawn.
 * Shared by the terrain shader (through spare bytes of the Globals uniform block) and the post chain.
 */
public final class SunState {
	/** Unit vector towards the light, world space. */
	public static final Vector3f DIR = new Vector3f(0, 1, 0);
	/** 0..1: elevation fade, rain, dimension. */
	public static float strength;
	public static boolean moon;

	private SunState() {
	}

	public static void update(MinecraftClient client) {
		strength = 0f;
		moon = false;
		var world = client.world;
		if (world == null || world.getRegistryKey() != net.minecraft.world.World.OVERWORLD) return;
		long time = world.getTimeOfDay();
		double f = ((time / 24000.0) - 0.25) % 1.0;
		if (f < 0) f += 1.0;
		double d = 0.5 - Math.cos(f * Math.PI) / 2.0;
		double angle = (f * 2.0 + d) / 3.0 * Math.PI * 2.0;
		float dx = (float) -Math.sin(angle), dy = (float) Math.cos(angle);
		float s = 1f;
		if (dy < -0.02f) {
			dx = -dx;
			dy = -dy;
			s = 0.25f;
			moon = true;
		}
		s *= smooth(-0.04f, 0.12f, dy);
		s *= 1f - world.getRainGradient(1f) * 0.85f;
		DIR.set(dx, dy, 0.08f).normalize();
		strength = Math.max(0f, s);
	}

	static float smooth(float a, float b, float x) {
		float t = Math.max(0f, Math.min(1f, (x - a) / (b - a)));
		return t * t * (3f - 2f * t);
	}

	/** Packed for the shader: x = dir.x * strength (+4 for the moon), y = dir.y * strength. */
	public static float packedX() {
		return DIR.x * strength + (moon ? 4f : 0f);
	}

	public static float packedY() {
		return DIR.y * strength;
	}
}
