package dev.frostx.gui.option;

import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** Cycles through a fixed list of values on each tap (touch friendly, no dropdowns). */
public final class CycleOption<T> extends FrostXOption<T> {
	private final List<T> values;
	private final Function<T, Text> valueText;

	public CycleOption(String key, List<T> values, Function<T, Text> valueText,
			Supplier<T> getter, Consumer<T> setter, Impact impact) {
		super(key, getter, setter, impact);
		this.values = List.copyOf(values);
		this.valueText = valueText;
	}

	private Text message() {
		return label().append(": ").append(valueText.apply(get()).copy().formatted(Formatting.AQUA));
	}

	@Override
	public ClickableWidget createWidget(int x, int y, int width) {
		return ButtonWidget.builder(message(), button -> {
					int idx = values.indexOf(get());
					set(values.get((idx + 1) % values.size()));
					button.setMessage(message());
				})
				.dimensions(x, y, width, 20)
				.tooltip(tooltip())
				.build();
	}
}
