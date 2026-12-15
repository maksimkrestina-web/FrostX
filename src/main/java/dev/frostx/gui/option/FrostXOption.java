package dev.frostx.gui.option;

import net.minecraft.text.MutableText;
import net.minecraft.text.Text;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Base class for options stored in {@code config/frostx.json}.
 * Getter/setter always go through {@code FrostXConfig.get()} so Undo/Reset (which swap the
 * config instance) are picked up immediately.
 */
public abstract class FrostXOption<T> implements OptionControl {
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
	 * UI says so, instead of pretending the option already changes anything.
	 */
	public FrostXOption<T> markPending() {
		this.pending = true;
		return this;
	}

	@Override
	public boolean pending() {
		return pending;
	}

	@Override
	public MutableText label() {
		return Text.translatable("frostx.option." + key);
	}

	private Supplier<Text> status;

	/** Adds a live status line under the description (e.g. "active" / "after restart"). */
	public FrostXOption<T> withStatus(Supplier<Text> status) {
		this.status = status;
		return this;
	}

	@Override
	public Text description() {
		MutableText t = Text.translatable("frostx.option." + key + ".desc");
		if (status != null) t.append("\n").append(status.get());
		return t;
	}

	@Override
	public Text recommendation() {
		return Text.translatable("frostx.option." + key + ".rec");
	}

	@Override
	public Impact impact() {
		return impact;
	}

	protected T get() {
		return getter.get();
	}

	protected void set(T value) {
		setter.accept(value);
	}
}
