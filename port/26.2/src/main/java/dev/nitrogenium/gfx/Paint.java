package dev.nitrogenium.gfx;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.nitrogenium.compat.DepthConvention;
import net.minecraft.resources.Identifier;

import java.util.Optional;

/** How something is drawn: its shaders and what they read, and what happens where something is already. */
public final class Paint {
	/** One triangle over everything; quads of the far land; quads of real models. */
	public enum Form { ALL, FIELD, MODEL }

	private static final VertexFormat FIELD = VertexFormat.builder(0).addAttribute("UV1", GpuFormat.RG16_SINT).addAttribute("UV2", GpuFormat.RG16_SINT).addAttribute("Color", GpuFormat.RGBA8_UNORM).build();
	private static final VertexFormat MODEL = VertexFormat.builder(0).addAttribute("UV0", GpuFormat.RG32_FLOAT).addAttribute("UV1", GpuFormat.RG16_SINT).addAttribute("UV2", GpuFormat.RG16_SINT).addAttribute("Color", GpuFormat.RGBA8_UNORM).build();

	private static final DepthStencilState NEAREST = new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true);

	final RenderPipeline pipeline;

	private Paint(RenderPipeline pipeline) {
		this.pipeline = pipeline;
	}

	static Identifier id(String name) {
		return Identifier.fromNamespaceAndPath("nitrogenium", name);
	}

	/** Lets the driver make it ready now, not when it is first used. */
	public void prepare() {
		RenderSystem.getDevice().precompilePipeline(pipeline);
	}

	/** @param vertex and fragment: names of files in {@code shaders/} */
	public static Maker of(String name, Form form, String vertex, String fragment) {
		return new Maker(name, form, vertex, fragment);
	}

	public static final class Maker {
		private final RenderPipeline.Builder b;
		private final BindGroupLayout.Builder read = BindGroupLayout.builder();
		private boolean blend, color = true;

		private Maker(String name, Form form, String vertex, String fragment) {
			b = RenderPipeline.builder().withLocation(id("pipeline/" + name)).withVertexShader(id(vertex)).withFragmentShader(id(fragment));
			b.withPrimitiveTopology(form == Form.ALL ? PrimitiveTopology.TRIANGLES : PrimitiveTopology.QUADS);
			if (form != Form.ALL) b.withVertexBinding(0, form == Form.FIELD ? FIELD : MODEL);
			// the shaders have to know that depth is turned round here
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
			for (String n : names) read.withSampler(n);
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
			b.withColorTargetState(new ColorTargetState(blend ? Optional.of(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA) : Optional.empty(), GpuFormat.RGBA8_UNORM, color ? ColorTargetState.WRITE_ALL : ColorTargetState.WRITE_NONE));
			return new Paint(b.withBindGroupLayout(read.build()).build());
		}
	}
}
