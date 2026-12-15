package dev.frostx.gui.option;

import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Base class for options stored in {@code config/frostx.json}.
 * Getter/setter always go through {@code FrostXConfig.get()} so Undo/Reset (which swap the
 * config instance) are picked up immediately.
 */
public abstract class FrostXOption<T> implements OptionEntry {
	protected final String key;
	protected final Supplier<T> getter;
	protected final Consumer<T> setter;
	private final Impact impact;
	private boolean pending;

	protected FrostXOption(String key, Supplier<T> getter, Consumer<T> setter, Impact impact) {
		this.key = key;
		this.getter = getter;
		this.setter = setter;
		this.impact = impact;
	}

	/**
	 * Marks options whose subsystem ships in a later FrostX module: the value is stored and the
	 * tooltip says so, instead of pretending the option already changes anything.
	 */
	public FrostXOption<T> pending() {
		this.pending = true;
		return this;
	}

	public MutableText label() {
		return Text.translatable("frostx.option." + key);
	}

	protected Tooltip tooltip() {
		MutableText t = Text.translatable("frostx.option." + key + ".desc");
		t.append("\n\n");
		t.append(impact.lines());
		if (pending) {
			t.append("\n\n");
			t.append(Text.translatable("frostx.status.pending").formatted(Formatting.GOLD));
		}
		return Tooltip.of(t);
	}

	protected T get() {
		return getter.get();
	}

	protected void set(T value) {
		setter.accept(value);
	}
}
