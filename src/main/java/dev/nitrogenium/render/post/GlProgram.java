package dev.nitrogenium.render.post;

import dev.nitrogenium.Nitrogenium;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLCapabilities;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A small raw-GL shader program with a uniform location cache. Sources may {@code #include "x"}
 * other files of the shader folder; defines are inserted right after {@code #version}.
 * No GL object outlives a failed compile or link. Where the driver offers parallel shader
 * compilation (KHR/ARB_parallel_shader_compile) a program can be built without blocking the frame:
 * {@link #begin} starts it, {@link #ready} polls it.
 */
final class GlProgram {
	/** GL_COMPLETION_STATUS_KHR / _ARB (same value). */
	private static final int COMPLETION_STATUS = 0x91B1;
	private static final Pattern INCLUDE = Pattern.compile("(?m)^[ \\t]*#include[ \\t]+\"([^\"]+)\"[ \\t]*$");
	/** -1 unknown, 0 no, 1 yes. */
	private static int parallel = -1;

	final int id;
	final String name;
	private int vs, fs;
	private final Map<String, Integer> locations = new HashMap<>();

	private GlProgram(int id, String name, int vs, int fs) {
		this.id = id;
		this.name = name;
		this.vs = vs;
		this.fs = fs;
	}

	/** Source of a shader file with its {@code #include}s inlined (each file once). */
	static String source(String name) throws IOException {
		return resolve(name, read(name), new java.util.HashSet<>());
	}

	private static String read(String name) throws IOException {
		try (InputStream in = GlProgram.class.getResourceAsStream("/assets/nitrogenium/nitroshaders/" + name)) {
			if (in == null) throw new IOException("missing shader " + name);
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static String resolve(String name, String src, java.util.Set<String> seen) throws IOException {
		Matcher m = INCLUDE.matcher(src);
		StringBuilder out = new StringBuilder(src.length() + 2048);
		int last = 0;
		while (m.find()) {
			out.append(src, last, m.start());
			String inc = m.group(1);
			if (seen.add(inc)) out.append(resolve(inc, read(inc), seen));
			last = m.end();
		}
		out.append(src, last, src.length());
		return out.toString();
	}

	/** Inserts {@code defines} after the {@code #version} line (or in front if there is none). */
	static String withDefines(String src, String defines) {
		if (defines == null || defines.isEmpty()) return src;
		int nl = src.indexOf('\n');
		return src.startsWith("#version") && nl > 0 ? src.substring(0, nl + 1) + defines + src.substring(nl + 1) : defines + src;
	}

	/** Compiles and links now (blocking). Throws with the driver's log on failure. */
	static GlProgram create(String name, String vertex, String fragment) {
		GlProgram p = begin(name, vertex, fragment);
		p.finish();
		return p;
	}

	/**
	 * Starts compiling and linking. With parallel compilation the driver works in the background and
	 * {@link #ready()} answers without waiting; otherwise the first {@link #ready()} blocks as before.
	 */
	static GlProgram begin(String name, String vertex, String fragment) {
		int vs = 0, fs = 0, p = 0;
		try {
			vs = shader(GL20.GL_VERTEX_SHADER, vertex);
			fs = shader(GL20.GL_FRAGMENT_SHADER, fragment);
			p = GL20.glCreateProgram();
			GL20.glAttachShader(p, vs);
			GL20.glAttachShader(p, fs);
			GL20.glLinkProgram(p);
			return new GlProgram(p, name, vs, fs);
		} catch (Throwable t) {
			if (p != 0) GL20.glDeleteProgram(p);
			if (vs != 0) GL20.glDeleteShader(vs);
			if (fs != 0) GL20.glDeleteShader(fs);
			throw t;
		}
	}

	private static int shader(int type, String src) {
		int s = GL20.glCreateShader(type);
		GL20.glShaderSource(s, src);
		GL20.glCompileShader(s);
		return s;
	}

	/** True once linked; throws (and frees everything) if compiling or linking failed. */
	boolean ready() {
		if (vs == 0 && fs == 0) return true;
		if (parallelSupported() && GL20.glGetProgrami(id, COMPLETION_STATUS) == GL11.GL_FALSE) return false;
		finish();
		return true;
	}

	private void finish() {
		if (vs == 0 && fs == 0) return;
		String error = null;
		if (GL20.glGetShaderi(vs, GL20.GL_COMPILE_STATUS) == 0) {
			error = "compile failed for " + name + ".vsh: " + GL20.glGetShaderInfoLog(vs);
		} else if (GL20.glGetShaderi(fs, GL20.GL_COMPILE_STATUS) == 0) {
			error = "compile failed for " + name + ".fsh: " + GL20.glGetShaderInfoLog(fs);
		} else if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) == 0) {
			error = "link failed for " + name + ": " + GL20.glGetProgramInfoLog(id);
		}
		GL20.glDetachShader(id, vs);
		GL20.glDetachShader(id, fs);
		GL20.glDeleteShader(vs);
		GL20.glDeleteShader(fs);
		vs = 0;
		fs = 0;
		if (error != null) {
			GL20.glDeleteProgram(id);
			throw new IllegalStateException(error);
		}
	}

	/**
	 * Whether the driver compiles in the background. Asks it for all its compiler threads once
	 * (the extensions leave the default thread count to the implementation, often 0 or 1).
	 */
	static boolean parallelSupported() {
		if (parallel == -1) {
			parallel = 0;
			try {
				GLCapabilities caps = GL.getCapabilities();
				if (caps.GL_KHR_parallel_shader_compile) {
					org.lwjgl.opengl.KHRParallelShaderCompile.glMaxShaderCompilerThreadsKHR(0xFFFFFFFF);
					parallel = 1;
				} else if (caps.GL_ARB_parallel_shader_compile) {
					org.lwjgl.opengl.ARBParallelShaderCompile.glMaxShaderCompilerThreadsARB(0xFFFFFFFF);
					parallel = 1;
				}
			} catch (Throwable t) {
				parallel = 0;
			}
			if (parallel == 1) Nitrogenium.LOGGER.info("[Nitrogenium] Parallel shader compilation available");
		}
		return parallel == 1;
	}

	int loc(String name) {
		Integer l = locations.get(name);
		if (l == null) {
			l = GL20.glGetUniformLocation(id, name);
			locations.put(name, l);
		}
		return l;
	}

	void set(String name, float v) {
		int l = loc(name);
		if (l >= 0) GL20.glUniform1f(l, v);
	}

	void set(String name, int v) {
		int l = loc(name);
		if (l >= 0) GL20.glUniform1i(l, v);
	}

	void set(String name, float x, float y) {
		int l = loc(name);
		if (l >= 0) GL20.glUniform2f(l, x, y);
	}

	void set(String name, float x, float y, float z) {
		int l = loc(name);
		if (l >= 0) GL20.glUniform3f(l, x, y, z);
	}

	void set(String name, float[] mat4) {
		int l = loc(name);
		if (l >= 0) GL20.glUniformMatrix4fv(l, false, mat4);
	}

	void delete() {
		try {
			if (vs != 0) GL20.glDeleteShader(vs);
			if (fs != 0) GL20.glDeleteShader(fs);
			vs = 0;
			fs = 0;
			GL20.glDeleteProgram(id);
		} catch (Throwable t) {
			Nitrogenium.LOGGER.debug("[Nitrogenium] program delete failed", t);
		}
	}
}
