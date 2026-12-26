package dev.nitrogenium.render.light;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts the mod's lighting into the game's own shaders, as they are handed to the GPU. Nothing on disk changes, and
 * the parts that say what a thing looks like (its texture, its tint, where its vertices are) stay the game's or the
 * resource pack's: only the light is replaced.
 * <ul>
 *   <li>The world's blocks ({@code core/terrain}) get a new {@code main()} in both stages that reads position and
 *       texture the way the game's did.</li>
 *   <li>Everything else keeps its {@code main()} under another name; ours runs it and then lights the result. In the
 *       interface ({@code nfState.x} 0) the result is passed on unchanged, so menus and items in them look the same.</li>
 * </ul>
 * No state and no game classes: a source goes in, a source comes out, {@code null} if it does not have the expected
 * form (then the original is used).
 */
public final class WorldShaders {
	/** How a shader takes part in the lighting. */
	public enum Kind {
		/** Blocks of the world. */
		TERRAIN(""),
		/** Creatures, items, block entities: vertices carry light levels. Glowing layers (eyes) only shine. */
		LIT("#define NITRO_LIT\n#define NITRO_SOFT 0.0\n#define NITRO_SHINE 1.7\n"),
		/** Lit, but without a face of its own: particles, rain, letters. */
		SOFT("#define NITRO_LIT\n#define NITRO_SOFT 1.0\n"),
		/** Letters, since 26.4 one shader for signs in the world (lit) and for labels. */
		TEXT("#ifdef AFFECTED_BY_FOG_AND_LIGHT\n#define NITRO_LIT\n#define NITRO_SOFT 1.0\n#else\n#define NITRO_SCREEN\n#endif\n"),
		/** Lit; the game has already darkened the sides of the block in the vertex colours. */
		BLOCK("#define NITRO_LIT\n#define NITRO_SOFT 0.0\n"),
		/** Has light of its own. */
		GLOW("#define NITRO_SHINE 2.5\n"),
		BEAM("#define NITRO_SHINE 4.0\n"),
		LIGHTNING("#define NITRO_SHINE 26.0\n#define NITRO_ADDS\n"),
		/** Not part of the scene (outlines, labels, overlays): the same on the screen in any light. */
		SCREEN("#define NITRO_SCREEN\n"),
		/** The game's own flat clouds. */
		FROM_SKY("#define NITRO_FROM_SKY\n"),
		GLINT("#define NITRO_GLINT\n"),
		CRUMBLE("#define NITRO_CRUMBLE\n"),
		BLOB("#define NITRO_BLOB\n"),
		/** Left alone. */
		NONE("");

		final String defines;

		Kind(String defines) {
			this.defines = defines;
		}

		boolean lit() {
			return this == LIT || this == SOFT || this == TEXT || this == BLOCK;
		}
	}

	private static final Map<String, Kind> KINDS = Map.ofEntries(
			Map.entry("core/terrain", Kind.TERRAIN),
			Map.entry("core/block", Kind.BLOCK),
			Map.entry("core/rendertype_translucent_moving_block", Kind.BLOCK),
			Map.entry("core/entity", Kind.LIT),
			Map.entry("core/item", Kind.LIT),
			Map.entry("core/rendertype_entity_decal", Kind.LIT),
			Map.entry("core/rendertype_item_entity_translucent_cull", Kind.LIT),
			Map.entry("core/rendertype_leash", Kind.LIT),
			Map.entry("core/particle", Kind.SOFT),
			Map.entry("core/rendertype_text", Kind.SOFT),
			Map.entry("core/text", Kind.TEXT),
			Map.entry("core/rendertype_text_intensity", Kind.SOFT),
			Map.entry("core/rendertype_text_background", Kind.SCREEN),
			Map.entry("core/rendertype_beacon_beam", Kind.BEAM),
			Map.entry("core/rendertype_end_portal", Kind.GLOW),
			Map.entry("core/rendertype_lightning", Kind.LIGHTNING),
			Map.entry("core/rendertype_clouds", Kind.FROM_SKY),
			Map.entry("core/clouds", Kind.FROM_SKY),
			Map.entry("core/glint", Kind.GLINT),
			Map.entry("core/rendertype_crumbling", Kind.CRUMBLE),
			Map.entry("core/rendertype_entity_shadow", Kind.BLOB),
			// the interface, textures being prepared, and what is drawn into other targets
			Map.entry("core/gui", Kind.NONE),
			Map.entry("core/panorama", Kind.NONE),
			Map.entry("core/sky", Kind.NONE),
			Map.entry("core/sky_occluder", Kind.NONE),
			Map.entry("core/stars", Kind.NONE),
			Map.entry("core/lightmap", Kind.NONE),
			Map.entry("core/rendertype_outline", Kind.NONE),
			Map.entry("core/rendertype_water_mask", Kind.NONE),
			Map.entry("core/rendertype_entity_alpha", Kind.NONE));

	private static final Pattern MAIN = Pattern.compile("\\bvoid\\s+main\\s*\\(\\s*(?:void\\s*)?\\)");
	private static final Pattern OUT = Pattern.compile("(?m)^\\s*(?:layout\\s*\\([^)]*\\)\\s*)?out\\s+vec4\\s+(\\w+)\\s*;");
	private static final Pattern POSITION = Pattern.compile("vec3\\s+pos\\s*=\\s*([^;]+);");
	private static final Pattern POSITION_IN_PLACE = Pattern.compile("vec4\\s*\\(\\s*(Position[^,;]*?)\\s*,\\s*1\\.0\\s*\\)");
	private static final Pattern TEXTURE = Pattern.compile("vec4\\s+color\\s*=\\s*([^;]+?)\\s*\\*\\s*vertexColor\\b");
	private static final Pattern LIGHTMAP = Pattern.compile("\\b(?:texelFetch|texture|\\w*sample_lightmap)\\s*\\(\\s*Sampler2\\b");
	private static final Pattern FACE_LIGHT = Pattern.compile("\\bminecraft_mix_light\\w*\\s*\\(");
	/** Names the mod's files declare on the top level. */
	private static final Pattern DECLARED = Pattern.compile(
			"(?m)^(?:const\\s+)?(?:float|int|uint|bool|void|[biu]?vec[234]|mat[234])\\s+(\\w+)\\s*(?:\\(|=)");

	private WorldShaders() {
	}

	/** Both stages of one shader. */
	public record Pair(String vertex, String fragment) {
	}

	/** {@code path} without an extension; {@code vertex} is only looked at for shaders this class does not know. */
	public static Kind kind(String namespace, String path, String vertex) {
		if ("minecraft".equals(namespace)) {
			Kind k = KINDS.get(path);
			if (k != null) return k;
		}
		if (!path.startsWith("core/")) return Kind.NONE;
		// a mod's shader, or one we do not know: if it draws into the world, it must at least speak linear light
		return vertex != null && vertex.contains("ProjMat") && vertex.contains("Position") ? Kind.SCREEN : Kind.NONE;
	}

	/**
	 * The two stages with the lighting in them, or null if they stay as they are. Both are changed or neither: the
	 * stages pass values to each other (a resource pack may replace only one of them).
	 */
	public static Pair patch(String namespace, String path, String vertex, String fragment, String defines) throws IOException {
		// the mod's own far world: its fragment shader goes with a vertex shader of another name
		if (path.equals("far/field") && fragment != null) return new Pair(vertex, ShaderFiles.withDefines(fragment, defines + "#define NITRO_LIGHT\n#define FAR_FINE nfPicture.x\n").replace("//#frame", ShaderFiles.source("frame.glsl")).replace("//#light", ShaderFiles.source("far.glsl")));
		if (vertex == null || fragment == null) return null;
		Kind kind = kind(namespace, path, vertex);
		if (kind == Kind.NONE) return null;
		if (kind == Kind.TERRAIN) return terrain(vertex, fragment, defines);
		if (kind.lit()) {
			String v = litVertex(kind, vertex, defines), f = v == null ? null : fragment(kind, fragment, defines);
			if (f != null) return new Pair(v, f);
			kind = Kind.SCREEN; // not the shader we know: at least its colours are right
		}
		String f = fragment(kind, fragment, defines);
		return f == null ? null : new Pair(vertex, f);
	}

	private static Pair terrain(String vertex, String fragment, String defines) throws IOException {
		int[] vm = mainOf(vertex), fm = mainOf(fragment);
		if (vm == null || fm == null || !vertex.contains("UV2") || !vertex.contains("Color") || vertex.contains("decodeVertex")) return null;
		String body = vertex.substring(vm[0], vm[2]), position = position(body);
		if (position == null) return null;
		Matcher t = TEXTURE.matcher(fragment).region(fm[0], fm[2]);
		String texture = t.find() ? t.group(1) : null;
		if (texture == null) return null;
		String keep = vertex.contains("sampler2D Sampler2") ? "if (nfState.x < -1.0) gl_Position += texelFetch(Sampler2, ivec2(0), 0);" : "";
		boolean fades = fragment.contains("in float chunkVisibility") && vertex.contains("out float chunkVisibility");
		if (fades) keep += " chunkVisibility = mix(1.0, ChunkVisibility, clamp(length(pos) / 16.0 - 1.0, 0.0, 1.0));";
		String v = ShaderFiles.withDefines(vertex.substring(0, vm[0]), defines) + vertex.substring(vm[2]) + "\n" + ShaderFiles.source("frame.glsl")
				+ own("terrain.vsh", "#define NITRO_POSITION (" + position + ")\n#define NITRO_GAME_OUTPUTS " + keep + "\n");
		String visibility = fades ? "#define NITRO_VISIBILITY chunkVisibility\n" : fragment.contains("ChunkVisibility") ? "#define NITRO_VISIBILITY ChunkVisibility\n" : "";
		String game = fine(ShaderFiles.withDefines(fragment.substring(0, fm[0]), defines) + fragment.substring(fm[2])) + "\n";
		String f = game + own("terrain.fsh", "#define NITRO_TEXTURE (" + fine(texture) + ")\n" + visibility);
		return new Pair(v, f);
	}

	private static final Pattern SLOPE = Pattern.compile("\\b(dFd[xy]\\s*\\(\\s*uv\\s*\\))");
	private static final Pattern READ = Pattern.compile("^(texture\\s*\\(\\s*Sampler0\\s*,[^,()]*)\\)$");

	/**
	 * When the picture is put together from several frames, blocks are read as finely as the finished picture shows them, not as the
	 * small one that is drawn: {@code nfPicture.x} is the size of its points as a part of those that are drawn. The numbers of the
	 * frame come first in the shader then, because the game's functions need them.
	 */
	private static String fine(String src) throws IOException {
		Matcher whole = READ.matcher(src);
		if (whole.find()) return whole.group(1) + ", log2(nfPicture.x))";
		src = SLOPE.matcher(src).replaceAll("($1 * nfPicture.x)");
		int at = 0;
		for (Matcher m = HEAD.matcher(src); m.find(); ) at = m.end();
		return at == 0 ? src : src.substring(0, at) + ShaderFiles.source("frame.glsl") + src.substring(at);
	}

	private static final Pattern HEAD = Pattern.compile("(?m)^\\s*#(?:version|extension)\\b.*\\n");

	private static String litVertex(Kind kind, String src, String defines) throws IOException {
		int[] m = mainOf(src);
		if (m == null || !Pattern.compile("\\bin\\s+[iu]?vec2\\s+UV2\\b").matcher(src).find()) return null;
		String body = src.substring(m[1], m[2]), position = position(body);
		if (position == null) return null;
		// the game's own light is taken out where ours takes over
		body = eachCall(body, LIGHTMAP, call -> "(nfState.x > 0.5 ? vec4(1.0) : " + call + ")");
		body = eachCall(body, FACE_LIGHT, call -> "(nfState.x > 0.5 ? (" + lastArgument(call) + ") : " + call + ")");
		String helper = "";
		if (kind == Kind.BLOCK && src.contains("vec3 Normal")) {
			body = body.replaceAll("\\bColor\\b", "nitroUnshade(Color, Normal)");
			helper = """
					vec4 nitroUnshade(vec4 c, vec3 n) {
					    vec3 a = abs(n);
					    float s = a.y > 0.7 ? (n.y > 0.0 ? 1.0 : 0.5) : a.z > 0.7 ? 0.8 : a.x > 0.7 ? 0.6 : 1.0;
					    return nfState.x > 0.5 ? vec4(min(c.rgb / s, 1.0), c.a) : c;
					}
					""";
		}
		return ShaderFiles.withDefines(src.substring(0, m[0]), defines) + "\n" + ShaderFiles.source("frame.glsl") + helper
				+ "void nitroGameMain() " + body + src.substring(m[2]) + "\n"
				+ own("thing.vsh", (kind == Kind.TEXT ? kind.defines : "#define NITRO_LIT\n") + "#define NITRO_POSITION (" + position + ")\n");
	}

	private static String fragment(Kind kind, String src, String defines) throws IOException {
		int[] m = mainOf(src);
		if (m == null) return null;
		Matcher out = OUT.matcher(src);
		if (!out.find()) return null;
		String name = out.group(1);
		if (out.find()) return null; // several targets: not a shader of the world
		return ShaderFiles.withDefines(src.substring(0, m[0]), defines) + "void nitroGameMain() " + src.substring(m[1]) + "\n"
				+ ShaderFiles.source("frame.glsl") + own("thing.fsh", kind.defines + "#define NITRO_OUT " + name + "\n");
	}

	/**
	 * One of the mod's files to stand below foreign code. Names it declares are renamed for the preprocessor, so a
	 * resource pack's shader may have a function {@code luma} or a constant {@code PI} of its own.
	 */
	private static String own(String file, String defines) throws IOException {
		String src = ShaderFiles.source(file);
		Set<String> names = new LinkedHashSet<>();
		Matcher m = DECLARED.matcher(src);
		while (m.find()) if (!m.group(1).equals("main")) names.add(m.group(1));
		StringBuilder b = new StringBuilder(src.length() + 2048).append(defines);
		for (String n : names) b.append("#undef ").append(n).append("\n#define ").append(n).append(" nitro_").append(n).append('\n');
		return b.append(src).toString();
	}

	private static String position(String body) {
		Matcher m = POSITION.matcher(body);
		if (m.find()) return m.group(1).strip();
		m = POSITION_IN_PLACE.matcher(body);
		return m.find() ? m.group(1).strip() : null;
	}

	/** Start of {@code void main()}, of its opening brace, and the end of its body; null without one. */
	private static int[] mainOf(String src) {
		Matcher m = MAIN.matcher(src);
		int start = -1, end = -1;
		while (m.find()) {
			start = m.start();
			end = m.end();
		}
		if (start < 0) return null;
		int open = src.indexOf('{', end);
		if (open < 0 || !src.substring(end, open).isBlank()) return null;
		int close = closing(src, open, '{', '}');
		return close < 0 ? null : new int[]{start, open, close + 1};
	}

	/** Position of the bracket that closes the one at {@code open}; comments are skipped. */
	private static int closing(String src, int open, char up, char down) {
		int depth = 0;
		for (int i = open, n = src.length(); i < n; i++) {
			char c = src.charAt(i);
			if (c == '/' && i + 1 < n && src.charAt(i + 1) == '/') {
				i = src.indexOf('\n', i);
				if (i < 0) return -1;
			} else if (c == '/' && i + 1 < n && src.charAt(i + 1) == '*') {
				i = src.indexOf("*/", i + 2);
				if (i < 0) return -1;
				i++;
			} else if (c == up) {
				depth++;
			} else if (c == down && --depth == 0) {
				return i;
			}
		}
		return -1;
	}

	private static String eachCall(String src, Pattern start, UnaryOperator<String> change) {
		Matcher m = start.matcher(src);
		StringBuilder out = new StringBuilder(src.length() + 256);
		int last = 0;
		while (m.find(last)) {
			int close = closing(src, src.indexOf('(', m.start()), '(', ')');
			if (close < 0) break;
			out.append(src, last, m.start()).append(change.apply(src.substring(m.start(), close + 1)));
			last = close + 1;
		}
		return out.append(src, last, src.length()).toString();
	}

	private static String lastArgument(String call) {
		int depth = 0, from = call.indexOf('(') + 1;
		for (int i = from; i < call.length() - 1; i++) {
			char c = call.charAt(i);
			if (c == '(' || c == '[') depth++;
			else if (c == ')' || c == ']') depth--;
			else if (c == ',' && depth == 0) from = i + 1;
		}
		return call.substring(from, call.length() - 1).strip();
	}
}
