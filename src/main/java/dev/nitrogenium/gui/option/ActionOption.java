package dev.nitrogenium.gui.option;

import net.minecraft.text.Text;

/** A card with a button (for example "Arrange panels"); tapping it runs the action. */
public final class ActionOption extends NitrogeniumOption<Boolean> {
	private final Runnable action;

	public ActionOption(String key, Runnable action, Impact impact) {
		super(key, () -> Boolean.FALSE, v -> {
		}, impact);
		this.action = action;
	}

	@Override
	public boolean resettable() {
		return false;
	}

	@Override
	public Kind kind() {
		return Kind.ACTION;
	}

	@Override
	public void cycle(int direction) {
		action.run();
	}

	@Override
	public Text valueText() {
		return Text.translatable("nitrogenium.option." + key + ".button");
	}
}
