package dev.nitrogenium.util.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.util.Ui;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/** Little health, no air, too hungry to run: a glow at the edges of the screen that beats like a heart, a word and one sound when it begins. */
public final class DangerGlow {
	private static final int STEPS = 14;
	private static boolean health, air, hunger;
	private static float shown, beat;
	private static int color = 0xFF3B4E;
	private static long last;

	private DangerGlow() {
	}

	/** Low at the limit, and safe again only a little above it. */
	public static boolean low(boolean was, float value, float limit, float margin) {
		return value <= (was ? limit + margin : limit);
	}

	public static void onTick(Minecraft client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		LocalPlayer p = client.player;
		if (!cfg.dangerAlerts || p == null || client.gameMode == null || !client.gameMode.canHurtPlayer() || p.isDeadOrDying()) {
			health = air = hunger = false;
			return;
		}
		float limit = Math.min(cfg.dangerHealth, p.getMaxHealth() * 0.6f);
		boolean h = low(health, p.getHealth() + p.getAbsorptionAmount(), limit, 2f), a = p.isUnderWater() && low(air, p.getAirSupply(), p.getMaxAirSupply() * 0.3f, 0f), f = low(hunger, p.getFoodData().getFoodLevel(), 6, 0f);
		if (h && !health) say(client, "nitrogenium.danger.health", ChatFormatting.RED, 0.6f);
		else if (a && !air) say(client, "nitrogenium.danger.air", ChatFormatting.AQUA, 0.8f);
		else if (f && !hunger) say(client, "nitrogenium.danger.hunger", ChatFormatting.GOLD, 0f);
		health = h;
		air = a;
		hunger = f;
	}

	private static void say(Minecraft client, String key, ChatFormatting color, float pitch) {
		Ui.overlay(client, Component.translatable(key).withStyle(color));
		if (pitch > 0f && NitrogeniumConfig.get().dangerSound) Ui.sound(client, SoundEvents.NOTE_BLOCK_BASS, pitch);
	}

	/** Health or air is low right now. */
	public static boolean active() {
		return health || air;
	}

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - last) / 1e9f);
		last = now;
		shown += ((active() ? 1f : 0f) - shown) * (1f - (float) Math.exp(-dt * 6f));
		if (shown < 0.02f) {
			shown = 0f;
			return;
		}
		if (active()) color = health ? 0xFF3B4E : 0x38BDF8;
		// the less there is left, the faster it beats: two strokes, then a pause
		float left = health ? client.player.getHealth() / Math.max(1f, NitrogeniumConfig.get().dangerHealth) : 0.6f;
		beat = (beat + dt * (2.1f - Math.min(1f, left))) % 1f;
		float pulse = 0.55f + 0.45f * Math.max(stroke(beat, 0.08f), 0.7f * stroke(beat, 0.32f));
		int w = c.guiWidth(), h = c.guiHeight(), deep = Math.round(h * 0.11f), side = Math.round(w * 0.065f), a = Math.round(135 * shown * pulse);
		c.fillGradient(0, 0, w, deep, a << 24 | color, color);
		c.fillGradient(0, h - deep, w, h, color, a << 24 | color);
		for (int i = 0; i < STEPS; i++) {
			int x0 = side * i / STEPS, x1 = side * (i + 1) / STEPS, k = Math.round(a * (1f - (i + 0.5f) / STEPS) * 0.9f) << 24 | color;
			c.fill(x0, 0, x1, h, k);
			c.fill(w - x1, 0, w - x0, h, k);
		}
	}

	private static float stroke(float t, float at) {
		float d = (t - at) / 0.09f;
		return (float) Math.exp(-d * d);
	}

	public static void reset() {
		health = air = hunger = false;
		shown = 0f;
	}
}
