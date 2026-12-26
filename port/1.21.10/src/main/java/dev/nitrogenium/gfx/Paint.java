package dev.nitrogenium.gfx;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.minecraft.resources.ResourceLocation;

/** How something is drawn: its shaders and what they read, and what happens where something is already. */
public final class Paint {
	/** One triangle over everything; quads of the far land; quads of real models. */
	public enum Form { ALL, FIELD, MODEL }

	private static final VertexFormat FIELD = VertexFormat.builder().add("UV1", VertexFormatElement.UV1).add("UV2", VertexFormatElement.UV2).add("Color", VertexFormatElement.COLOR).build();
	private static final VertexFormat MODEL = VertexFormat.builder().add("UV0", VertexFormatElement.UV0).add("UV1", VertexFormatElement.UV1).add("UV2", VertexFormatElement.UV2).add("Color", VertexFormatElement.COLOR).build();

	final RenderPipeline pipeline;

	private Paint(RenderPipeline pipeline) {
		this.pipeline = pipeline;
	}

	static ResourceLocation id(String name) {
		return ResourceLocation.fromNamespaceAndPath("nitrogenium", name);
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
		private boolean blend;

		private Maker(String name, Form form, String vertex, String fragment) {
			b = RenderPipeline.builder().withLocation(id("pipeline/" + name)).withVertexShader(id(vertex)).withFragmentShader(id(fragment));
			b.withVertexFormat(form == Form.ALL ? DefaultVertexFormat.EMPTY : form == Form.FIELD ? FIELD : MODEL, form == Form.ALL ? VertexFormat.Mode.TRIANGLES : VertexFormat.Mode.QUADS);
			b.withShaderDefine("FAR_PLAIN");
			if (form == Form.ALL) b.withCull(false);
			else b.withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST);
		}

		/** Switches on parts of the shaders. */
		public Maker with(String... defines) {
			for (String d : defines) b.withShaderDefine(d);
			return this;
		}

		/** Blocks of numbers they read; "Fog" is the game's. */
		public Maker numbers(String... names) {
			for (String n : names) b.withUniform(n, UniformType.UNIFORM_BUFFER);
			return this;
		}

		public Maker pictures(String... names) {
			for (String n : names) b.withSampler(n);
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
			b.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST).withDepthWrite(false);
			return this;
		}

		/** One triangle over everything that brings its own depth. */
		public Maker deep() {
			b.withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST).withDepthWrite(true);
			return this;
		}

		/** Depth only. */
		public Maker noColor() {
			b.withColorWrite(false);
			return this;
		}

		public Paint make() {
			if (blend) b.withBlend(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA);
			else b.withoutBlend();
			return new Paint(b.build());
		}
	}
}
