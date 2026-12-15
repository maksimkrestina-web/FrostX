package dev.frostx.gui.option;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.widget.ClickableWidget;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.SimpleOption;

import java.util.function.Function;

/**
 * A vanilla video option rendered with Minecraft's own widget, so its value validation, tooltip
 * and change callback (e.g. chunk reload on render distance) behave exactly like in vanilla.
 */
public final class VanillaOption implements OptionEntry {
	private final Function<GameOptions, SimpleOption<?>> getter;

	public VanillaOption(Function<GameOptions, SimpleOption<?>> getter) {
		this.getter = getter;
	}

	public SimpleOption<?> option(GameOptions options) {
		return getter.apply(options);
	}

	@Override
	public ClickableWidget createWidget(int x, int y, int width) {
		GameOptions options = MinecraftClient.getInstance().options;
		return getter.apply(options).createWidget(options, x, y, width);
	}
}
