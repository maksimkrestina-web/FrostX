package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Compact info panel: coordinates, facing, biome and in-game time, without opening F3.
 * <p>
 * Ten times per second the panel's inputs (position, facing, biome, light, FPS, ping, the in-game
 * minute, temperatures, settings) are folded into one number; the texts are rebuilt and laid out
 * only when that number changes. Standing still, nothing is allocated at all.
 */
public final class InfoHud {
	private static final int PAD = 4;
	private static final java.time.format.DateTimeFormatter CLOCK = java.time.format.DateTimeFormatter.ofPattern("HH:mm");
	private static final List<Component> lines = new ArrayList<>(4);
	/** Layout of {@link #lines}, made once per rebuild: no text reordering or width pass per frame. */
	private static FormattedCharSequence[] laidOut = new FormattedCharSequence[8];
	private static int laidOutCount;
	private static int maxWidth;
	private static long lastBuild;
	private static long lastSignature;

	private InfoHud() {
	}

	public static void render(GuiGraphicsExtractor c) {
		DeltaTracker tickCounter = c.deltaTracker();
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		Minecraft client = Minecraft.getInstance();
		if (!cfg.infoHud || client.gui.hud.isHidden() || client.level == null) return;
		Entity cam = client.getCameraEntity();
		if (cam == null) return;

		long now = System.currentTimeMillis();
		if (now - lastBuild >= 100L) {
			lastBuild = now;
			long sig = signature(client, cam, cfg);
			if (sig != lastSignature || laidOutCount == 0) {
				lastSignature = sig;
				rebuild(client, cam, cfg);
				layout(client.font);
			}
		}

		if (laidOutCount == 0) return;
		Font tr = client.font;
		int w = maxWidth + PAD * 2;
		int h = laidOutCount * 10 + PAD * 2 - 1;

		int sw = c.guiWidth();
		int pw = HudLayout.scaled(w);
		// automatic place: top-left, or top-right when the FPS panel sits top-left; below the FPS panel if they meet
		boolean right = cfg.telemetryHud && cfg.hudPosition == NitrogeniumConfig.HudPosition.TOP_LEFT;
		int defX = right ? sw - pw - 4 : 4;
		int below = HudLayout.bottomOfTopPanel(HudLayout.Panel.TELEMETRY, defX, defX + pw);
		int defY = below > 0 ? below + 3 : 4;

		HudLayout.begin(c, HudLayout.Panel.INFO, defX, defY, w, h);
		CryoTheme.glass(c, 0, 0, w, h, HudLayout.bg(0xA60B1017), HudLayout.border(CryoTheme.BORDER));
		int ty = PAD;
		for (int i = 0; i < laidOutCount; i++) {
			c.text(tr, laidOut[i], PAD, ty, 0xFFE6F2FF, true);
			ty += 10;
		}
		HudLayout.end(c);
	}

	/** Everything the lines depend on, hashed. Same inputs, same number: no rebuild. */
	private static long signature(Minecraft client, Entity cam, NitrogeniumConfig cfg) {
		long h = 1469598103934665603L;
		BlockPos pos = cam.blockPosition();
		h = mix(h, pos.asLong());
		h = mix(h, cam.getDirection().ordinal());
		Level world = client.level;
		if (world != null) {
			h = mix(h, world.dimension().hashCode());
			if (cfg.infoHudBiome) h = mix(h, world.getBiome(pos).unwrapKey().map(Object::hashCode).orElse(0));
			if (cfg.infoHudLight) {
				h = mix(h, world.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos));
				h = mix(h, world.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos));
			}
			if (cfg.infoHudTime) h = mix(h, world.getOverworldClockTime() / 17 + (world.isThundering() ? 1L << 40 : 0));
		}
		if (cfg.infoHudSpeed) {
			h = mix(h, Math.round(speed(cam) * 10.0));
		}
		if (cfg.infoHudFps) {
			h = mix(h, client.getFps());
			if (!client.isLocalServer() && client.getConnection() != null && client.player != null) {
				var entry = client.getConnection().getPlayerInfo(client.player.getUUID());
				if (entry != null) h = mix(h, entry.getLatency());
			}
		}
		if (cfg.infoHudClock) {
			h = mix(h, System.currentTimeMillis() / 60_000L);
			h = mix(h, dev.nitrogenium.governor.ThermalProbe.batteryPercent());
		}
		if (cfg.infoHudTemperature) {
			h = mix(h, Math.round(dev.nitrogenium.governor.ThermalProbe.cpuTemperature()));
			h = mix(h, Math.round(dev.nitrogenium.governor.ThermalProbe.gpuTemperature()));
			h = mix(h, Math.round(dev.nitrogenium.governor.ThermalProbe.deviceTemperature()));
			h = mix(h, dev.nitrogenium.gui.hud.HudLayout.editing ? 1 : 0);
		}
		h = mix(h, (cfg.infoHudCoords ? 1 : 0) | (cfg.infoHudNether ? 2 : 0) | (cfg.infoHudSpeed ? 4 : 0) | (cfg.infoHudFacing ? 8 : 0)
				| (cfg.infoHudBiome ? 16 : 0) | (cfg.infoHudLight ? 32 : 0) | (cfg.infoHudFps ? 64 : 0) | (cfg.deathCoordinates ? 128 : 0)
				| (cfg.infoHudTemperature ? 256 : 0) | (cfg.infoHudTime ? 512 : 0) | (cfg.infoHudClock ? 1024 : 0));
		if (cfg.deathCoordinates && cfg.lastDeathDimension != null) {
			h = mix(h, cfg.lastDeathDimension.hashCode());
			h = mix(h, ((long) cfg.lastDeathX * 31 + cfg.lastDeathY) * 31 + cfg.lastDeathZ);
		}
		h = mix(h, client.getLanguageManager().getSelected().hashCode());
		return h;
	}

	/** Blocks per second over the ground, from the distance really covered: also right in a boat, on a horse or on ice. */
	private static double speed(Entity cam) {
		Entity e = cam.getRootVehicle();
		double dx = e.getX() - e.xo, dz = e.getZ() - e.zo;
		return Math.sqrt(dx * dx + dz * dz) * 20.0;
	}

	private static long mix(long h, long v) {
		h ^= v;
		h *= 1099511628211L;
		return h ^ (h >>> 29);
	}

	/** Leaving the world: lines are made again for the next one. */
	public static void reset() {
		lines.clear();
		java.util.Arrays.fill(laidOut, null);
		laidOutCount = 0;
		lastSignature = 0;
	}

	private static void layout(Font tr) {
		int n = lines.size();
		if (laidOut.length < n) laidOut = new FormattedCharSequence[n];
		int w = 0;
		for (int i = 0; i < n; i++) {
			FormattedCharSequence t = lines.get(i).getVisualOrderText();
			laidOut[i] = t;
			w = Math.max(w, tr.width(t));
		}
		for (int i = n; i < laidOutCount; i++) laidOut[i] = null;
		laidOutCount = n;
		maxWidth = w;
	}

	private static void rebuild(Minecraft client, Entity cam, NitrogeniumConfig cfg) {
		lines.clear();
		BlockPos pos = cam.blockPosition();
		if (cfg.infoHudCoords) {
			lines.add(Component.literal(String.format(Locale.ROOT, "X %d   Y %d   Z %d", pos.getX(), pos.getY(), pos.getZ())));
		}
		if (cfg.infoHudNether && client.level != null) {
			var key = client.level.dimension();
			if (key == Level.OVERWORLD) {
				lines.add(Component.translatable("nitrogenium.info.nether", Math.floorDiv(pos.getX(), 8), Math.floorDiv(pos.getZ(), 8))
						.withStyle(net.minecraft.ChatFormatting.RED));
			} else if (key == Level.NETHER) {
				lines.add(Component.translatable("nitrogenium.info.overworld", pos.getX() * 8, pos.getZ() * 8)
						.withStyle(net.minecraft.ChatFormatting.GREEN));
			}
		}
		if (cfg.infoHudSpeed && cam != null) {
			lines.add(Component.translatable("nitrogenium.info.speed", String.format(Locale.ROOT, "%.1f", speed(cam))));
		}

		Direction facing = cam.getDirection();
		String axis = switch (facing) {
			case NORTH -> "-Z";
			case SOUTH -> "+Z";
			case WEST -> "-X";
			case EAST -> "+X";
			default -> "";
		};
		if (cfg.infoHudFacing) {
			lines.add(Component.translatable("nitrogenium.info.facing",
					Component.translatable("nitrogenium.info.dir." + facing.getSerializedName()), axis));
		}

		Level world = client.level;
		if (cfg.infoHudBiome && world != null) {
			world.getBiome(pos).unwrapKey().ifPresent(key ->
					lines.add(Component.translatable("nitrogenium.info.biome",
							Component.translatable(Util.makeDescriptionId("biome", key.identifier())))));
		}
		if (cfg.infoHudLight && world != null) {
			int block = world.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos);
			int sky = world.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos);
			// mobs spawn on blocks with block light 0
			lines.add(Component.translatable("nitrogenium.info.light", Component.literal(Integer.toString(block))
					.withStyle(block == 0 ? net.minecraft.ChatFormatting.RED : net.minecraft.ChatFormatting.YELLOW), sky));
		}
		if (cfg.infoHudFps) {
			Component fps = Component.translatable("nitrogenium.info.fps", client.getFps());
			if (!client.isLocalServer() && client.getConnection() != null && client.player != null) {
				var entry = client.getConnection().getPlayerInfo(client.player.getUUID());
				if (entry != null) fps = Component.translatable("nitrogenium.info.fps_ping", client.getFps(), entry.getLatency());
			}
			lines.add(fps);
		}
		if (cfg.deathCoordinates && cfg.lastDeathDimension != null && world != null
				&& cfg.lastDeathDimension.equals(world.dimension().identifier().toString())) {
			lines.add(Component.translatable("nitrogenium.info.death",
					cfg.lastDeathX + " " + cfg.lastDeathY + " " + cfg.lastDeathZ).withStyle(net.minecraft.ChatFormatting.GRAY));
		}
		if (cfg.infoHudTemperature) {
			Component t = dev.nitrogenium.gui.hud.Temperatures.line(dev.nitrogenium.gui.hud.HudLayout.editing);
			if (t != null) lines.add(t);
		}
		if (cfg.infoHudClock) {
			String clock = java.time.LocalTime.now().format(CLOCK);
			int battery = dev.nitrogenium.governor.ThermalProbe.batteryPercent();
			lines.add(battery >= 0 ? Component.translatable("nitrogenium.info.clock_battery", clock, battery)
					: Component.translatable("nitrogenium.info.clock", clock));
		}
		if (cfg.infoHudTime && world != null) {
			long time = world.getOverworldClockTime();
			long day = time / 24000L + 1;
			int ticks = (int) (time % 24000L);
			int hours = (ticks / 1000 + 6) % 24;
			int minutes = (ticks % 1000) * 60 / 1000;
			Component timeLine = Component.translatable("nitrogenium.info.time", day,
					String.format(Locale.ROOT, "%02d:%02d", hours, minutes));
			// beds work from 12542 to 23459 (or during a thunderstorm)
			boolean canSleep = world.dimension() == Level.OVERWORLD && (world.isThundering() || (ticks >= 12542 && ticks < 23460));
			if (canSleep) {
				timeLine = timeLine.copy().append(Component.translatable("nitrogenium.info.can_sleep").withStyle(net.minecraft.ChatFormatting.AQUA));
			}
			lines.add(timeLine);
		}
	}
}
