package dev.nitrogenium.gui.option;

import net.minecraft.text.Text;

/**
 * One option card in the CryoGlass screen, independent of where the value is stored
 * (Nitrogenium config or a vanilla {@code SimpleOption}).
 */
public interface OptionControl {
	enum Kind { TOGGLE, SLIDER, CYCLE, ACTION }

	Kind kind();

	Text label();

	/** Current value as short text (sliders show the preview value while dragging). */
	Text valueText();

	Text description();

	Text recommendation();

	Impact impact();

	/** True if the option's subsystem ships in a later Nitrogenium module. */
	boolean pending();

	// TOGGLE
	default boolean isOn() {
		return false;
	}

	default void toggle() {
	}

	// SLIDER: progress is 0..1
	default double progress() {
		return 0.0;
	}

	/** Updates the displayed value while dragging without applying it. */
	default void preview(double progress) {
	}

	/** Applies the previewed value (on release), so expensive options reload only once. */
	default void commit() {
	}

	/** Moves a slider by whole steps (tap on the left/right half of the track edge). */
	default void step(int direction) {
	}

	// CYCLE
	default void cycle(int direction) {
	}
}
