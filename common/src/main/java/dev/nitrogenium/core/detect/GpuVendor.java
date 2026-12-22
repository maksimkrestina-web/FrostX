package dev.nitrogenium.core.detect;

import java.util.Locale;

public enum GpuVendor {
	ADRENO("Adreno", true),
	MALI("Mali", true),
	POWERVR("PowerVR", true),
	XCLIPSE("Xclipse", true),
	NVIDIA("NVIDIA", false),
	AMD("AMD", false),
	INTEL("Intel", false),
	UNKNOWN("Unknown", true);

	private final String displayName;
	private final boolean tileBased;

	GpuVendor(String displayName, boolean tileBased) {
		this.displayName = displayName;
		this.tileBased = tileBased;
	}

	public String displayName() {
		return displayName;
	}

	/** Tile-based deferred renderers punish overdraw and full-resolution rendering. */
	public boolean isTileBased() {
		return tileBased;
	}

	static GpuVendor match(String text) {
		if (text == null) return UNKNOWN;
		String t = text.toLowerCase(Locale.ROOT);
		if (t.contains("adreno") || t.contains("qualcomm")) return ADRENO;
		if (t.contains("mali") || t.contains("immortalis")) return MALI;
		if (t.contains("powervr") || t.contains("imagination")) return POWERVR;
		if (t.contains("xclipse")) return XCLIPSE;
		if (t.contains("nvidia") || t.contains("geforce")) return NVIDIA;
		if (t.contains("radeon") || t.contains("amd")) return AMD;
		if (t.contains("intel")) return INTEL;
		return UNKNOWN;
	}
}
