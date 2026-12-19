package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.entity.Entity;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Util;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Compact info panel: coordinates, facing, biome and in-game time, without opening F3. */
public final class InfoHud {
	private static final int PAD = 4;
	private static final List<Text> lines = new ArrayList<>(4);
	/** Layout of {@link #lines}, made once per rebuild: no text reordering or width pass per frame. */
	private static OrderedText[] laidOut = new OrderedText[8];
	private static int laidOutCount;
	private static int maxWidth;
	private static long lastBuild;

	private InfoHud() {
	}

	public static void render(DrawContext c, RenderTickCounter tickCounter) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		MinecraftClient client = MinecraftClient.getInstance();
		if (!cfg.infoHud || client.options.hudHidden || client.world == null) return;
		Entity cam = client.getCameraEntity();
		if (cam == null) return;

		long now = System.currentTimeMillis();
		if (now - lastBuild >= 100L) {
			lastBuild = now;
			rebuild(client, cam, cfg);
			layout(client.textRenderer);
		}

		if (laidOutCount == 0) return;
		TextRenderer tr = client.textRenderer;
		int w = maxWidth + PAD * 2;
		int h = laidOutCount * 10 + PAD * 2 - 1;

		int sw = c.getScaledWindowWidth();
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
			c.drawText(tr, laidOut[i], PAD, ty, 0xFFE6F2FF, true);
			ty += 10;
		}
		HudLayout.end(c);
	}

	private static void layout(TextRenderer tr) {
		int n = lines.size();
		if (laidOut.length < n) laidOut = new OrderedText[n];
		int w = 0;
		for (int i = 0; i < n; i++) {
			OrderedText t = lines.get(i).asOrderedText();
			laidOut[i] = t;
			w = Math.max(w, tr.getWidth(t));
		}
		for (int i = n; i < laidOutCount; i++) laidOut[i] = null;
		laidOutCount = n;
		maxWidth = w;
	}

	private static void rebuild(MinecraftClient client, Entity cam, NitrogeniumConfig cfg) {
		lines.clear();
		BlockPos pos = cam.getBlockPos();
		if (cfg.infoHudCoords) {
			lines.add(Text.literal(String.format(Locale.ROOT, "X %d   Y %d   Z %d", pos.getX(), pos.getY(), pos.getZ())));
		}
		if (cfg.infoHudNether && client.world != null) {
			var key = client.world.getRegistryKey();
			if (key == World.OVERWORLD) {
				lines.add(Text.translatable("nitrogenium.info.nether", Math.floorDiv(pos.getX(), 8), Math.floorDiv(pos.getZ(), 8))
						.formatted(net.minecraft.util.Formatting.RED));
			} else if (key == World.NETHER) {
				lines.add(Text.translatable("nitrogenium.info.overworld", pos.getX() * 8, pos.getZ() * 8)
						.formatted(net.minecraft.util.Formatting.GREEN));
			}
		}
		if (cfg.infoHudSpeed && cam != null) {
			var v = cam.getVelocity();
			double bps = Math.sqrt(v.x * v.x + v.z * v.z) * 20.0;
			lines.add(Text.translatable("nitrogenium.info.speed", String.format(Locale.ROOT, "%.1f", bps)));
		}

		Direction facing = cam.getHorizontalFacing();
		String axis = switch (facing) {
			case NORTH -> "-Z";
			case SOUTH -> "+Z";
			case WEST -> "-X";
			case EAST -> "+X";
			default -> "";
		};
		if (cfg.infoHudFacing) {
			lines.add(Text.translatable("nitrogenium.info.facing",
					Text.translatable("nitrogenium.info.dir." + facing.asString()), axis));
		}

		World world = client.world;
		if (cfg.infoHudBiome && world != null) {
			world.getBiome(pos).getKey().ifPresent(key ->
					lines.add(Text.translatable("nitrogenium.info.biome",
							Text.translatable(Util.createTranslationKey("biome", key.getValue())))));
		}
		if (cfg.infoHudLight && world != null) {
			int block = world.getLightLevel(net.minecraft.world.LightType.BLOCK, pos);
			int sky = world.getLightLevel(net.minecraft.world.LightType.SKY, pos);
			// mobs spawn on blocks with block light 0
			lines.add(Text.translatable("nitrogenium.info.light", Text.literal(Integer.toString(block))
					.formatted(block == 0 ? net.minecraft.util.Formatting.RED : net.minecraft.util.Formatting.YELLOW), sky));
		}
		if (cfg.infoHudFps) {
			Text fps = Text.translatable("nitrogenium.info.fps", client.getCurrentFps());
			if (!client.isInSingleplayer() && client.getNetworkHandler() != null && client.player != null) {
				var entry = client.getNetworkHandler().getPlayerListEntry(client.player.getUuid());
				if (entry != null) fps = Text.translatable("nitrogenium.info.fps_ping", client.getCurrentFps(), entry.getLatency());
			}
			lines.add(fps);
		}
		if (cfg.deathCoordinates && cfg.lastDeathDimension != null && world != null
				&& cfg.lastDeathDimension.equals(world.getRegistryKey().getValue().toString())) {
			lines.add(Text.translatable("nitrogenium.info.death",
					cfg.lastDeathX + " " + cfg.lastDeathY + " " + cfg.lastDeathZ).formatted(net.minecraft.util.Formatting.GRAY));
		}
		if (cfg.infoHudTemperature) {
			Text t = dev.nitrogenium.gui.hud.Temperatures.line(dev.nitrogenium.gui.hud.HudLayout.editing);
			if (t != null) lines.add(t);
		}
		if (cfg.infoHudTime && world != null) {
			long time = world.getTimeOfDay();
			long day = time / 24000L + 1;
			int ticks = (int) (time % 24000L);
			int hours = (ticks / 1000 + 6) % 24;
			int minutes = (ticks % 1000) * 60 / 1000;
			Text timeLine = Text.translatable("nitrogenium.info.time", day,
					String.format(Locale.ROOT, "%02d:%02d", hours, minutes));
			// beds work from 12542 to 23459 (or during a thunderstorm)
			boolean canSleep = world.getRegistryKey() == World.OVERWORLD && (world.isThundering() || (ticks >= 12542 && ticks < 23460));
			if (canSleep) {
				timeLine = timeLine.copy().append(Text.translatable("nitrogenium.info.can_sleep").formatted(net.minecraft.util.Formatting.AQUA));
			}
			lines.add(timeLine);
		}
	}
}
