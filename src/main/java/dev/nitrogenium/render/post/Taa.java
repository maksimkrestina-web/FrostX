package dev.nitrogenium.render.post;

import net.minecraft.client.MinecraftClient;
import org.joml.Matrix4f;

/** Temporal anti-aliasing state: Halton jitter per frame. */
public final class Taa {
	private static int frame;
	public static boolean inHand;
	private static float jx, jy;

	private Taa() {
	}

	public static boolean active() {
		ShaderSettings s = PostProcessor.settings();
		// with render scale below 100 % the hand cannot be told apart from the world: no TAA then
		return PostProcessor.active() && s.taa && !dev.nitrogenium.render.scale.RenderScaler.isActive()
				&& dev.nitrogenium.render.scale.RenderScaler.wantedScale() >= 0.999;
	}

	/** Advances the jitter; called once per frame before the world is drawn. */
	public static void nextFrame() {
		// renderHand can be cancelled after its HEAD hook set this (zoom hides the hand), so the
		// RETURN hook never ran: start every frame outside the hand
		inHand = false;
		frame = (frame + 1) & 7;
		jx = halton(frame + 1, 2) - 0.5f;
		jy = halton(frame + 1, 3) - 0.5f;
	}

	public static float jitterX() {
		return jx;
	}

	public static float jitterY() {
		return jy;
	}

	public static Matrix4f jitter(Matrix4f m) {
		if (!active()) return m;
		var w = MinecraftClient.getInstance().getWindow();
		int fw = Math.max(1, w.getFramebufferWidth()), fh = Math.max(1, w.getFramebufferHeight());
		// shifts the image by (jx, jy) pixels: clip.x += m20 * z, and ndc.x = clip.x / -z
		// vanilla builds a new projection matrix on every call, so it can be jittered in place
		m.m20(m.m20() - jx * 2f / fw);
		m.m21(m.m21() - jy * 2f / fh);
		return m;
	}

	private static float halton(int i, int b) {
		float f = 1f, r = 0f;
		while (i > 0) {
			f /= b;
			r += f * (i % b);
			i /= b;
		}
		return r;
	}
}
