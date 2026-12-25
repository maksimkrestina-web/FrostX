package dev.nitrogenium.egg;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoScreen;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.render.light.LightSettings;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Two buttons, two worlds. Behind seven taps on the snowflake in the settings. */
public final class ChoiceScreen extends CryoScreen {
	public ChoiceScreen(Screen parent) {
		super(Component.translatable("nitrogenium.egg.choice"), parent);
	}

	@Override
	protected void init() {
		int w = Math.min(130, (width - 30) / 2), y = height / 2 + 6;
		addRenderableWidget(new CryoButton(width / 2 - w - 5, y, w, 24, Component.translatable("nitrogenium.egg.red"), b -> take(LightSettings.Look.CODE)));
		addRenderableWidget(new CryoButton(width / 2 + 5, y, w, 24, Component.translatable("nitrogenium.egg.blue"), b -> take(LightSettings.Look.OTHER)));
	}

	private void take(LightSettings.Look look) {
		NitrogeniumConfig.get().shaders.applyLook(look);
		NitrogeniumConfig.save();
		onClose();
	}

	@Override
	protected void drawContent(GuiGraphicsExtractor c, int mouseX, int mouseY, float delta) {
		int w = Math.min(130, (width - 30) / 2), y = height / 2 + 34;
		c.fill(width / 2 - w - 5, y, width / 2 - 5, y + 2, 0xFFE0304A);
		c.fill(width / 2 + 5, y, width / 2 + 5 + w, y + 2, 0xFF3A8BFF);
		int ty = height / 2 - 40;
		for (var line : font.split(Component.translatable("nitrogenium.egg.choice.text"), Math.min(280, width - 30))) {
			Ui.text(c, font, line, (width - font.width(line)) / 2, ty, CryoTheme.TEXT, false);
			ty += 11;
		}
		if (!NitrogeniumConfig.get().shaders.enabled) {
			Component hint = Component.translatable("nitrogenium.egg.choice.off");
			Ui.text(c, font, hint, (width - font.width(hint)) / 2, height / 2 + 44, CryoTheme.TEXT_DIM, false);
		}
	}
}
