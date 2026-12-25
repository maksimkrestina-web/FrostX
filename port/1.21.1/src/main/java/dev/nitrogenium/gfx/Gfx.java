package dev.nitrogenium.gfx;

import com.mojang.blaze3d.platform.GlStateManager;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL31;

/**
 * What the far land and the effects need from the graphics card, in few words: {@link Pic}, {@link Buf}, {@link Paint}, {@link Pass}.
 * In this version of the game with OpenGL itself: it has nothing of its own for that. Render thread.
 */
public final class Gfx {
	private static int align;

	private Gfx() {
	}

	/** Numbers for shaders have to begin at a multiple of this. */
	public static int align() {
		if (align == 0) align = Math.max(16, GL11.glGetInteger(GL31.GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT));
		return align;
	}

	/** Blocks to the farthest thing the game's own depth can tell from the sky; the nearest is always at 0.05. */
	public static float farPlane() {
		return Minecraft.getInstance().gameRenderer.getDepthFar();
	}

	/** Known to the game, so it binds its own again when it wants to. */
	static void bind(int texture) {
		GlStateManager._bindTexture(texture);
	}

	/** Bytes one after the other. */
	static void plainRows() {
		GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
		GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
		GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
		GL11.glPixelStorei(GL12.GL_UNPACK_SKIP_IMAGES, 0);
		GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
	}
}
