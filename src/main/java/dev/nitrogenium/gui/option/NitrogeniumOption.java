package dev.nitrogenium.gui.option;

import net.minecraft.text.MutableText;
import net.minecraft.text.Text;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Base class for options stored in {@code config/nitrogenium.json}.
 * Getter/setter always go through {@code NitrogeniumConfig.get()} so Undo/Reset (which swap the
 * config instance) are picked up immediately.
 */
public abstract class NitrogeniumOption<T> implements OptionControl {
	protected final String key;
	protected final Supplier<T> getter;
	protected final Consumer<T> setter;
	private final Impact impact;
	private boolean pending;

	protected NitrogeniumOption(String key, Supplier<T> getter, Consumer<T> setter, Impact impact) {
		this.key = key;
		this.getter = getter;
		this.setter = setter;
		this.impact = impact;
	}

	/**
	 * Marks options whose subsystem ships in a later Nitrogenium module: the value is stored and the
	 * UI says so, instead of pretending the option already changes anything.
	 */
	public NitrogeniumOption<T> markPending() {
		this.pending = true;
		return this;
	}

	@Override
	public boolean pending() {
		return pending;
	}

	@Override
	public MutableText label() {
		return Text.translatable("nitrogenium.option." + key);
	}

	private Supplier<Text> status;

	/** Adds a live status line under the description (e.g. "active" / "after restart"). */
	public NitrogeniumOption<T> withStatus(Supplier<Text> status) {
		this.status = status;
		return this;
	}

	@Override
	public Text description() {
		MutableText t = Text.translatable("nitrogenium.option." + key + ".desc");
		if (status != null) {
			Text st = status.get();
			if (st != null && !st.getString().isEmpty()) t.append("\n").append(st);
		}
		return t;
	}

	@Override
	public Text recommendation() {
		return Text.translatable("nitrogenium.option." + key + ".rec");
	}

	@Override
	public Impact impact() {
		return impact;
	}

	@Override
	public boolean resettable() {
		return true;
	}

	/** Default value, read with the option's own getter from a default config. */
	protected T defaultValue() {
		return ConfigView.readDefault(getter);
	}

	@Override
	public boolean isDefault() {
		if (!resettable()) return true;
		T d = defaultValue();
		return d == null || same(d, get());
	}

	@Override
	public void resetToDefault() {
		if (!resettable()) return;
		T d = defaultValue();
		// a derived value with no default of its own (a "Custom" profile) has nothing to go back to
		if (d != null && !same(d, get())) set(d);
	}

	private static boolean same(Object a, Object b) {
		if (a instanceof Double x && b instanceof Double y) return Math.abs(x - y) < 1e-9;
		return java.util.Objects.equals(a, b);
	}

	protected T get() {
		return getter.get();
	}

	protected void set(T value) {
		setter.accept(value);
	}
}
