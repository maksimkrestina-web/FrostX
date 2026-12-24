package dev.nitrogenium.render.terrain;

import net.minecraft.client.renderer.block.BlockAndTintGetter;

/**
 * The section a worker thread is building. A BufferBuilder created during the build keeps a
 * reference, so per-quad tagging needs no thread-local lookups.
 */
public final class SectionContext {
	private static final ThreadLocal<SectionContext> CURRENT = new ThreadLocal<>();

	public final BlockAndTintGetter world;
	public final int ox, oy, oz;
	public final boolean tags, colors;

	private SectionContext(BlockAndTintGetter world, int ox, int oy, int oz, boolean tags, boolean colors) {
		this.world = world;
		this.ox = ox;
		this.oy = oy;
		this.oz = oz;
		this.tags = tags;
		this.colors = colors;
	}

	public static void begin(BlockAndTintGetter world, int ox, int oy, int oz) {
		boolean tags = dev.nitrogenium.render.light.Lighting.running();
		boolean colors = tags && BlockLightColors.enabled;
		CURRENT.set(tags ? new SectionContext(world, ox, oy, oz, true, colors) : null);
	}

	public static void end() {
		CURRENT.remove();
	}

	public static SectionContext current() {
		return CURRENT.get();
	}
}
