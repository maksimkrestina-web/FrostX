package dev.nitrogenium.gfx;

import com.mojang.blaze3d.preprocessor.GlslPreprocessor;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.render.post.GlProgram;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL31;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** How something is drawn: its shaders and what they read, and what happens where something is already. */
public final class Paint {
	/** One triangle over everything; quads of the far land; quads of real models. */
	public enum Form { ALL, FIELD, MODEL }

	/** Blocks of numbers have the same place for all shaders. */
	static final List<String> BLOCKS = List.of("FarView", "FarTile", "Fog", "Egg");
	private static final List<Paint> ALL = new ArrayList<>();

	/** The air as this version of the game draws it, for shaders that expect the way of later ones. */
	private static final String AIR = """
			layout(std140) uniform Fog {
			    vec4 FogColor;
			    float FogEnvironmentalStart;
			    float FogEnvironmentalEnd;
			    float FogRenderDistanceStart; // 0: around the camera, 1: around the axis through it
			    float FogRenderDistanceEnd;
			    float FogSkyEnd;
			    float FogCloudsEnd;
			};

			vec4 apply_fog(vec4 color, float around, float beside, float start, float end, float shape, float unused, vec4 air) {
			    float d = shape < 0.5 ? around : beside;
			    float f = d <= start ? 0.0 : d < end ? smoothstep(start, end, d) : 1.0;
			    return vec4(mix(color.rgb, air.rgb, f * air.a), color.a);
			}
			""";

	final Form form;
	final boolean blend, cull, test, write, color;
	private final String name, vertex, fragment;
	private final List<String> defines, pictures, blocks;
	private GlProgram program;

	private Paint(Maker m) {
		name = m.name;
		form = m.form;
		vertex = m.vertex;
		fragment = m.fragment;
		defines = List.copyOf(m.defines);
		pictures = List.copyOf(m.pictures);
		blocks = List.copyOf(m.blocks);
		blend = m.blend;
		cull = m.cull;
		test = m.test;
		write = m.write;
		color = m.color;
		ALL.add(this);
	}

	/** Lets the driver make it ready now, not when it is first used. */
	public void prepare() {
		program();
	}

	/** Shaders have changed: all are made anew when they are needed next. */
	public static void forget() {
		for (Paint p : ALL) {
			if (p.program != null) p.program.delete();
			p.program = null;
		}
	}

	/** Texture unit of a picture, -1 if this shader does not read it. */
	int unit(String picture) {
		return pictures.indexOf(picture);
	}

	int units() {
		return pictures.size();
	}

	GlProgram program() {
		if (program != null) return program;
		ResourceManager files = Minecraft.getInstance().getResourceManager();
		try {
			String v = read(files, vertex + ".vsh"), f = read(files, fragment + ".fsh");
			// a pair whose names differ is known by that of its fragment stage
			String lv = Lighting.patch("nitrogenium", fragment, true, v, f), lf = Lighting.patch("nitrogenium", fragment, false, f, v);
			program = GlProgram.create(name, lv, lf, form == Form.ALL ? new String[0] : form == Form.FIELD ? new String[]{"UV1", "UV2", "Color"} : new String[]{"UV1", "UV2", "Color", "UV0"});
		} catch (IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
		GL20.glUseProgram(program.id);
		for (int i = 0; i < pictures.size(); i++) program.set(pictures.get(i), i);
		for (String b : blocks) {
			int at = GL31.glGetUniformBlockIndex(program.id, b);
			if (at != GL31.GL_INVALID_INDEX) GL31.glUniformBlockBinding(program.id, at, BLOCKS.indexOf(b));
		}
		Lighting.linked(program.id);
		return program;
	}

	/** A file with its imports and with the switches of this paint. */
	private String read(ResourceManager files, String file) throws IOException {
		Set<String> had = new HashSet<>();
		GlslPreprocessor imports = new GlslPreprocessor() {
			@Override
			public String applyImport(boolean relative, String path) {
				if (!had.add(path)) return null;
				if (path.equals("minecraft:fog.glsl")) return AIR;
				try {
					return text(files, ResourceLocation.parse(path).withPrefix("shaders/include/"));
				} catch (IOException e) {
					return "#error " + e.getMessage();
				}
			}
		};
		String s = String.join("", imports.process(text(files, ResourceLocation.fromNamespaceAndPath("nitrogenium", "shaders/" + file))));
		int line = s.indexOf('\n', s.indexOf("#version")) + 1;
		StringBuilder b = new StringBuilder(s.substring(0, line));
		for (String d : defines) b.append("#define ").append(d).append('\n');
		return b.append(s, line, s.length()).toString();
	}

	private static String text(ResourceManager files, ResourceLocation id) throws IOException {
		try (Reader r = files.openAsReader(id)) {
			return org.apache.commons.io.IOUtils.toString(r);
		}
	}

	/** @param vertex and fragment: names of files in {@code shaders/} */
	public static Maker of(String name, Form form, String vertex, String fragment) {
		return new Maker(name, form, vertex, fragment);
	}

	public static final class Maker {
		private final String name, vertex, fragment;
		private final Form form;
		private final List<String> defines = new ArrayList<>(), pictures = new ArrayList<>(), blocks = new ArrayList<>();
		private boolean blend, cull, test, write = true, color = true;

		private Maker(String name, Form form, String vertex, String fragment) {
			this.name = name;
			this.form = form;
			this.vertex = vertex;
			this.fragment = fragment;
			cull = test = form != Form.ALL;
			// the game draws its blocks with plain textures here: so does the far land
			defines.add("FAR_PLAIN");
		}

		/** Switches on parts of the shaders. */
		public Maker with(String... defines) {
			this.defines.addAll(List.of(defines));
			return this;
		}

		/** Blocks of numbers they read; "Fog" is the game's. */
		public Maker numbers(String... names) {
			blocks.addAll(List.of(names));
			return this;
		}

		public Maker pictures(String... names) {
			pictures.addAll(List.of(names));
			return this;
		}

		/** Seen from behind too. */
		public Maker bothSides() {
			cull = false;
			return this;
		}

		/** Lies over what is there, as thickly as its fourth number says; the colour is multiplied by that already. */
		public Maker over() {
			blend = true;
			return this;
		}

		/** Neither looks at the depth nor changes it. */
		public Maker flat() {
			test = write = false;
			return this;
		}

		/** One triangle over everything that brings its own depth. */
		public Maker deep() {
			test = write = true;
			return this;
		}

		/** Depth only. */
		public Maker noColor() {
			color = false;
			return this;
		}

		public Paint make() {
			return new Paint(this);
		}
	}
}
