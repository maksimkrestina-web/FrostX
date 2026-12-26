package dev.nitrogenium.render.light;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The mod's GLSL files ({@code assets/nitrogenium/light}) with their {@code #include}s put in (each file once). */
public final class ShaderFiles {
	private static final Pattern INCLUDE = Pattern.compile("(?m)^[ \\t]*#include[ \\t]+\"([^\"]+)\"[ \\t]*$");

	private ShaderFiles() {
	}

	public static String source(String name) throws IOException {
		Set<String> seen = new HashSet<>();
		seen.add(name);
		return resolve(read(name), seen);
	}

	private static String read(String name) throws IOException {
		try (InputStream in = ShaderFiles.class.getResourceAsStream("/assets/nitrogenium/light/" + name)) {
			if (in == null) throw new IOException("missing shader " + name);
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static String resolve(String src, Set<String> seen) throws IOException {
		Matcher m = INCLUDE.matcher(src);
		StringBuilder out = new StringBuilder(src.length() + 4096);
		int last = 0;
		while (m.find()) {
			out.append(src, last, m.start());
			String inc = m.group(1);
			if (seen.add(inc)) out.append(resolve(read(inc), seen));
			last = m.end();
		}
		return out.append(src, last, src.length()).toString();
	}

	/** Puts {@code defines} after the {@code #version} line (or in front if there is none). */
	public static String withDefines(String src, String defines) {
		if (defines == null || defines.isEmpty()) return src;
		int at = src.indexOf("#version");
		int nl = at < 0 ? -1 : src.indexOf('\n', at);
		return nl > 0 ? src.substring(0, nl + 1) + defines + src.substring(nl + 1) : defines + src;
	}
}
