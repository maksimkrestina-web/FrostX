package dev.nitrogenium.gfx;

import com.mojang.blaze3d.pipeline.PipelineCache;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import dev.nitrogenium.compat.DepthConvention;
import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How something is drawn: its shaders and what they read, and what happens where something is already. This version of the game turns
 * shaders into another language before the driver gets them; there everything that goes from one stage to the next has a number.
 */
public final class Paint {
	/** One triangle over everything; quads of the far land; quads of real models. */
	public enum Form { ALL, FIELD, MODEL }

	private static final VertexFormat FIELD = VertexFormat.builder(0).addAttribute("UV1", GpuFormat.RG16_SINT).addAttribute("UV2", GpuFormat.RG16_SINT).addAttribute("Color", GpuFormat.RGBA8_UNORM).build();
	private static final VertexFormat MODEL = VertexFormat.builder(0).addAttribute("UV0", GpuFormat.RG32_FLOAT).addAttribute("UV1", GpuFormat.RG16_SINT).addAttribute("UV2", GpuFormat.RG16_SINT).addAttribute("Color", GpuFormat.RGBA8_UNORM).build();
	// depth is turned round here: 1 at the eye, 0 in the sky
	private static final DepthStencilState NEAREST = new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true);
	/** What the vertex stage hands on: its number is its place in this list. */
	private static final List<String> BETWEEN = List.of("place", "block", "tint", "levels", "what", "uv", "paint", "at");
	private static final Pattern FIRST = Pattern.compile("(?m)^in (\\w+) (\\w+);"), HANDED = Pattern.compile("(?m)^(flat )?(in|out) (\\w+) (\\w+);"), LAST = Pattern.compile("(?m)^out vec4 (\\w+);"),
			IMPORT = Pattern.compile("(?m)^#moj_import <(\\w+):([\\w./]+)>[ \\t]*$");
	private static final List<Paint> ALL = new ArrayList<>();
	private static PipelineCache cache;

	private final RenderPipeline pipeline;
	private final Form form;
	private final String vertex, fragment;
	/** What it draws into: colours, or colours and depth. */
	private final RenderPassLayout into;
	private CompiledRenderPipeline ready;

	private Paint(RenderPipeline pipeline, Form form, String vertex, String fragment, RenderPassLayout into) {
		this.into = into;
		this.pipeline = pipeline;
		this.form = form;
		this.vertex = vertex;
		this.fragment = fragment;
		ALL.add(this);
	}

	static Identifier id(String name) {
		return Identifier.fromNamespaceAndPath("nitrogenium", name);
	}

	/** Lets the driver make it ready now, not when it is first used. */
	public void prepare() {
		compiled();
	}

	/** The mod's light was switched: what is ready was made without it, or with it. */
	public static void forget() {
		cache = null;
	}

	/** The game loads its shaders again when resource packs change: these are made anew then too. */
	CompiledRenderPipeline compiled() {
		if (cache != RenderSystem.currentPipelineCache) {
			for (Paint p : ALL) {
				if (p.ready != null) p.ready.close();
				p.ready = null;
			}
			cache = RenderSystem.currentPipelineCache;
		}
		if (ready != null) return ready;
		String v, f;
		try {
			v = numbered(read(vertex + ".vsh", new HashSet<>()), true);
			f = numbered(read(fragment + ".fsh", new HashSet<>()), false);
		} catch (IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
		if (Lighting.running()) f = Lighting.patch("nitrogenium", fragment, false, f, v);
		ready = RenderSystem.getPipelineBuilder().compilePipeline(pipeline, into.subpass(0), new Source(RenderSystem.currentPipelineCache.shaderSource, v, f)).finishCompile();
		if (ready == null) throw new IllegalStateException("the graphics driver refuses " + pipeline.getLocation());
		return ready;
	}

	private static String read(String file, Set<String> had) throws IOException {
		String s;
		try (Reader r = Minecraft.getInstance().getResourceManager().openAsReader(id("shaders/" + file))) {
			s = org.apache.commons.io.IOUtils.toString(r);
		}
		Matcher m = IMPORT.matcher(s);
		StringBuilder b = new StringBuilder();
		while (m.find()) {
			String by = !m.group(1).equals("nitrogenium") ? "#include <" + m.group(1) + ":" + m.group(2) + ">" : had.add(m.group(2)) ? read("include/" + m.group(2), had) : "";
			m.appendReplacement(b, Matcher.quoteReplacement(by));
		}
		return m.appendTail(b).toString();
	}

	private String numbered(String s, boolean first) {
		List<String> corners = form == Form.MODEL ? List.of("UV0", "UV1", "UV2", "Color") : List.of("UV1", "UV2", "Color");
		s = first ? FIRST.matcher(s).replaceAll(m -> "layout(location = " + corners.indexOf(m.group(2)) + ") in " + m.group(1) + " " + m.group(2) + ";") : LAST.matcher(s).replaceAll("layout(location = 0) out vec4 $1;");
		s = HANDED.matcher(s).replaceAll(m -> "layout(location = " + BETWEEN.indexOf(m.group(4)) + ") " + (m.group(1) == null ? "" : m.group(1)) + m.group(2) + " " + m.group(3) + " " + m.group(4) + ";");
		return s.replaceFirst("#version 330", "#version 330\n#extension GL_ARB_separate_shader_objects : require").replace("gl_VertexID", "gl_VertexIndex");
	}

	/** The two stages, under the names the pipeline gives them, and the game's files that they include. */
	private record Source(ShaderSource game, String vertex, String fragment) implements ShaderSource {
		@Override
		public String getShader(Identifier id, ShaderType type) {
			return type == ShaderType.VERTEX ? vertex : fragment;
		}

		@Override
		public CachedIncludeSource getInclude(Identifier id) {
			return game.getInclude(id);
		}

		@Override
		public void close() {
		}
	}

	/** @param vertex and fragment: names of files in {@code shaders/} */
	public static Maker of(String name, Form form, String vertex, String fragment) {
		return new Maker(name, form, vertex, fragment);
	}

	public static final class Maker {
		private final RenderPipeline.Builder b;
		private final BindGroupLayout.Builder read = BindGroupLayout.builder();
		private final Form form;
		private final String vertex, fragment;
		private boolean blend, color = true;
		private RenderPassLayout into = RenderPassLayouts.COLOR_DEPTH;

		private Maker(String name, Form form, String vertex, String fragment) {
			this.form = form;
			this.vertex = vertex;
			this.fragment = fragment;
			b = RenderPipeline.builder().withLocation(id("pipeline/" + name)).withVertexShader(id(vertex)).withFragmentShader(id(fragment));
			b.withPrimitiveTopology(form == Form.ALL ? PrimitiveTopology.TRIANGLES : PrimitiveTopology.QUADS);
			if (form != Form.ALL) b.withVertexBinding(0, form == Form.FIELD ? FIELD : MODEL);
			b.withShaderDefine("FAR_TURNED");
			if (DepthConvention.zeroToOne()) b.withShaderDefine("FAR_HALF");
			if (form == Form.ALL) b.withCull(false);
			else b.withDepthStencilState(NEAREST);
		}

		/** Switches on parts of the shaders. */
		public Maker with(String... defines) {
			for (String d : defines) b.withShaderDefine(d);
			return this;
		}

		/** Blocks of numbers they read; "Fog" is the game's. */
		public Maker numbers(String... names) {
			for (String n : names) read.withUniform(n, UniformType.UNIFORM_BUFFER);
			return this;
		}

		public Maker pictures(String... names) {
			for (String n : names) read.withUniform(n, UniformType.COMBINED_IMAGE_SAMPLER);
			return this;
		}

		/** Seen from behind too. */
		public Maker bothSides() {
			b.withCull(false);
			return this;
		}

		/** Lies over what is there, as thickly as its fourth number says; the colour is multiplied by that already. */
		public Maker over() {
			blend = true;
			return this;
		}

		/** Neither looks at the depth nor changes it. */
		public Maker flat() {
			b.withDepthStencilState(Optional.empty());
			into = RenderPassLayouts.COLOR_ONLY;
			return this;
		}

		/** One triangle over everything that brings its own depth. */
		public Maker deep() {
			b.withDepthStencilState(NEAREST);
			return this;
		}

		/** Depth only. */
		public Maker noColor() {
			color = false;
			return this;
		}

		public Paint make() {
			b.withColorTargetState(new ColorTargetState(blend ? Optional.of(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA) : Optional.empty(), color ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_NONE));
			return new Paint(b.withBindGroupLayout(read.build()).build(), form, vertex, fragment, into);
		}
	}
}
