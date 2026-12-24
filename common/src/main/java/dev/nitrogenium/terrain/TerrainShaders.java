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
	private static final Pattern INPUT = Pattern.compile("(?m)^[ \\t]*(?:layout\\s*\\([^)]*\\)\\s*)?in\\s+\\w+\\s+(?:Position|Color|UV0|UV2|Normal)\\s*;[^\\n]*");
	private static final Pattern SECTION = block("ChunkSection"), TRANSFORMS = block("DynamicTransforms");
	private static final Pattern OFFSET = Pattern.compile("(?m)^[ \\t]*uniform\\s+vec3\\s+ChunkOffset\\s*;");
	private static final Pattern MODULATOR = Pattern.compile("(?m)^[ \\t]*uniform\\s+vec4\\s+ColorModulator\\s*;");
	private static final Pattern MAIN = Pattern.compile("\\bvoid\\s+main\\s*\\(\\s*(?:void\\s*)?\\)\\s*\\{");
	private static final Pattern VERSION = Pattern.compile("(?m)^[ \\t]*#version[^\\n]*\\n(?:[ \\t]*#extension[^\\n]*\\n)*");

	private TerrainShaders() {
	}

	private static Pattern block(String name) {
		return Pattern.compile("(?s)(?:layout\\s*\\([^)]*\\)\\s*)?uniform\\s+" + name + "\\s*\\{.*?\\}\\s*;");
	}

	/** Null if the shader does not have the form it is expected to have. */
	public static String vertex(String src, Format format, boolean fading) {
		Matcher in = INPUT.matcher(src);
		if (!in.find()) return null;
		String s = in.replaceAll("");
		StringBuilder set = new StringBuilder("\n    nitroFetch();\n");
		StringBuilder names = new StringBuilder();
		if (s.contains("Normal")) names.append("vec3 Normal = vec3(0.0, 1.0, 0.0);\n");
		if (SECTION.matcher(s).find()) {
			s = SECTION.matcher(s).replaceAll("");
			names.append("uniform mat4 ModelViewMat;\nuniform ivec2 TextureSize;\nivec3 ChunkPosition;\nfloat ChunkVisibility = 1.0;\n");
			set.append("    ChunkPosition = nitroOrigin;\n");
			if (fading) set.append("    ChunkVisibility = nitroShown;\n");
		} else {
			names.append("uniform ivec3 nitroCamera;\nuniform vec3 nitroCameraPart;\n");
			String offset;
			if (TRANSFORMS.matcher(s).find()) {
				s = TRANSFORMS.matcher(s).replaceAll("");
				names.append("uniform mat4 ModelViewMat;\nconst vec4 ColorModulator = vec4(1.0);\nvec3 ModelOffset;\nconst mat4 TextureMat = mat4(1.0);\nconst float LineWidth = 1.0;\n");
				offset = "ModelOffset";
			} else {
				Matcher o = OFFSET.matcher(s);
				if (!o.find()) return null;
				s = o.replaceAll("vec3 ChunkOffset;");
				offset = "ChunkOffset";
			}
			set.append("    ").append(offset).append(" = vec3(nitroOrigin - nitroCamera) + nitroCameraPart;\n");
		}
		int main = -1;
		Matcher m = MAIN.matcher(s);
		while (m.find()) main = m.end();
		if (main < 0) return null;
		s = s.substring(0, main) + set + s.substring(main);
		return top(s, format.shader(fading) + names);
	}

	public static String fragment(String src, boolean fading) {
		String s = src;
		StringBuilder names = new StringBuilder();
		if (SECTION.matcher(s).find()) {
			s = SECTION.matcher(s).replaceAll("");
			names.append("uniform mat4 ModelViewMat;\nuniform ivec2 TextureSize;\nconst ivec3 ChunkPosition = ivec3(0);\n");
			names.append(fading ? "flat in float nitroShown;\n#define ChunkVisibility nitroShown\n" : "const float ChunkVisibility = 1.0;\n");
		} else if (TRANSFORMS.matcher(s).find()) {
			s = TRANSFORMS.matcher(s).replaceAll("");
			names.append("uniform mat4 ModelViewMat;\nconst vec4 ColorModulator = vec4(1.0);\nconst vec3 ModelOffset = vec3(0.0);\nconst mat4 TextureMat = mat4(1.0);\nconst float LineWidth = 1.0;\n");
		} else {
			s = MODULATOR.matcher(s).replaceAll("const vec4 ColorModulator = vec4(1.0);");
		}
		return top(s, names.toString());
	}

	/** Below the lines that must stay first. */
	private static String top(String src, String add) {
		Matcher v = VERSION.matcher(src);
		int at = v.find() ? v.end() : 0;
		return src.substring(0, at) + add + src.substring(at);
	}
}
