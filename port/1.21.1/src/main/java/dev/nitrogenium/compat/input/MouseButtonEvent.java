package dev.nitrogenium.compat.input;

/** 1.21.8 has no input event records (added in 1.21.9): the mod's screens use this stand-in. */
public record MouseButtonEvent(double x, double y, int button) {
}
