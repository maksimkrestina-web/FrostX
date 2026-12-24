package dev.nitrogenium.render.post;

import dev.nitrogenium.Nitrogenium;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GLCapabilities;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A small raw-GL shader program with a uniform cache.
 * No GL object outlives a failed compile or link. Where the driver offers parallel shader
 * compilation (KHR/ARB_parallel_shader_compile) a program can be built without blocking the frame:
 * {@link #begin} starts it, {@link #ready} polls it.
 * <p>
 * Uniform values are remembered per program and only sent when they change: most of the ~90 values
 * the passes set every frame stay the same for minutes, and every {@code glUniform*} is a call into
 * the driver (through a GL translator on Android, often several).
 * <p>
 * On a compile error the message names the shader, the driver's first error and the source line it
 * points to (with includes inlined, the driver's line numbers would otherwise be hard to follow);
 * the full log goes to the game log.
 */
public final class GlProgram {
	/** GL_COMPLETION_STATUS_KHR / _ARB (same value). */
	private static final int COMPLETION_STATUS = 0x91B1;
	/**
	 * Source line numbers in driver logs: Mesa "0:12(5)", NVIDIA "0(12)", AMD/Intel "ERROR: 0:12:".
	 * Group 1 or 2 is the line.
	 */
	private static final Pattern LOG_LINE = Pattern.compile("(?:^|[^0-9])0:(\\d+)|(?:^|[^0-9])0\\((\\d+)\\)");
	/** -1 unknown, 0 no, 1 yes. */
	private static int parallel = -1;

	public final int id;
	public final String name;
	private int vs, fs;
	/** Kept until the build finished, for error messages. */
	private String vertexSource, fragmentSource;
	private final Map<String, Slot> slots = new HashMap<>();

	/** One uniform: its location and the value last sent. */
	private static final class Slot {
		final int loc;
		boolean valid;
		int a, b, c, d;
		float[] matrix;

		Slot(int loc) {
			this.loc = loc;
		}
	}

	private GlProgram(int id, String name, int vs, int fs, String vertexSource, String fragmentSource) {
		this.id = id;
		this.name = name;
		this.vs = vs;
		this.fs = fs;
		this.vertexSource = vertexSource;
		this.fragmentSource = fragmentSource;
	}

	/** Compiles and links now (blocking). Throws with the driver's log on failure. {@code attributes}: names, by their place. */
	public static GlProgram create(String name, String vertex, String fragment, String... attributes) {
		GlProgram p = begin(name, vertex, fragment, attributes);
		p.finish();
		return p;
	}

	/**
	 * Starts compiling and linking. With parallel compilation the driver works in the background and
	 * {@link #ready()} answers without waiting; otherwise the first {@link #ready()} blocks as before.
	 */
	public static GlProgram begin(String name, String vertex, String fragment, String... attributes) {
		int vs = 0, fs = 0, p = 0;
		try {
			vs = shader(GL20.GL_VERTEX_SHADER, vertex);
			fs = shader(GL20.GL_FRAGMENT_SHADER, fragment);
			p = GL20.glCreateProgram();
			if (p == 0) throw new IllegalStateException("glCreateProgram failed for " + name + " (no GL context?)");
			GL20.glAttachShader(p, vs);
			GL20.glAttachShader(p, fs);
			for (int i = 0; i < attributes.length; i++) GL20.glBindAttribLocation(p, i, attributes[i]);
			GL20.glLinkProgram(p);
			return new GlProgram(p, name, vs, fs, vertex, fragment);
		} catch (Throwable t) {
			if (p != 0) GL20.glDeleteProgram(p);
			if (vs != 0) GL20.glDeleteShader(vs);
			if (fs != 0) GL20.glDeleteShader(fs);
			throw t;
		}
	}

	private static int shader(int type, String src) {
		int s = GL20.glCreateShader(type);
		if (s == 0) throw new IllegalStateException("glCreateShader failed (no GL context?)");
		GL20.glShaderSource(s, src);
		GL20.glCompileShader(s);
		return s;
	}

	/** True once linked; throws (and frees everything) if compiling or linking failed. */
	public boolean ready() {
		if (vs == 0 && fs == 0) return true;
		if (parallelSupported() && GL20.glGetProgrami(id, COMPLETION_STATUS) == GL11.GL_FALSE) return false;
		finish();
		return true;
	}

	/** Waits for the driver; throws with its words if compiling or linking failed. */
	public void finish() {
		if (vs == 0 && fs == 0) return;
		String error = null;
		String log = null;
		if (GL20.glGetShaderi(vs, GL20.GL_COMPILE_STATUS) == 0) {
			log = GL20.glGetShaderInfoLog(vs);
			error = "compile failed for " + name + ".vsh: " + describe(log, vertexSource);
		} else if (GL20.glGetShaderi(fs, GL20.GL_COMPILE_STATUS) == 0) {
			log = GL20.glGetShaderInfoLog(fs);
			error = "compile failed for " + name + ".fsh: " + describe(log, fragmentSource);
		} else if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) == 0) {
			log = GL20.glGetProgramInfoLog(id);
			error = "link failed for " + name + ": " + describe(log, null);
		}
		GL20.glDetachShader(id, vs);
		GL20.glDetachShader(id, fs);
		GL20.glDeleteShader(vs);
		GL20.glDeleteShader(fs);
		vs = 0;
		fs = 0;
		vertexSource = null;
		fragmentSource = null;
		if (error != null) {
			Nitrogenium.LOGGER.error("[Nitrogenium] Shader {} failed, driver log:\n{}", name, log == null || log.isBlank() ? "(empty)" : log);
			GL20.glDeleteProgram(id);
			throw new IllegalStateException(error);
		}
	}

	/**
	 * One line for the options screen: the driver's first error line and, where the log names one,
	 * the source line it points to (up to two different lines).
	 */
	static String describe(String log, String source) {
		if (log == null || log.isBlank()) return "(the driver gave no reason)";
		String first = log.strip();
		int nl = first.indexOf('\n');
		if (nl > 0) first = first.substring(0, nl).strip();
		if (first.length() > 200) first = first.substring(0, 200) + "...";
		if (source == null) return first;
		String[] lines = source.split("\n", -1);
		Set<Integer> numbers = new LinkedHashSet<>();
		Matcher m = LOG_LINE.matcher(log);
		while (m.find() && numbers.size() < 2) {
			String g = m.group(1) != null ? m.group(1) : m.group(2);
			try {
				numbers.add(Integer.parseInt(g));
			} catch (NumberFormatException ignored) {
				// not a line number
			}
		}
		StringBuilder sb = new StringBuilder(first);
		for (int n : numbers) {
			if (n >= 1 && n <= lines.length) {
				String code = lines[n - 1].strip();
				if (code.length() > 120) code = code.substring(0, 120) + "...";
				sb.append(" | line ").append(n).append(": ").append(code);
			}
		}
		return sb.toString();
	}

	/**
	 * Whether the driver compiles in the background. Asks it for all its compiler threads once
	 * (the extensions leave the default thread count to the implementation, often 0 or 1).
	 */
	public static boolean parallelSupported() {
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

	private Slot slot(String name) {
		Slot s = slots.get(name);
		if (s == null) {
			s = new Slot(GL20.glGetUniformLocation(id, name));
			slots.put(name, s);
		}
		return s;
	}

	public int loc(String name) {
		return slot(name).loc;
	}

	/**
	 * Forgets the values sent, so the next {@code set} calls upload again. Only needed if something
	 * other than this class changes the program's uniforms (nothing does today).
	 */
	void invalidateValues() {
		for (Slot s : slots.values()) s.valid = false;
	}

	public void set(String name, float v) {
		Slot s = slot(name);
		if (s.loc < 0) return;
		int bits = Float.floatToRawIntBits(v);
		if (s.valid && s.a == bits) return;
		GL20.glUniform1f(s.loc, v);
		s.a = bits;
		s.valid = true;
	}

	public void set(String name, int v) {
		Slot s = slot(name);
		if (s.loc < 0) return;
		if (s.valid && s.a == v) return;
		GL20.glUniform1i(s.loc, v);
		s.a = v;
		s.valid = true;
	}

	public void set(String name, int x, int y) {
		Slot s = slot(name);
		if (s.loc < 0 || s.valid && s.a == x && s.b == y) return;
		GL20.glUniform2i(s.loc, x, y);
		s.a = x;
		s.b = y;
		s.valid = true;
	}

	public void set(String name, int x, int y, int z) {
		Slot s = slot(name);
		if (s.loc < 0 || s.valid && s.a == x && s.b == y && s.c == z) return;
		GL20.glUniform3i(s.loc, x, y, z);
		s.a = x;
		s.b = y;
		s.c = z;
		s.valid = true;
	}

	public void set(String name, float x, float y) {
		Slot s = slot(name);
		if (s.loc < 0) return;
		int bx = Float.floatToRawIntBits(x), by = Float.floatToRawIntBits(y);
		if (s.valid && s.a == bx && s.b == by) return;
		GL20.glUniform2f(s.loc, x, y);
		s.a = bx;
		s.b = by;
		s.valid = true;
	}

	public void set(String name, float x, float y, float z) {
		Slot s = slot(name);
		if (s.loc < 0) return;
		int bx = Float.floatToRawIntBits(x), by = Float.floatToRawIntBits(y), bz = Float.floatToRawIntBits(z);
		if (s.valid && s.a == bx && s.b == by && s.c == bz) return;
		GL20.glUniform3f(s.loc, x, y, z);
		s.a = bx;
		s.b = by;
		s.c = bz;
		s.valid = true;
	}

	public void set(String name, float x, float y, float z, float w) {
		Slot s = slot(name);
		if (s.loc < 0) return;
		int bx = Float.floatToRawIntBits(x), by = Float.floatToRawIntBits(y), bz = Float.floatToRawIntBits(z), bw = Float.floatToRawIntBits(w);
		if (s.valid && s.a == bx && s.b == by && s.c == bz && s.d == bw) return;
		GL20.glUniform4f(s.loc, x, y, z, w);
		s.a = bx;
		s.b = by;
		s.c = bz;
		s.d = bw;
		s.valid = true;
	}

	public void set(String name, float[] mat4) {
		Slot s = slot(name);
		if (s.loc < 0) return;
		if (s.valid && Arrays.equals(s.matrix, mat4)) return;
		GL20.glUniformMatrix4fv(s.loc, false, mat4);
		if (s.matrix == null || s.matrix.length != mat4.length) s.matrix = new float[mat4.length];
		System.arraycopy(mat4, 0, s.matrix, 0, mat4.length);
		s.valid = true;
	}

	public void delete() {
		try {
			if (vs != 0) GL20.glDeleteShader(vs);
			if (fs != 0) GL20.glDeleteShader(fs);
			vs = 0;
			fs = 0;
			vertexSource = null;
			fragmentSource = null;
			slots.clear();
			GL20.glDeleteProgram(id);
		} catch (Throwable t) {
			Nitrogenium.LOGGER.debug("[Nitrogenium] program delete failed", t);
		}
	}
}
