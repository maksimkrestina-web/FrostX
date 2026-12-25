package dev.nitrogenium.gui.option;

import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;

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
	public Component valueText() {
		return Component.translatable(get() ? "options.on" : "options.off");
	}
}
