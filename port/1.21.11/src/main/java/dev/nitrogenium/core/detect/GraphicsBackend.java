package dev.nitrogenium.core.detect;

import java.util.Locale;

/** The OpenGL implementation or translation layer the game is actually talking to. */
public enum GraphicsBackend {
	GL4ES("GL4ES", true),
	MOBILEGLUES("MobileGlues", true),
	ANGLE("ANGLE", true),
	ZINK("Zink", true),
	VIRGL("VirGL", true),
	LTW("LTW", true),
	VULKAN("Vulkan", true),
	DESKTOP_GL("OpenGL", false),
	UNKNOWN("Unknown", true);

	private final String displayName;
	private final boolean translated;

	GraphicsBackend(String displayName, boolean translated) {
		this.displayName = displayName;
		this.translated = translated;
	}

	public String displayName() {
		return displayName;
	}

	/** True when desktop GL calls go through a GLES/Vulkan translation layer. */
	public boolean isTranslated() {
		return translated;
	}

	/** Matches GL strings ({@code GL_RENDERER}/{@code GL_VERSION}) or launcher renderer names. */
	static GraphicsBackend match(String text) {
		if (text == null || text.isEmpty()) return UNKNOWN;
		String t = text.toLowerCase(Locale.ROOT);
		if (t.contains("mobileglues") || t.contains("mobile glues")) return MOBILEGLUES;
		if (t.contains("gl4es") || t.contains("opengles2")) return GL4ES;
		if (t.contains("zink")) return ZINK;
		if (t.contains("virgl")) return VIRGL;
		if (t.contains("angle")) return ANGLE;
		if (t.contains("ltw")) return LTW;
		if (t.contains("vulkan")) return VULKAN;
		return UNKNOWN;
	}
}
