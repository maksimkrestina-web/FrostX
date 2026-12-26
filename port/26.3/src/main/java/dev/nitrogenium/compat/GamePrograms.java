package dev.nitrogenium.compat;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.api.SpvModule;
import dev.nitrogenium.gfx.Paint;
import dev.nitrogenium.render.post.GlStateCache;
import dev.nitrogenium.terrain.Terrain;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The game's compiled shaders, as far as the built-in lighting has to know how the game keeps them.
 * <p>
 * Since 26.3 every shader goes through SPIR-V: the game reads the names of its uniforms there, compares them with
 * what the pipeline declares, and hands OpenGL a program in which every uniform is called after its set and binding.
 * Ours are taken out of that comparison and get fixed bindings, so their names in the program are known.
 */
public final class GamePrograms {
	/** Whether solid and see-through things are drawn in one render pass that stays open in between. */
	public static final boolean ONE_PASS = true;

	/** Uniforms our code brings into the game's shaders; the place in this list decides the binding. */
	private static final String[] OURS = {"NitroFrame", "nitroSkyView", "nitroLightTable", "nitroShadowTest", "nitroShadowMap",
			"nitroCloudShadow", "nitroNoise", "nitroScene", "nitroDepth", "nitroClouds"};
	/** Far above the bindings the game gives its own, which it counts from 0. */
	private static final int FIRST = 80;

	/** Render thread: a shader the game is about to draw with is being compiled. The ones prepared in the background stay plain. */
	public static volatile boolean compiling;
	private static PipelineCache seen;

	private GamePrograms() {
	}

	/** The game does not draw with OpenGL. False as long as that is not known. */
	public static boolean absent() {
		return GlContext.absent();
	}

	/** Lines for the top of every shader with our code in it. */
	public static String defines() {
		return "#define NITRO_AT(n) layout(location = n)\n#define NITRO_REVERSED_DEPTH\n"
				+ (GlContext.available() && DepthConvention.zeroToOne() ? "#define NITRO_ZERO_TO_ONE\n" : "");
	}

	/** All shaders are compiled again when they are next used. */
	public static void forget() {
		Terrain.shadersChanged();
		Paint.forget();
		if (RenderSystem.currentPipelineCache == null) return;
		RenderSystem.currentPipelineCache.clear();
		if (!GlContext.available()) return;
		try {
			GlStateCache.invalidateProgram(); // the bound one is gone
		} catch (IllegalAccessException e) {
			org.lwjgl.opengl.GL20.glUseProgram(0);
		}
	}

	/** Once after the game has compiled its shaders without asking for our code (start, resource packs). */
	public static boolean replaced() {
		PipelineCache now = RenderSystem.currentPipelineCache;
		if (now == seen) return false;
		seen = now;
		return true;
	}

	/** Name of one of our uniforms in a finished program of the game. */
	public static String linkedName(String uniform) {
		return String.format(Locale.ROOT, "_uniform_00_%02d", FIRST + slot(uniform));
	}

	private static int slot(String name) {
		if (name == null || !name.startsWith("itro", 1)) return -1;
		for (int i = 0; i < OURS.length; i++) if (OURS[i].equals(name)) return i;
		return -1;
	}

	/** Gives our uniforms of a compiled stage their places and returns the game's own. */
	public static List<SpvModule.Reflection.Descriptor> separate(List<SpvModule.Reflection.Descriptor> all) {
		List<SpvModule.Reflection.Descriptor> own = null;
		for (int i = 0; i < all.size(); i++) {
			SpvModule.Reflection.Descriptor d = all.get(i);
			int slot = slot(d.name());
			if (slot >= 0) {
				if (own == null) own = new ArrayList<>(all.subList(0, i));
				d.descriptorSetIndex(0);
				d.binding(FIRST + slot);
			} else if (own != null) {
				own.add(d);
			}
		}
		return own == null ? all : own;
	}
}
