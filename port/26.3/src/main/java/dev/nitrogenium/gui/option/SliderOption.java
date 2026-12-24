package dev.nitrogenium.gui.option;

import java.util.function.Consumer;
import java.util.function.DoubleFunction;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/** Numeric slider with snapping. Integer config fields use {@link #ofInt}. */
public final class SliderOption extends NitrogeniumOption<Double> {
	private final double min;
	private final double max;
	private final double step;
	private final DoubleFunction<Component> format;
	private double previewValue = Double.NaN;

	public SliderOption(String key, double min, double max, double step, DoubleFunction<Component> format,
			Supplier<Double> getter, Consumer<Double> setter, Impact impact) {
		super(key, getter, setter, impact);
		this.min = min;
		this.max = max;
		this.step = step;
		this.format = format;
	}

	public static SliderOption ofInt(String key, int min, int max, int step, DoubleFunction<Component> format,
			Supplier<Integer> getter, Consumer<Integer> setter, Impact impact) {
		return new SliderOption(key, min, max, step, format,
				() -> (double) getter.get(), v -> setter.accept((int) Math.round(v)), impact);
	}

	private double snap(double raw) {
		double snapped = min + Math.round((raw - min) / step) * step;
		return Math.max(min, Math.min(max, snapped));
	}

	private double current() {
		return Double.isNaN(previewValue) ? get() : previewValue;
	}

	@Override
	public Kind kind() {
		return Kind.SLIDER;
	}

	@Override
	public double progress() {
		return max <= min ? 0.0 : (Math.max(min, Math.min(max, current())) - min) / (max - min);
	}

	@Override
	public void preview(double progress) {
		previewValue = snap(min + Math.max(0.0, Math.min(1.0, progress)) * (max - min));
	}

	@Override
	public void commit() {
		if (!Double.isNaN(previewValue)) {
			set(previewValue);
			previewValue = Double.NaN;
		}
	}

	@Override
	public void step(int direction) {
		previewValue = Double.NaN;
		set(snap(get() + (direction < 0 ? -step : step)));
	}

	@Override
	public Component valueText() {
		return format.apply(current());
	}
}
