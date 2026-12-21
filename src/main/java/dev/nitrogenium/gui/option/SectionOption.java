package dev.nitrogenium.gui.option;

import net.minecraft.network.chat.Component;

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
	public Component label() {
		return Component.translatable("nitrogenium.section." + key);
	}

	@Override
	public Component valueText() {
		return Component.empty();
	}

	@Override
	public Component description() {
		return Component.empty();
	}

	@Override
	public Component recommendation() {
		return Component.empty();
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
