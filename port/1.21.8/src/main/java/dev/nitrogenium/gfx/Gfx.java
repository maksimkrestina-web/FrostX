package dev.nitrogenium.gfx;

import com.mojang.blaze3d.systems.RenderSystem;

/**
 * What the far land and the effects need from the graphics card, in few words: {@link Pic}, {@link Buf}, {@link Paint}, {@link Pass}.
 * The classes of this package are the only ones of it that know how a version of the game talks to the card; everything else is the
 * same in all of them. Render thread.
 */
public final class Gfx {
	private Gfx() {
	}

	/** Numbers for shaders have to begin at a multiple of this. */
	public static int align() {
		return Math.max(16, RenderSystem.getDevice().getUniformOffsetAlignment());
	}
}
