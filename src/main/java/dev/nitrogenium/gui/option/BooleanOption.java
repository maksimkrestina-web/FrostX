package dev.nitrogenium.gui.option;

import net.minecraft.text.Text;

import java.util.function.Consumer;
import java.util.function.Supplier;

public final class BooleanOption extends NitrogeniumOption<Boolean> {
	public BooleanOption(String key, Supplier<Boolean> getter, Consumer<Boolean> setter, Impact impact) {
		super(key, getter, setter, impact);
	}

	@Override
	public Kind kind() {
		return Kind.TOGGLE;
	}

	@Override
	public boolean isOn() {
		return get();
	}

	@Override
	public void toggle() {
		set(!get());
	}

	@Override
	public Text valueText() {
		return Text.translatable(get() ? "options.on" : "options.off");
	}
}
