package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/**
 * Low health, no air, too hungry to sprint: a pulsing glow at the screen edges (red for health,
 * blue for air), a short message and one sound when the danger begins.
 */
public final class DangerAlerts {
	private static final int EDGE = 6;
	private static boolean health, air, hunger;
	private static float shown;
	private static long lastNanos;

	private DangerAlerts() {
	}

	/** Health counts as low at or below the limit, and as safe again one heart above it. */
	static boolean low(boolean was, float value, float limit, float margin) {
		return value <= (was ? limit + margin : limit);
	}

	public static void onTick(Minecraft client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		var p = client.player;
		if (!cfg.dangerAlerts || p == null || client.gameMode == null || !client.gameMode.canHurtPlayer() || p.isDeadOrDying()) {
			health = air = hunger = false;
			return;
		}
		boolean h = low(health, p.getHealth() + p.getAbsorptionAmount(), Math.min(cfg.dangerHealth, p.getMaxHealth() * 0.6f), 2f);
		boolean a = p.isUnderWater() && low(air, p.getAirSupply(), p.getMaxAirSupply() * 0.3f, 0f);
		boolean f = low(hunger, p.getFoodData().getFoodLevel(), 6, 0f);
		if (h && !health) alert(client, "nitrogenium.danger.health", ChatFormatting.RED, 0.6f);
		else if (a && !air) alert(client, "nitrogenium.danger.air", ChatFormatting.AQUA, 0.8f);
		else if (f && !hunger) alert(client, "nitrogenium.danger.hunger", ChatFormatting.GOLD, 0f);
		health = h;
		air = a;
		hunger = f;
	}

	private static void alert(Minecraft client, String key, ChatFormatting color, float pitch) {
		Ui.overlay(client, Component.translatable(key).withStyle(color));
		if (pitch > 0 && NitrogeniumConfig.get().dangerSound) Ui.sound(client, SoundEvents.NOTE_BLOCK_BASS, pitch);
	}

	/** Health or air is low right now. */
	public static boolean active() {
		return health || air;
	}

	static void render(GuiGraphicsExtractor c) {
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - lastNanos) / 1e9f);
		lastNanos = now;
		shown += ((active() ? 1f : 0f) - shown) * (1f - (float) Math.exp(-dt * 6f));
		if (shown < 0.02f) {
			shown = 0f;
			return;
		}
		float pulse = 0.65f + 0.35f * (float) Math.sin(now / 1e9 * Math.PI * 1.6);
		int rgb = health || !air ? 0xFF3B4E : 0x38BDF8;
		int w = c.guiWidth(), h = c.guiHeight();
		for (int i = 0; i < EDGE; i++) {
			float k = (EDGE - i) / (float) EDGE;
			int col = ((int) (150 * shown * pulse * k * k) << 24) | rgb;
			int a = i * 3, b = a + 3;
			c.fill(a, a, w - a, b, col);
			c.fill(a, h - b, w - a, h - a, col);
			c.fill(a, b, b, h - b, col);
			c.fill(w - b, b, w - a, h - b, col);
		}
	}

	public static void reset() {
		health = air = hunger = false;
		shown = 0f;
	}
}
