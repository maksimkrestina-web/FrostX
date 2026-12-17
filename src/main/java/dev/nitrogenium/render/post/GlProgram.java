package dev.nitrogenium.render.post;

import dev.nitrogenium.Nitrogenium;
import org.lwjgl.opengl.GL20;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** A small raw-GL shader program with a uniform location cache. */
final class GlProgram {
	final int id;
	private final Map<String, Integer> locations = new HashMap<>();

	private GlProgram(int id) {
		this.id = id;
	}

	static String source(String name) throws IOException {
		try (InputStream in = GlProgram.class.getResourceAsStream("/assets/nitrogenium/nitroshaders/" + name)) {
			if (in == null) throw new IOException("missing shader " + name);
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	static GlProgram create(String name, String vertex, String fragment) {
		int vs = compile(name + ".vsh", GL20.GL_VERTEX_SHADER, vertex);
		int fs = compile(name + ".fsh", GL20.GL_FRAGMENT_SHADER, fragment);
		int p = GL20.glCreateProgram();
		GL20.glAttachShader(p, vs);
		GL20.glAttachShader(p, fs);
		GL20.glLinkProgram(p);
		GL20.glDetachShader(p, vs);
		GL20.glDetachShader(p, fs);
		GL20.glDeleteShader(vs);
		GL20.glDeleteShader(fs);
		if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == 0) {
			String log = GL20.glGetProgramInfoLog(p);
			GL20.glDeleteProgram(p);
			throw new IllegalStateException("link failed for " + name + ": " + log);
		}
		return new GlProgram(p);
	}

	private static int compile(String name, int type, String src) {
		int s = GL20.glCreateShader(type);
		GL20.glShaderSource(s, src);
		GL20.glCompileShader(s);
		if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == 0) {
			String log = GL20.glGetShaderInfoLog(s);
			GL20.glDeleteShader(s);
			throw new IllegalStateException("compile failed for " + name + ": " + log);
		}
		return s;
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
			GL20.glDeleteProgram(id);
		} catch (Throwable t) {
			Nitrogenium.LOGGER.debug("[Nitrogenium] program delete failed", t);
		}
	}
}
