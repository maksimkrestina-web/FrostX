package dev.nitrogenium.compat;

import com.mojang.blaze3d.systems.RenderSystem;

/** The game's compiled shaders, as far as the built-in lighting has to know how the game keeps them. */
public final class GamePrograms {
	/** Whether solid and see-through things are drawn in one render pass that stays open in between. */
	public static final boolean ONE_PASS = false;

	private GamePrograms() {
	}

	/** The game does not draw with OpenGL. False as long as that is not known. */
	public static boolean absent() {
		return GlContext.absent();
	}

	/** Lines for the top of every shader with our code in it. */
	public static String defines() {
		return "#define NITRO_REVERSED_DEPTH\n" + (GlContext.available() && DepthConvention.zeroToOne() ? "#define NITRO_ZERO_TO_ONE\n" : "");
	}

	/** All shaders are compiled again when they are next used. */
	public static void forget() {
		RenderSystem.getDevice().clearPipelineCache();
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
