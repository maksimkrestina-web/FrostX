package dev.nitrogenium.render.light;

import net.minecraft.client.Minecraft;

/**
 * Your own shadow in first person. Vanilla skips the camera entity in first person, so the game is
 * told to draw it anyway, but {@link #OFFSET} blocks above the camera where it can never be seen.
 * The entity capture moves those vertices back down, so the player model ends up only in the
 * shadow map.
 */
public final class OwnShadow {
	public static final float OFFSET = 100_000f;

	private OwnShadow() {
	}

	public static boolean wanted(Minecraft client) {
		LightSettings s = Lighting.settings();
		return EntityCapture.wanted() && s.ownShadow
				&& client.gameRenderer != null && !client.gameRenderer.getMainCamera().isDetached();
	}
}
