package dev.nitrogenium.gui.option;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/** Cycles through a fixed list of values on each tap (touch friendly, no dropdowns). */
public final class CycleOption<T> extends NitrogeniumOption<T> {
	private final List<T> values;
	private final Function<T, Component> valueText;

	public CycleOption(String key, List<T> values, Function<T, Component> valueText,
			Supplier<T> getter, Consumer<T> setter, Impact impact) {
		super(key, getter, setter, impact);
		this.values = List.copyOf(values);
		this.valueText = valueText;
	}

	@Override
	public Kind kind() {
		return Kind.CYCLE;
	}

	@Override
	public void cycle(int direction) {
		int idx = values.indexOf(get());
		int n = values.size();
		int next = idx < 0 ? 0 : Math.floorMod(idx + (direction < 0 ? -1 : 1), n);
		set(values.get(next));
	}

	@Override
	public Component valueText() {
		return valueText.apply(get());
	}
}
