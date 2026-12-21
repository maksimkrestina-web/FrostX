package dev.nitrogenium.gui.option;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

/** All values side by side as chips; one tap picks one. For the few choices that matter most. */
public final class ChoiceOption<T> extends NitrogeniumOption<T> {
	private final List<T> values;
	private final Function<T, Component> valueText;
	private final Supplier<Component> fallback;

	public ChoiceOption(String key, List<T> values, Function<T, Component> valueText, Supplier<T> getter, Consumer<T> setter,
			Impact impact, Supplier<Component> whenNone) {
		super(key, getter, setter, impact);
		this.values = List.copyOf(values);
		this.valueText = valueText;
		this.fallback = whenNone;
	}

	@Override
	public Kind kind() {
		return Kind.CHOICE;
	}

	@Override
	public int choiceCount() {
		return values.size();
	}

	@Override
	public Component choiceLabel(int index) {
		return valueText.apply(values.get(index));
	}

	@Override
	public int choiceIndex() {
		T v = get();
		return v == null ? -1 : values.indexOf(v);
	}

	@Override
	public void choose(int index) {
		if (index >= 0 && index < values.size()) set(values.get(index));
	}

	@Override
	public void cycle(int direction) {
		int i = choiceIndex();
		choose(Math.floorMod((i < 0 ? 0 : i) + (direction < 0 ? -1 : 1), values.size()));
	}

	@Override
	public Component valueText() {
		int i = choiceIndex();
		if (i >= 0) return choiceLabel(i);
		return fallback != null ? fallback.get() : Component.empty();
	}
}
