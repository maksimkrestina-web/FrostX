package dev.nitrogenium.terrain;

import dev.nitrogenium.engine.Format;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Makes the game's terrain shader (or a resource pack's, or the one with the mod's light in it) read the engine's
 * vertices. What it does with a vertex stays as it is, so blocks look the way the game draws them: only the inputs are
 * unpacked by the engine, and what the game says once per section comes from the section number in the vertex.
 */
public final class TerrainShaders {
	private static final String IN = "(?m)^[ \\t]*(?:layout\\s*\\([^)]*\\)\\s*)?in\\s+\\w+\\s+";
	private static final Pattern INPUT = Pattern.compile(IN + "(?:Position|Color|UV0|UV2|Normal|ChunkPosition|ChunkVisibility|BufferStartOffsets)\\s*;[^\\n]*");
	/** Since 26.4 the shader puts a vertex together from faces and shapes in a buffer. */
	private static final Pattern FACES = Pattern.compile("(?m)^[ \\t]*uniform\\s+usamplerBuffer\\s+TerrainVertexBuffer\\s*;[^\\n]*");
	private static final Pattern DECODED = Pattern.compile("=\\s*decodeVertex\\s*\\([^;]*\\)\\s*;");
	private static final Pattern MAIN = Pattern.compile("\\bvoid\\s+main\\s*\\(\\s*(?:void\\s*)?\\)\\s*\\{");
	private static final Pattern VERSION = Pattern.compile("(?m)^[ \\t]*#version[^\\n]*\\n(?:[ \\t]*#extension[^\\n]*\\n)*");

	private TerrainShaders() {
	}

	/** The game's vertex shader as it would be with vertices in place of faces. Others come back as they are. */
	public static String plain(String src) {
		if (src == null || !FACES.matcher(src).find()) return src;
		String s = FACES.matcher(src).replaceAll("");
		return top(DECODED.matcher(s).replaceAll("= VertexData(Position, Color, UV0, vec2(UV2) * (1.0 / 255.0));"),
				"layout(location = 3) in vec3 Position;\nlayout(location = 4) in vec4 Color;\nlayout(location = 5) in vec2 UV0;\nlayout(location = 6) in ivec2 UV2;\n");
	}

	/** Null if the shader does not have the form it is expected to have. */
	public static String vertex(String src, Format format, boolean fading) {
		Matcher in = INPUT.matcher(src);
		if (!in.find()) return null;
		String s = in.replaceAll("");
		StringBuilder names = new StringBuilder("ivec3 ChunkPosition;\nfloat ChunkVisibility = 1.0;\nconst ivec2 BufferStartOffsets = ivec2(0);\n");
		if (s.contains("Normal")) names.append("const vec3 Normal = vec3(0.0, 1.0, 0.0);\n");
		int main = -1;
		Matcher m = MAIN.matcher(s);
		while (m.find()) main = m.end();
		if (main < 0) return null;
		s = s.substring(0, main) + "\n    neFetch();\n    ChunkPosition = neOrigin;\n" + (fading ? "    ChunkVisibility = neShown;\n" : "") + s.substring(main);
		return top(s, format.shader(fading) + names);
	}

	/** Below the lines that must stay first. */
	private static String top(String src, String add) {
		Matcher v = VERSION.matcher(src);
		int at = v.find() ? v.end() : 0;
		return src.substring(0, at) + add + src.substring(at);
	}
}
