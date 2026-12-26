package dev.nitrogenium.gui.option;

import net.minecraft.network.chat.Component;

/**
 * One option card in the CryoGlass screen, independent of where the value is stored
 * (Nitrogenium config or a vanilla {@code SimpleOption}).
 */
public interface OptionControl {
	enum Kind { TOGGLE, SLIDER, CYCLE, ACTION, HEADER, CHOICE }

	Kind kind();

	Component label();

	/** Current value as short text (sliders show the preview value while dragging). */
	Component valueText();

	Component description();

	Component recommendation();

	Impact impact();

	/** True if the option's subsystem ships in a later Nitrogenium module. */
	boolean pending();

	/** Whether the option has a default it can go back to (sections and buttons do not). */
	default boolean resettable() {
		return false;
	}

	/** True when the current value equals the default (or there is no default). */
	default boolean isDefault() {
		return true;
	}

	/** Puts the default value back. */
	default void resetToDefault() {
	}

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

	// CHOICE: a row of chips, one per value
	default int choiceCount() {
		return 0;
	}

	default Component choiceLabel(int index) {
		return Component.empty();
	}

	/** Index of the current value, or -1 when none of the chips matches (e.g. "Custom"). */
	default int choiceIndex() {
		return -1;
	}

	default void choose(int index) {
	}

	// HEADER: section title that folds the options below it
	default boolean collapsedByDefault() {
		return false;
	}
}
