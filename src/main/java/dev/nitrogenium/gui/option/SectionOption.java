package dev.nitrogenium.gui.option;

import net.minecraft.text.Text;

/** Section title in an options page; tapping it folds or unfolds the options that follow. */
public final class SectionOption implements OptionControl {
	private static final Impact NONE = Impact.of(Impact.Level.NONE, Impact.Target.NONE, Impact.Level.NONE);
	private final String key;
	private final boolean collapsed;

	public SectionOption(String key, boolean collapsedByDefault) {
		this.key = key;
		this.collapsed = collapsedByDefault;
	}

	public SectionOption(String key) {
		this(key, false);
	}

	public String key() {
		return key;
	}

	@Override
	public Kind kind() {
		return Kind.HEADER;
	}

	@Override
	public Text label() {
		return Text.translatable("nitrogenium.section." + key);
	}

	@Override
	public Text valueText() {
		return Text.empty();
	}

	@Override
	public Text description() {
		return Text.empty();
	}

	@Override
	public Text recommendation() {
		return Text.empty();
	}

	@Override
	public Impact impact() {
		return NONE;
	}

	@Override
	public boolean pending() {
		return false;
	}

	@Override
	public boolean collapsedByDefault() {
		return collapsed;
	}
}
