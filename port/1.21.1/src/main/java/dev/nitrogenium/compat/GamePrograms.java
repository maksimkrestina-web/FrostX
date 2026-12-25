package dev.nitrogenium.compat;

import dev.nitrogenium.render.post.GlStateCache;
import net.minecraft.client.Minecraft;

/** The game's compiled shaders, as far as the built-in lighting has to know how the game keeps them. */
public final class GamePrograms {
	/** Whether solid and see-through things are drawn in one render pass that stays open in between. */
	public static final boolean ONE_PASS = false;

	private GamePrograms() {
	}

	/** The game does not draw with OpenGL. */
	public static boolean absent() {
		return false;
	}

	/** Lines for the top of every shader with our code in it. */
	public static String defines() {
		return "";
	}

	/** Compiles all shaders again. */
	public static void forget() {
		Minecraft client = Minecraft.getInstance();
		client.gameRenderer.reloadShaders(client.getResourceManager());
		dev.nitrogenium.gfx.Paint.forget();
		GlStateCache.afterPasses(); // the ones the game thinks are bound are gone
	}

	/** Once after the game has compiled its shaders without asking for our code. */
	public static boolean replaced() {
		return false;
	}

	/** Name of one of our uniforms in a finished program of the game. */
	public static String linkedName(String uniform) {
		return uniform;
	}
}
