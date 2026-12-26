package dev.nitrogenium.util.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.Card;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.gui.hud.Temperatures;
import dev.nitrogenium.governor.ThermalProbe;
import dev.nitrogenium.util.Ui;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Where one is, without the debug screen: place, direction, biome, light, time. Ten times a second everything it shows is folded
 * into one number, and only if that differs the lines are made anew: standing still costs nothing.
 */
public final class InfoPanel {
	private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
	private static final int CALM = 0xFF8FB4D0, WARM = 0xFFF7C35F, GREEN = 0xFF6EDC9A, RED = 0xFFFF7A86, VIOLET = 0xFFC7A6FF;
	private static final Card CARD = new Card(HudLayout.Panel.INFO);
	private static long looked, known;

	private InfoPanel() {
	}

	public static void render(GuiGraphicsExtractor c, Minecraft client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		Entity eye = client.getCameraEntity();
		if (eye == null) return;
		long now = System.currentTimeMillis();
		if (cfg.infoHud && now - looked >= 100) {
			looked = now;
			long all = fold(client, client.level, eye, cfg);
			if (all != known || CARD.isEmpty()) {
				known = all;
				fill(client, client.level, eye, cfg);
				CARD.done(client.font);
			}
		}
		if (!CARD.step(cfg.infoHud && !CARD.isEmpty())) return;
		// at the top left, or at the right if the counter of frames is there and no map
		int w = HudLayout.scaled(CARD.width());
		boolean right = cfg.telemetryHud && !cfg.minimap && cfg.hudPosition == NitrogeniumConfig.HudPosition.TOP_LEFT;
		CARD.draw(c, client.font, right ? c.guiWidth() - w - 4 : 4, HudLayout.down(HudLayout.Panel.INFO, right, 4, HudLayout.scaled(CARD.height())));
	}

	private static long more(long h, long v) {
		h = (h ^ v) * 1099511628211L;
		return h ^ h >>> 29;
	}

	private static long fold(Minecraft client, Level level, Entity eye, NitrogeniumConfig cfg) {
		BlockPos at = eye.blockPosition();
		long h = more(1469598103934665603L, at.asLong());
		h = more(h, eye.getDirection().ordinal() << 1 | (HudLayout.editing ? 1 : 0));
		h = more(h, level.dimension().hashCode());
		h = more(h, client.getLanguageManager().getSelected().hashCode());
		h = more(h, (cfg.infoHudCoords ? 1 : 0) | (cfg.infoHudNether ? 2 : 0) | (cfg.infoHudSpeed ? 4 : 0) | (cfg.infoHudFacing ? 8 : 0) | (cfg.infoHudBiome ? 16 : 0) | (cfg.infoHudLight ? 32 : 0)
				| (cfg.infoHudFps ? 64 : 0) | (cfg.deathCoordinates ? 128 : 0) | (cfg.infoHudTemperature ? 256 : 0) | (cfg.infoHudTime ? 512 : 0) | (cfg.infoHudClock ? 1024 : 0));
		h = more(h, CryoTheme.ICE);
		if (cfg.infoHudBiome) h = more(h, level.getBiome(at).unwrapKey().map(Object::hashCode).orElse(0));
		if (cfg.infoHudLight) h = more(h, level.getBrightness(LightLayer.BLOCK, at) << 4 | level.getBrightness(LightLayer.SKY, at));
		if (cfg.infoHudTime) h = more(h, Ui.dayTime(level) / 17 << 1 | (level.isThundering() ? 1 : 0));
		if (cfg.infoHudSpeed) h = more(h, Math.round(speed(eye) * 10));
		if (cfg.infoHudFps) h = more(h, (long) client.getFps() << 32 | ping(client));
		if (cfg.infoHudClock) h = more(h, System.currentTimeMillis() / 60_000L * 1000 + ThermalProbe.batteryPercent());
		if (cfg.infoHudTemperature) h = more(h, Math.round(ThermalProbe.cpuTemperature()) * 1_000_000L + Math.round(ThermalProbe.gpuTemperature()) * 1000L + Math.round(ThermalProbe.deviceTemperature()));
		if (cfg.deathCoordinates && cfg.lastDeathDimension != null) h = more(h, ((long) cfg.lastDeathX * 31 + cfg.lastDeathY) * 31 + cfg.lastDeathZ);
		return h;
	}

	/** Blocks in a second over the ground, from the way really made: also right in a boat, on a horse or on ice. */
	private static double speed(Entity eye) {
		Entity e = eye.getRootVehicle();
		return Math.hypot(e.getX() - e.xo, e.getZ() - e.zo) * 20;
	}

	/** Milliseconds to the server, -1 in a world of one's own. */
	private static int ping(Minecraft client) {
		if (client.isLocalServer() || client.getConnection() == null || client.player == null) return -1;
		PlayerInfo own = client.getConnection().getPlayerInfo(client.player.getUUID());
		return own == null ? -1 : own.getLatency();
	}

	private static MutableComponent dim(String s) {
		return Component.literal(s).withStyle(ChatFormatting.GRAY);
	}

	private static MutableComponent place(int x, int y, int z) {
		return dim("X ").append(Component.literal(x + "").withStyle(ChatFormatting.WHITE)).append(dim("  Y ")).append(Component.literal(y + "").withStyle(ChatFormatting.WHITE)).append(dim("  Z "))
				.append(Component.literal(z + "").withStyle(ChatFormatting.WHITE));
	}

	private static void fill(Minecraft client, Level level, Entity eye, NitrogeniumConfig cfg) {
		BlockPos at = eye.blockPosition();
		int ice = CryoTheme.ICE;
		CARD.clear();
		if (cfg.infoHudCoords) CARD.line(Glyph.PIN, ice, place(at.getX(), at.getY(), at.getZ()));
		if (cfg.infoHudNether && (level.dimension() == Level.OVERWORLD || level.dimension() == Level.NETHER)) {
			boolean over = level.dimension() == Level.OVERWORLD;
			CARD.line(Glyph.PORTAL, VIOLET, over ? Component.translatable("nitrogenium.info.nether", Math.floorDiv(at.getX(), 8), Math.floorDiv(at.getZ(), 8))
					: Component.translatable("nitrogenium.info.overworld", at.getX() * 8, at.getZ() * 8));
		}
		if (cfg.infoHudFacing) {
			Direction d = eye.getDirection();
			CARD.line(Glyph.COMPASS, ice, Component.translatable("nitrogenium.info.dir." + d.getSerializedName()))
					.value(dim(switch (d) {
						case NORTH -> "\u2212Z";
						case SOUTH -> "+Z";
						case WEST -> "\u2212X";
						default -> "+X";
					}));
		}
		if (cfg.infoHudBiome) level.getBiome(at).unwrapKey().ifPresent(k -> CARD.line(Glyph.LEAF, GREEN, Component.translatable(Util.makeDescriptionId("biome", k.identifier()))));
		if (cfg.infoHudLight) {
			int lamp = level.getBrightness(LightLayer.BLOCK, at), sky = level.getBrightness(LightLayer.SKY, at);
			// monsters appear where no lamp reaches
			CARD.line(Glyph.BULB, lamp == 0 ? RED : WARM, Component.translatable("nitrogenium.info.light", Component.literal(lamp + "").withStyle(lamp == 0 ? ChatFormatting.RED : ChatFormatting.WHITE), sky));
		}
		if (cfg.infoHudSpeed) CARD.line(Glyph.SPEED, CALM, Component.translatable("nitrogenium.info.speed", String.format(Locale.ROOT, "%.1f", speed(eye))));
		if (cfg.infoHudFps) {
			CARD.line(Glyph.CHART, CALM, Component.literal(client.getFps() + " FPS"));
			int ms = ping(client);
			if (ms >= 0) CARD.value(Component.translatable("nitrogenium.info.ping", ms).withStyle(ms < 100 ? ChatFormatting.GREEN : ms < 220 ? ChatFormatting.YELLOW : ChatFormatting.RED));
		}
		if (cfg.infoHudTime) time(level);
		if (cfg.infoHudClock) {
			int left = ThermalProbe.batteryPercent();
			CARD.line(Glyph.CLOCK, CALM, Component.literal(LocalTime.now().format(CLOCK)));
			if (left >= 0) CARD.value(Component.literal(left + "%").withStyle(left <= 15 ? ChatFormatting.RED : left <= 30 ? ChatFormatting.YELLOW : ChatFormatting.GREEN));
		}
		if (cfg.infoHudTemperature) {
			Component t = Temperatures.line(HudLayout.editing);
			if (t != null) CARD.line(Glyph.THERMO, WARM, t);
		}
		if (cfg.deathCoordinates && cfg.lastDeathDimension != null && cfg.lastDeathDimension.equals(Ui.dimension(level))) {
			long far = Math.round(Math.sqrt(at.distSqr(new BlockPos(cfg.lastDeathX, cfg.lastDeathY, cfg.lastDeathZ))));
			CARD.line(Glyph.SKULL, RED, Component.literal(cfg.lastDeathX + " " + cfg.lastDeathY + " " + cfg.lastDeathZ)).value(Component.translatable("nitrogenium.info.blocks", far).withStyle(ChatFormatting.GRAY));
		}
	}

	private static void time(Level level) {
		long time = Ui.dayTime(level);
		int now = (int) (time % 24000);
		boolean night = now >= 12542 && now < 23460;
		CARD.line(night ? Glyph.MOON : Glyph.SUN, night ? 0xFFB9C8FF : WARM, Component.translatable("nitrogenium.info.day", time / 24000 + 1));
		MutableComponent clock = Component.literal(String.format(Locale.ROOT, "%02d:%02d", (now / 1000 + 6) % 24, now % 1000 * 60 / 1000));
		// beds work at night and in a thunderstorm
		boolean bed = level.dimension() == Level.OVERWORLD && (night || level.isThundering());
		CARD.value(bed ? Component.translatable("nitrogenium.info.can_sleep").withStyle(ChatFormatting.AQUA).append(" ").append(clock.withStyle(ChatFormatting.WHITE)) : clock);
	}

	public static void reset() {
		CARD.forget();
		known = 0;
	}
}
