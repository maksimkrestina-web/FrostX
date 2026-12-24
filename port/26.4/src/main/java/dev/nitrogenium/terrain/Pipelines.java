package dev.nitrogenium.terrain;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import dev.nitrogenium.engine.Format;
import dev.nitrogenium.render.light.Lighting;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The game's pipelines for blocks, with the engine's vertices in them. Made when they are first needed. */
final class Pipelines {
	private static final Identifier OURS = Identifier.fromNamespaceAndPath("nitrogenium", "core/terrain");
	private static final BindGroupLayout FADES = BindGroupLayout.builder().withUniform("NeFade", UniformType.UNIFORM_BUFFER).build();

	private record Key(RenderPipeline game, Format format, boolean fading, RenderPassLayout.Subpass into) {
	}

	private final Map<Key, CompiledRenderPipeline> made = new HashMap<>();
	private PipelineCache cache;

	/** The game's shaders were loaded again. */
	void forget() {
		for (CompiledRenderPipeline p : made.values()) p.close();
		made.clear();
	}

	CompiledRenderPipeline get(RenderPipeline game, Format format, boolean fading, RenderPassLayout.Subpass into) {
		if (cache != RenderSystem.currentPipelineCache) {
			forget();
			cache = RenderSystem.currentPipelineCache;
		}
		return made.computeIfAbsent(new Key(game, format, fading, into), Pipelines::make);
	}

	private static CompiledRenderPipeline make(Key k) {
		RenderPipeline game = k.game;
		ShaderSource source = RenderSystem.currentPipelineCache.shaderSource;
		Identifier v = game.getShaders().get(ShaderType.VERTEX), f = game.getShaders().get(ShaderType.FRAGMENT);
		String vertex = TerrainShaders.plain(source.getShader(v, ShaderType.VERTEX)), fragment = source.getShader(f, ShaderType.FRAGMENT);
		if (vertex == null || fragment == null) throw new IllegalStateException("no shader for " + game.getLocation());
		if (Lighting.running()) {
			String plain = vertex;
			vertex = Lighting.patch(v.getNamespace(), v.getPath(), true, vertex, fragment);
			fragment = Lighting.patch(f.getNamespace(), f.getPath(), false, fragment, plain);
		}
		vertex = TerrainShaders.vertex(vertex, k.format, k.fading);
		if (vertex == null) throw new IllegalStateException("the shader of " + game.getLocation() + " has an unknown form");
		RenderPipeline.Builder b = RenderPipeline.builder().withLocation(OURS.withSuffix("/" + game.getLocation().getPath() + (k.fading ? "_fading" : "")))
				.withVertexShader(OURS).withFragmentShader(OURS).withPolygonMode(game.getPolygonMode()).withCull(game.isCull()).withPrimitiveTopology(game.getPrimitiveTopology())
				.withDepthStencilState(Optional.ofNullable(game.getDepthStencilState())).withPushConstantSize(game.pushConstantSize())
				.withVertexBinding(0, k.format.binding).withVertexBinding(1, Format.REGION);
		for (BindGroupLayout l : game.getBindGroupLayouts()) b.withBindGroupLayout(l);
		if (k.fading) b.withBindGroupLayout(FADES);
		for (String flag : game.getShaderDefines().flags()) b.withShaderDefine(flag);
		for (Map.Entry<String, String> e : game.getShaderDefines().values().entrySet()) {
			String s = e.getValue();
			if (s.matches("-?\\d+")) b.withShaderDefine(e.getKey(), Integer.parseInt(s));
			else b.withShaderDefine(e.getKey(), Float.parseFloat(s));
		}
		if (!game.getShaderDefines().flags().contains("MULTIDRAW_TERRAIN")) b.withShaderDefine("MULTIDRAW_TERRAIN");
		List<ColorTargetState> colors = game.getColorTargetStates();
		for (int i = 0; i < colors.size(); i++) {
			if (colors.get(i) == null) b.withUnusedColorTargetState(i);
			else b.withColorTargetState(i, colors.get(i));
		}
		RenderPipeline p = b.build();
		CompiledRenderPipeline done = RenderSystem.getPipelineBuilder().compilePipeline(p, k.into, new Source(source, vertex, fragment)).finishCompile();
		if (done == null) throw new IllegalStateException("the graphics driver refuses " + p.getLocation());
		return done;
	}

	/** The game's shader files and, under a name of their own, the two stages made here. */
	private record Source(ShaderSource game, String vertex, String fragment) implements ShaderSource {
		@Override
		public String getShader(Identifier id, ShaderType type) {
			return OURS.equals(id) ? type == ShaderType.VERTEX ? vertex : fragment : game.getShader(id, type);
		}

		@Override
		public CachedIncludeSource getInclude(Identifier id) {
			return game.getInclude(id);
		}

		@Override
		public void close() {
		}
	}
}
