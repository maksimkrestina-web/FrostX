package dev.nitrogenium.terrain;

import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.nitrogenium.engine.Engine;
import dev.nitrogenium.engine.Format;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;

/** Draws the engine's layers where the game would draw its own: same pass, same states, same shaders. */
final class TerrainPass implements Engine.Programs {
	static final ChunkSectionLayer[] LAYERS = ChunkSectionLayer.values();

	private final Format[] formats;
	private final Pipelines pipelines = new Pipelines();
	private RenderPass pass;
	private RenderPipeline game;

	TerrainPass(Format[] formats) {
		this.formats = formats;
	}

	/** The game's shaders were loaded again. */
	void forget() {
		pipelines.forget();
	}

	void close() {
		forget();
	}

	void draw(Engine engine, ChunkSectionLayer layer, RenderPass pass, RenderPipeline game) {
		if (!engine.any(layer.ordinal())) return;
		this.pass = pass;
		this.game = game;
		engine.into(pass);
		try {
			engine.draw(layer.ordinal(), this);
		} finally {
			engine.into(null);
			this.pass = null;
			this.game = null;
		}
	}

	@Override
	public int use(int layer, boolean fading) {
		pass.setPipeline(pipelines.get(game, formats[layer], fading, pass.activeSubpass()));
		return fading ? 1 : -1;
	}
}
