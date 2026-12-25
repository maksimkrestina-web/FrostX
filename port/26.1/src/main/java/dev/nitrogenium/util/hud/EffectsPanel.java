package dev.nitrogenium.util.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.hud.Card;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.util.Ui;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffectUtil;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Effects with their names and the time they last, what ends first on top; the bar shows how much of each is over. */
public final class EffectsPanel {
	private static final String[] ROMAN = {"", " II", " III", " IV", " V", " VI", " VII", " VIII", " IX", " X"};
	private static final Card CARD = new Card(HudLayout.Panel.EFFECTS);
	/** The longest time each effect was seen with. */
	private static final Map<Holder<MobEffect>, Integer> WHOLE = new HashMap<>();
	private static long looked;
	private static int before;

	private EffectsPanel() {
	}

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		boolean on = NitrogeniumConfig.get().effectsHud;
		Collection<MobEffectInstance> all = client.player.getActiveEffects();
		long now = System.currentTimeMillis();
		if (on && (all.size() != before || now - looked >= 250)) {
			looked = now;
			before = all.size();
			fill(client, all);
		}
		if (!CARD.step(on && !CARD.isEmpty())) return;
		int h = HudLayout.scaled(CARD.height());
		CARD.draw(c, client.font, 4, HudLayout.down(HudLayout.Panel.EFFECTS, false, (c.guiHeight() - h) / 2, h));
	}

	private static void fill(Minecraft client, Collection<MobEffectInstance> all) {
		if (all.isEmpty()) {
			WHOLE.clear();
			// the last ones stay while the panel leaves
			if (!HudLayout.editing) {
				CARD.clear();
				return;
			}
			CARD.clear().line(Glyph.STAR, 0xFFC7A6FF, Component.translatable("nitrogenium.editor.sample_effects")).done(client.font);
			return;
		}
		List<MobEffectInstance> order = new ArrayList<>(all);
		order.sort(Comparator.comparingInt(e -> e.isInfiniteDuration() ? Integer.MAX_VALUE : e.getDuration()));
		float rate = client.level.tickRateManager().tickrate();
		CARD.clear();
		for (MobEffectInstance e : order) {
			if (!e.showIcon()) continue;
			MobEffect kind = e.getEffect().value();
			int level = e.getAmplifier(), color = kind.isBeneficial() ? 0xFF6EDC9A : 0xFFFF7A86;
			boolean endless = e.isInfiniteDuration(), soon = !endless && e.getDuration() < 200;
			int whole = endless ? 1 : WHOLE.merge(e.getEffect(), e.getDuration(), Math::max);
			CARD.line(null, 0, Component.empty().append(kind.getDisplayName()).append(level > 0 && level < ROMAN.length ? ROMAN[level] : level > 0 ? " " + (level + 1) : ""))
					.picture(Ui.effect(e.getEffect())).value(MobEffectUtil.formatDuration(e, 1f, rate).copy().withStyle(soon ? ChatFormatting.GOLD : ChatFormatting.GRAY))
					.bar(endless ? 1f : (float) e.getDuration() / whole, color);
		}
		CARD.done(client.font);
	}

	public static void reset() {
		CARD.forget();
		WHOLE.clear();
		before = 0;
	}
}
