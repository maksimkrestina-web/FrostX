package dev.nitrogenium.gui.theme;

/** The colours a style can have: what shines, what shines most, and the dark below everything. */
public enum Palette {
	ICE(0x38bdf8, 0x7dd3fc, 0x0b1017),
	EMERALD(0x10b981, 0x6ee7b7, 0x0a1412),
	VIOLET(0x8b5cf6, 0xc4b5fd, 0x100d1a),
	SUNSET(0xf97316, 0xfdba74, 0x17110c),
	ROSE(0xf43f5e, 0xfda4af, 0x170d12),
	GOLD(0xeab308, 0xfde047, 0x14120b),
	GRAPHITE(0x94a3b8, 0xe2e8f0, 0x101215);

	public final int accent, bright, base;

	Palette(int accent, int bright, int base) {
		this.accent = accent;
		this.bright = bright;
		this.base = base;
	}
}
