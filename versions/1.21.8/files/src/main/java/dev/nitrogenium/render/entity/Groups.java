package dev.nitrogenium.render.entity;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;

/**
 * Creatures that look alike are drawn together. The game sends what it has written to the graphics card as soon as the next
 * piece looks different ({@link RenderType}), so a meadow full of animals is hundreds of draw commands. Here every look
 * keeps a buffer of its own open until all creatures are written. The game's later versions do the same.
 * <p>
 * The pieces of one creature stay in their order, a villager's coat above its shirt: the next piece only joins a buffer that
 * is drawn after the one before. Shadows lie on the ground and are drawn after everything. Render thread only.
 */
public final class Groups {
	/** The game's own source of buffers, as {@link dev.nitrogenium.mixin.render.entity.BufferSourceMixin} extends it. */
	public interface Source {
		/** Draws what was written the game's way. */
		void nitrogenium$draw(RenderType type, BufferBuilder written);
	}

	private static final int MOST = 128, SIZE = 1 << 14;

	/** In the order they are drawn. */
	private static final RenderType[] TYPES = new RenderType[MOST];
	private static final BufferBuilder[] WRITTEN = new BufferBuilder[MOST];
	private static final ByteBufferBuilder[] MEMORY = new ByteBufferBuilder[MOST];
	private static int count, drawn;
	/** Where the last piece of this creature went. */
	private static int at;

	private static RenderType shadow;
	private static BufferBuilder shadows;
	private static ByteBufferBuilder shadowMemory;

	/** Whose creatures are being collected. */
	private static Object open;

	private Groups() {
	}

	/** Of the shadows under creatures. */
	public static void shadow(RenderType type) {
		shadow = type;
	}

	/** The game is about to write a creature of the world. */
	public static void creature(MultiBufferSource.BufferSource source) {
		if (open != source) {
			if (open != null) finish();
			// other mods bring sources of their own, which do this already
			if (source.getClass() != MultiBufferSource.BufferSource.class || !NitrogeniumConfig.get().entityCulling) return;
			source.endLastBatch();
			open = source;
		}
		at = 0;
	}

	public static boolean collects(Object source) {
		return open == source;
	}

	/** The buffer for the next piece, or null if there is none it may join. */
	public static VertexConsumer find(RenderType type) {
		for (int i = at; i < count; i++) {
			if (TYPES[i] == type && type.canConsolidateConsecutiveGeometry()) {
				at = i;
				return WRITTEN[i];
			}
		}
		return type == shadow ? shadows : null;
	}

	/** A new buffer for the next piece. */
	public static VertexConsumer add(RenderType type) {
		if (type == shadow) {
			if (shadowMemory == null) shadowMemory = new ByteBufferBuilder(SIZE);
			return shadows = new BufferBuilder(shadowMemory, type.mode(), type.format());
		}
		if (count == MOST) draw();
		int i = count;
		if (MEMORY[i] == null) MEMORY[i] = new ByteBufferBuilder(SIZE);
		BufferBuilder b = new BufferBuilder(MEMORY[i], type.mode(), type.format());
		TYPES[i] = type;
		WRITTEN[i] = b;
		at = i;
		count++;
		return b;
	}

	/** All creatures are written, or somebody wants to see them now. */
	public static void finish() {
		draw();
		open = null;
	}

	/** How many buffers were drawn at once the last time (diagnostics). */
	public static int drawn() {
		return drawn;
	}

	private static void draw() {
		Source to = (Source) open;
		int n = count;
		count = at = 0;
		drawn = shadows == null ? n : n + 1;
		for (int i = 0; i < n; i++) {
			RenderType type = TYPES[i];
			BufferBuilder written = WRITTEN[i];
			TYPES[i] = null;
			WRITTEN[i] = null;
			to.nitrogenium$draw(type, written);
		}
		BufferBuilder last = shadows;
		shadows = null;
		if (last != null) to.nitrogenium$draw(shadow, last);
	}
}
