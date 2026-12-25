package dev.nitrogenium.egg;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.far.Far;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.render.light.LightSettings;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.Level;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Small surprises. They change nothing but the picture for a moment or a line of text, never the game itself, and one switch
 * turns all of them off.
 */
public final class Eggs {
	private static final int PHRASES = 9;
	/** Blocks a second that are 88 miles an hour. */
	private static final double FAST = 39.34;

	private static int crouches;
	private static boolean crouched;
	private static long crouchedAt, fastUntil;
	private static double lastSpeed;
	/** Heights of the last seconds, one a second. */
	private static final double[] HEIGHTS = new double[15];
	private static int heights;
	private static long rested;
	private static long flashed = -1;
	private static int ticks;
	private static String phrase;

	private Eggs() {
	}

	public static boolean on() {
		return NitrogeniumConfig.get().easterEggs;
	}

	private static boolean luck(int oneOf) {
		return ThreadLocalRandom.current().nextInt(oneOf) == 0;
	}

	// ---------------------------------------------------------------- the world

	public static void onTick(Minecraft client) {
		if (!on() || client.player == null || client.level == null) {
			heights = crouches = 0;
			return;
		}
		ticks++;
		var p = client.player;
		long now = System.currentTimeMillis();

		// crouch five times with the eyes on the sky: time stands still, or so it looks
		boolean down = client.options.keyShift.isDown() || p.isCrouching();
		if (down && !crouched) {
			crouches = now - crouchedAt < 700 ? crouches + 1 : 1;
			crouchedAt = now;
			if (crouches >= 5 && p.getXRot() < -50 && Effect.start(Effect.STOP)) {
				crouches = 0;
				sound(client, 0.55f);
			}
		}
		crouched = down;

		if (ticks % 20 == 0) {
			double y = p.getY();
			if (heights > 0 && Math.abs(HEIGHTS[(heights - 1) % HEIGHTS.length] - y) > 60) heights = 0; // teleported
			HEIGHTS[heights++ % HEIGHTS.length] = y;
			if (NitrogeniumConfig.get().ascentCurse && now > rested && y < 40) {
				double low = y;
				for (int i = 0; i < Math.min(heights, HEIGHTS.length); i++) low = Math.min(low, HEIGHTS[i]);
				if (low < 0 && y - low > 24 && Effect.start(Effect.CURSE)) {
					rested = now + 60_000;
					heights = 0;
				}
			}
			LocalDateTime time = LocalDateTime.now();
			NitrogeniumConfig cfg = NitrogeniumConfig.get();
			if (time.getHour() == 3 && time.getMinute() == 0 && client.gui.screen() == null && cfg.lastJerk != time.toLocalDate().toEpochDay() && Effect.start(Effect.JERK)) {
				cfg.lastJerk = time.toLocalDate().toEpochDay();
				NitrogeniumConfig.save();
			}
			// on some evenings the last light of the sun is green, as it can be at sea
			if (client.level.dimension() == Level.OVERWORLD && !client.level.isRaining()) {
				long clock = Ui.dayTime(client.level), day = clock / 24000L, hour = clock % 24000L;
				if (hour > 12750 && hour < 13100 && day != flashed && Math.floorMod(day * 2654435761L >> 7, 6) == 0 && west(p.getYRot()) && Math.abs(p.getXRot()) < 35 && p.getY() > 55) {
					flashed = day;
					Effect.start(Effect.FLASH);
				}
			}
		}
	}

	private static boolean west(float yaw) {
		return Math.abs(((yaw - 90f) % 360f + 540f) % 360f - 180f) < 45f;
	}

	private static void sound(Minecraft client, float pitch) {
		client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BEACON_DEACTIVATE, pitch, 0.6f));
	}

	/** Colour of the arrow on the maps: golden around the New Year. */
	public static int arrow(int usual) {
		if (!on()) return usual;
		LocalDate d = LocalDate.now();
		boolean feast = d.getMonth() == Month.DECEMBER && d.getDayOfMonth() == 31 || d.getMonth() == Month.JANUARY && d.getDayOfMonth() == 1;
		return feast ? usual & 0xFF000000 | 0xFFD24A : usual;
	}

	/** What the speed line of the flight panel says besides the speed, or null. */
	public static String speed(double blocks) {
		long now = System.currentTimeMillis();
		if (on() && lastSpeed < FAST && blocks >= FAST) fastUntil = now + 2500;
		lastSpeed = blocks;
		return on() && now < fastUntil ? I18n.get("nitrogenium.egg.mph") : null;
	}

	// ---------------------------------------------------------------- words

	/** A line under the title of the settings instead of what is said there, or null; chosen when they open. */
	public static String phrase() {
		return phrase;
	}

	public static void settingsOpened() {
		phrase = null;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (!on()) return;
		if (back) {
			back = false;
			phrase = I18n.get("nitrogenium.egg.back");
		} else if (luck(40)) phrase = I18n.get("nitrogenium.egg.phrase" + ThreadLocalRandom.current().nextInt(PHRASES));
	}

	private static boolean back;

	/** A world has been entered: how long has it been? */
	public static void joined() {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		long today = LocalDate.now().toEpochDay();
		if (cfg.lastSeen > 0 && today - cfg.lastSeen >= 14) back = true;
		if (cfg.lastSeen != today) {
			cfg.lastSeen = today;
			NitrogeniumConfig.save();
		}
	}

	/** A line below the result of a benchmark, or null. */
	public static Component bench(double fps) {
		if (!on()) return null;
		String key = Math.round(fps) == 42 ? "answer" : Far.taken() > 9000 && luck(3) ? "nine" : luck(12) ? "sure" : luck(12) ? "mission" : null;
		return key == null ? null : Component.translatable("nitrogenium.egg." + key);
	}

	/** Now and then the report looks like one of an agent; what it says stays the same. */
	public static String report(String text) {
		if (!on() || !luck(15)) return text;
		String line = "=".repeat(34) + "\n";
		return line + I18n.get("nitrogenium.egg.secret") + "\n" + line + text + "\n" + line + I18n.get("nitrogenium.egg.burn") + "\n";
	}

	/** Some places have a name of their own; null for all others. */
	public static String place(int x, int y, int z) {
		if (!on()) return null;
		if (x == 42 && z == 42) return I18n.get("nitrogenium.egg.place.answer");
		if (x == 0 && z == 0) return I18n.get("nitrogenium.egg.place.zero");
		return y <= -59 ? I18n.get("nitrogenium.egg.place.deep") : null;
	}

	// ---------------------------------------------------------------- the night camera

	private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm:ss");

	/** Date and time in the corner belong to one style of the shaders. */
	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		if (Lighting.shown() != LightSettings.Look.NIGHTCAM || !NitrogeniumConfig.get().shaders.enabled || client.gui.screen() != null) return;
		int x = 10, y = c.guiHeight() - 40, green = 0xD0B8FFC4;
		if (System.currentTimeMillis() / 700 % 2 == 0) c.fill(x, y + 1, x + 6, y + 7, 0xE0FF4040);
		Ui.text(c, client.font, "REC", x + 10, y, green, false);
		Ui.text(c, client.font, CLOCK.format(LocalDateTime.now()), x, y + 11, green, false);
		int w = c.guiWidth() - 6, h = c.guiHeight() - 6, l = 16;
		int dim = CryoTheme.withAlpha(green, 0.55f);
		c.fill(6, 6, 6 + l, 7, dim);
		c.fill(6, 6, 7, 6 + l, dim);
		c.fill(w - l, 6, w, 7, dim);
		c.fill(w - 1, 6, w, 6 + l, dim);
		c.fill(6, h - 1, 6 + l, h, dim);
		c.fill(6, h - l, 7, h, dim);
		c.fill(w - l, h - 1, w, h, dim);
		c.fill(w - 1, h - l, w, h, dim);
	}
}
