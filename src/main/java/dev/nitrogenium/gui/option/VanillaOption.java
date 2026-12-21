package dev.nitrogenium.gui.option;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.text.Text;

import java.util.List;
import java.util.function.Function;

/**
 * A vanilla video option shown as a CryoGlass card. The control type (toggle, slider, cycle)
 * and value range are read from the option's own callbacks (opened by nitrogenium.accesswidener),
 * and values are applied with {@link SimpleOption#setValue}, so vanilla validation and change
 * callbacks (e.g. chunk reload on render distance) run exactly as in vanilla.
 */
public final class VanillaOption implements OptionControl {
	private final String id;
	private final Function<GameOptions, SimpleOption<?>> getter;
	private final Impact impact;
	private Binding<?> binding;

	public VanillaOption(String id, Function<GameOptions, SimpleOption<?>> getter, Impact impact) {
		this.id = id;
		this.getter = getter;
		this.impact = impact;
	}

	public SimpleOption<?> option(GameOptions options) {
		return getter.apply(options);
	}

	private Binding<?> binding() {
		SimpleOption<?> option = getter.apply(MinecraftClient.getInstance().options);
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
	public Text label() {
		return binding().option.text;
	}

	@Override
	public Text valueText() {
		return binding().valueText();
	}

	@Override
	public Text description() {
		return Text.translatable("nitrogenium.vanilla." + id + ".desc");
	}

	@Override
	public Text recommendation() {
		return Text.translatable("nitrogenium.vanilla." + id + ".rec");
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
		return Boolean.TRUE.equals(binding().option.getValue());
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
		SimpleOption<?> o = binding().option;
		Object d = o.defaultValue;
		Object v = o.getValue();
		if (d instanceof Double a && v instanceof Double b) return Math.abs(a - b) < 1e-9;
		return java.util.Objects.equals(d, v);
	}

	@Override
	public void resetToDefault() {
		binding().reset();
	}

	/** Typed view of one SimpleOption. */
	private static final class Binding<T> {
		final SimpleOption<T> option;
		final Kind kind;
		final SimpleOption.SliderCallbacks<T> slider;
		final List<T> values;
		T previewValue;

		@SuppressWarnings("unchecked")
		Binding(SimpleOption<T> option) {
			this.option = option;
			SimpleOption.Callbacks<T> cb = option.getCallbacks();
			SimpleOption.SliderCallbacks<T> s = null;
			List<T> v = List.of();
			Kind k;
			boolean asSlider;
			if (cb instanceof SimpleOption.TypeChangeableCallbacks<?> changeable) {
				asSlider = !changeable.isCycling();
			} else {
				asSlider = cb instanceof SimpleOption.SliderCallbacks<?>;
			}
			if (asSlider && cb instanceof SimpleOption.SliderCallbacks<?> sliderCb) {
				s = (SimpleOption.SliderCallbacks<T>) sliderCb;
				k = Kind.SLIDER;
			} else if (cb instanceof SimpleOption.CyclingCallbacks<?> cycling) {
				v = List.copyOf(((SimpleOption.CyclingCallbacks<T>) cycling).getValues().getCurrent());
				k = v.size() == 2 && v.contains(Boolean.TRUE) && v.contains(Boolean.FALSE) ? Kind.TOGGLE : Kind.CYCLE;
			} else {
				k = Kind.CYCLE;
			}
			this.slider = s;
			this.values = v;
			this.kind = k;
		}

		private T shown() {
			return previewValue != null ? previewValue : option.getValue();
		}

		Text valueText() {
			Text full = option.textGetter.apply(shown());
			String fullStr = full.getString();
			String label = option.text.getString();
			if (fullStr.startsWith(label)) {
				String rest = fullStr.substring(label.length()).replaceFirst("^\\s*:\\s*", "").trim();
				if (!rest.isEmpty()) return Text.literal(rest);
			}
			return full;
		}

		@SuppressWarnings("unchecked")
		void toggle() {
			Object v = option.getValue();
			if (v instanceof Boolean b) {
				option.setValue((T) Boolean.valueOf(!b));
			} else {
				cycle(1);
			}
		}

		double progress() {
			if (slider == null) return 0.0;
			return Math.max(0.0, Math.min(1.0, slider.toSliderProgress(shown())));
		}

		void preview(double p) {
			if (slider == null) return;
			previewValue = slider.toValue(Math.max(0.0, Math.min(1.0, p)));
		}

		void commit() {
			if (previewValue != null) {
				T v = previewValue;
				previewValue = null;
				option.setValue(v);
			}
		}

		void step(int direction) {
			if (slider == null) return;
			previewValue = null;
			(direction < 0 ? slider.getPrevious(option.getValue()) : slider.getNext(option.getValue()))
					.ifPresent(option::setValue);
		}

		void reset() {
			previewValue = null;
			// setValue validates and runs vanilla's change callback (chunk reload, texture reload...)
			if (!java.util.Objects.equals(option.getValue(), option.defaultValue)) option.setValue(option.defaultValue);
		}

		void cycle(int direction) {
			if (values.isEmpty()) return;
			int idx = values.indexOf(option.getValue());
			int next = idx < 0 ? 0 : Math.floorMod(idx + (direction < 0 ? -1 : 1), values.size());
			option.setValue(values.get(next));
		}
	}
}
