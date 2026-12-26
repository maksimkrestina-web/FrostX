package dev.nitrogenium.bench;

import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoScreen;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.terrain.DrawChoice;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Asks a phone's player, once, whether the mod may find out who draws the world fastest there. */
public final class ChoiceScreen extends CryoScreen {
	private static int quiet;

	public ChoiceScreen(Screen parent) {
		super(Component.translatable("nitrogenium.choice.title"), parent);
	}

	/** Client tick: some seconds after joining, when nothing else is going on. */
	public static void onTick(Minecraft client) {
		if (client.player == null || !Ui.noScreen(client) || Benchmark.running() || client.player.hurtTime > 0 || !client.player.onGround()) {
			quiet = 0;
			return;
		}
		if (++quiet < 160 || !DrawChoice.ask()) return;
		quiet = 0;
		DrawChoice.asked();
		client.gui.setScreen(new ChoiceScreen(null));
	}

	@Override
	protected void init() {
		int w = Math.min(320, width - 16), x = (width - w) / 2, bw = (w - 6) / 2, y = height - 30;
		Minecraft mc = Minecraft.getInstance();
		CryoButton start = addRenderableWidget(new CryoButton(x, y, bw, 20, Component.translatable("nitrogenium.choice.start"), b -> Benchmark.startChoice(mc)).primary());
		start.active = mc.level != null;
		addRenderableWidget(new CryoButton(x + bw + 6, y, bw, 20, Component.translatable("nitrogenium.choice.later"), b -> onClose()));
	}

	@Override
	protected void drawContent(GuiGraphicsExtractor c, int mouseX, int mouseY, float delta) {
		int w = Math.min(320, width - 16), x = (width - w) / 2, y = HEADER + 8;
		var text = font.split(Component.translatable("nitrogenium.choice.about"), w - 16);
		panel(c, x, y, w, text.size() * 10 + 16);
		for (int i = 0; i < text.size(); i++) Ui.text(c, font, text.get(i), x + 8, y + 8 + i * 10, CryoTheme.TEXT, false);
	}

	@Override
	public boolean isPauseScreen() {
		return true;
	}
}
