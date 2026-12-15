package dev.frostx.gui.option;

import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;

import java.util.function.Consumer;
import java.util.function.DoubleFunction;
import java.util.function.Supplier;

/** Numeric slider with snapping. Integer config fields use {@link #ofInt}. */
public final class SliderOption extends FrostXOption<Double> {
	private final double min;
	private final double max;
	private final double step;
	private final DoubleFunction<Text> format;

	public SliderOption(String key, double min, double max, double step, DoubleFunction<Text> format,
			Supplier<Double> getter, Consumer<Double> setter, Impact impact) {
		super(key, getter, setter, impact);
		this.min = min;
		this.max = max;
		this.step = step;
		this.format = format;
	}

	public static SliderOption ofInt(String key, int min, int max, int step, DoubleFunction<Text> format,
			Supplier<Integer> getter, Consumer<Integer> setter, Impact impact) {
		return new SliderOption(key, min, max, step, format,
				() -> (double) getter.get(), v -> setter.accept((int) Math.round(v)), impact);
	}

	private double snap(double raw) {
		double snapped = min + Math.round((raw - min) / step) * step;
		return Math.max(min, Math.min(max, snapped));
	}

	private double toNormalized(double v) {
		return max <= min ? 0.0 : (Math.max(min, Math.min(max, v)) - min) / (max - min);
	}

	@Override
	public ClickableWidget createWidget(int x, int y, int width) {
		Slider slider = new Slider(x, y, width, toNormalized(get()));
		slider.setTooltip(tooltip());
		return slider;
	}

	private final class Slider extends SliderWidget {
		Slider(int x, int y, int width, double normalized) {
			super(x, y, width, 20, Text.empty(), normalized);
			updateMessage();
		}

		private double current() {
			SliderOption o = SliderOption.this;
			return o.snap(o.min + this.value * (o.max - o.min));
		}

		@Override
		protected void updateMessage() {
			SliderOption o = SliderOption.this;
			this.setMessage(o.label().append(": ").append(o.format.apply(current())));
		}

		@Override
		protected void applyValue() {
			SliderOption.this.set(current());
		}
	}
}
