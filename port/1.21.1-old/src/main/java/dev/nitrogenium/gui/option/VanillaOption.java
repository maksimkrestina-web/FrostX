package dev.nitrogenium.gui.option;

import java.util.List;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;

/**
 * A vanilla video option shown as a CryoGlass card. The control type (toggle, slider, cycle)
 * and value range are read from the option's own callbacks (opened by nitrogenium.accesswidener),
 * and values are applied with {@link OptionInstance#set}, so vanilla validation and change
 * callbacks (e.g. chunk reload on render distance) run exactly as in vanilla.
 */
public final class VanillaOption implements OptionControl {
	private final String id;
	private final Function<Options, OptionInstance<?>> getter;
	private final Impact impact;
	private Binding<?> binding;

	public VanillaOption(String id, Function<Options, OptionInstance<?>> getter, Impact impact) {
		this.id = id;
		this.getter = getter;
		this.impact = impact;
	}

	public String key() {
		return id;
	}

	public OptionInstance<?> option(Options options) {
		return getter.apply(options);
	}

	private Binding<?> binding() {
		OptionInstance<?> option = getter.apply(Minecraft.getInstance().options);
		if (binding == null || binding.option != option) {
			binding = new Binding<>(option);
		}
		return binding;
	}

	@Override
	public Kind kind() {
		return binding().kind;
	}

	@Override
	public Component label() {
		return binding().option.caption;
	}

	@Override
	public Component valueText() {
		return binding().valueText();
	}

	@Override
	public Component description() {
		return Component.translatable("nitrogenium.vanilla." + id + ".desc");
	}

	@Override
	public Component recommendation() {
		return Component.translatable("nitrogenium.vanilla." + id + ".rec");
	}

	@Override
	public Impact impact() {
		return impact;
	}

	@Override
	public boolean pending() {
		return false;
	}

	@Override
	public boolean isOn() {
		return Boolean.TRUE.equals(binding().option.get());
	}

	@Override
	public void toggle() {
		binding().toggle();
	}

	@Override
	public double progress() {
		return binding().progress();
	}

	@Override
	public void preview(double progress) {
		binding().preview(progress);
	}

	@Override
	public void commit() {
		binding().commit();
	}

	@Override
	public void step(int direction) {
		binding().step(direction);
	}

	@Override
	public void cycle(int direction) {
		binding().cycle(direction);
	}

	@Override
	public boolean resettable() {
		return true;
	}

	/** Compares with the option's own default (vanilla's, read through the access widener). */
	@Override
	public boolean isDefault() {
		OptionInstance<?> o = binding().option;
		Object d = o.initialValue;
		Object v = o.get();
		if (d instanceof Double a && v instanceof Double b) return Math.abs(a - b) < 1e-9;
		return java.util.Objects.equals(d, v);
	}

	@Override
	public void resetToDefault() {
		binding().reset();
	}

	/** Typed view of one SimpleOption. */
	private static final class Binding<T> {
		final OptionInstance<T> option;
		final Kind kind;
		final OptionInstance.SliderableValueSet<T> slider;
		final List<T> values;
		T previewValue;

		@SuppressWarnings("unchecked")
		Binding(OptionInstance<T> option) {
			this.option = option;
			OptionInstance.ValueSet<T> cb = option.values();
			OptionInstance.SliderableValueSet<T> s = null;
			List<T> v = List.of();
			Kind k;
			boolean asSlider;
			if (cb instanceof OptionInstance.SliderableOrCyclableValueSet<?> changeable) {
				asSlider = !changeable.createCycleButton();
			} else {
				asSlider = cb instanceof OptionInstance.SliderableValueSet<?>;
			}
			if (asSlider && cb instanceof OptionInstance.SliderableValueSet<?> sliderCb) {
				s = (OptionInstance.SliderableValueSet<T>) sliderCb;
				k = Kind.SLIDER;
			} else if (cb instanceof OptionInstance.CycleableValueSet<?> cycling) {
				v = List.copyOf(((OptionInstance.CycleableValueSet<T>) cycling).valueListSupplier().getSelectedList());
				k = v.size() == 2 && v.contains(Boolean.TRUE) && v.contains(Boolean.FALSE) ? Kind.TOGGLE : Kind.CYCLE;
			} else {
				k = Kind.CYCLE;
			}
			this.slider = s;
			this.values = v;
			this.kind = k;
		}

		private T shown() {
			return previewValue != null ? previewValue : option.get();
		}

		Component valueText() {
			Component full = option.toString.apply(shown());
			String fullStr = full.getString();
			String label = option.caption.getString();
			if (fullStr.startsWith(label)) {
				String rest = fullStr.substring(label.length()).replaceFirst("^\\s*:\\s*", "").trim();
				if (!rest.isEmpty()) return Component.literal(rest);
			}
			return full;
		}

		@SuppressWarnings("unchecked")
		void toggle() {
			Object v = option.get();
			if (v instanceof Boolean b) {
				option.set((T) Boolean.valueOf(!b));
			} else {
				cycle(1);
			}
		}

		double progress() {
			if (slider == null) return 0.0;
			return Math.max(0.0, Math.min(1.0, slider.toSliderValue(shown())));
		}

		void preview(double p) {
			if (slider == null) return;
			previewValue = slider.fromSliderValue(Math.max(0.0, Math.min(1.0, p)));
		}

		void commit() {
			if (previewValue != null) {
				T v = previewValue;
				previewValue = null;
				option.set(v);
			}
		}

		void step(int direction) {
			if (slider == null) return;
			previewValue = null;
			stepped(option.get(), direction < 0 ? -1 : 1).ifPresent(option::set);
		}

		/** 1.21.10 sliders have no next/previous: whole numbers step by one, others by the next distinct value. */
		@SuppressWarnings("unchecked")
		private java.util.Optional<T> stepped(T current, int direction) {
			if (current instanceof Integer i) {
				return slider.validateValue((T) Integer.valueOf(i + direction)).filter(v -> !v.equals(current));
			}
			double p = slider.toSliderValue(current);
			for (int k = 1; k <= 100; k++) {
				double q = p + direction * k * 0.01;
				if (q < 0.0 || q > 1.0) break;
				T v = slider.fromSliderValue(q);
				if (!v.equals(current)) return java.util.Optional.of(v);
			}
			return java.util.Optional.empty();
		}

		void reset() {
			previewValue = null;
			// setValue validates and runs vanilla's change callback (chunk reload, texture reload...)
			if (!java.util.Objects.equals(option.get(), option.initialValue)) option.set(option.initialValue);
		}

		void cycle(int direction) {
			if (values.isEmpty()) return;
			int idx = values.indexOf(option.get());
			int next = idx < 0 ? 0 : Math.floorMod(idx + (direction < 0 ? -1 : 1), values.size());
			option.set(values.get(next));
		}
	}
}
