package dev.frostx.gui.option;

import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.function.Consumer;
import java.util.function.Supplier;

public final class BooleanOption extends FrostXOption<Boolean> {
	public BooleanOption(String key, Supplier<Boolean> getter, Consumer<Boolean> setter, Impact impact) {
		super(key, getter, setter, impact);
	}

	private Text message() {
		boolean on = get();
		return label().append(": ").append(Text.translatable(on ? "options.on" : "options.off")
				.formatted(on ? Formatting.GREEN : Formatting.RED));
	}

	@Override
	public ClickableWidget createWidget(int x, int y, int width) {
		return ButtonWidget.builder(message(), button -> {
					set(!get());
					button.setMessage(message());
				})
				.dimensions(x, y, width, 20)
				.tooltip(tooltip())
				.build();
	}
}
