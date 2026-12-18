package dev.nitrogenium.render.post;

import net.minecraft.client.MinecraftClient;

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

	public static boolean wanted(MinecraftClient client) {
		ShaderSettings s = PostProcessor.settings();
		return PostProcessor.active() && s.shadows && s.entityShadows && s.ownShadow
				&& client.gameRenderer != null && !client.gameRenderer.getCamera().isThirdPerson();
	}
}
