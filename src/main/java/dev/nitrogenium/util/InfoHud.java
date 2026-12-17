package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.entity.Entity;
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
		if (now - lastBuild >= 100L || lines.isEmpty()) {
			lastBuild = now;
			rebuild(client, cam, cfg);
		}

		TextRenderer tr = client.textRenderer;
		int w = 0;
		for (Text t : lines) w = Math.max(w, tr.getWidth(t));
		w += PAD * 2;
		int h = lines.size() * 10 + PAD * 2 - 1;

		// stay clear of the telemetry card: move right only when it occupies the top-left corner
		boolean right = cfg.telemetryHud && cfg.hudPosition == NitrogeniumConfig.HudPosition.TOP_LEFT;
		int x = right ? c.getScaledWindowWidth() - w - 4 : 4;
		int y = 4;
		if (dev.nitrogenium.gui.NitrogeniumHudOverlay.topBottom > 0
				&& x < dev.nitrogenium.gui.NitrogeniumHudOverlay.topX1 && x + w > dev.nitrogenium.gui.NitrogeniumHudOverlay.topX0) {
			y = dev.nitrogenium.gui.NitrogeniumHudOverlay.topBottom + 3; // below the FPS panel
		}

		CryoTheme.glass(c, x, y, w, h, 0xA60B1017, CryoTheme.BORDER);
		int ty = y + PAD;
		for (Text t : lines) {
			c.drawText(tr, t, x + PAD, ty, 0xFFE6F2FF, true);
			ty += 10;
		}
	}

	private static void rebuild(MinecraftClient client, Entity cam, NitrogeniumConfig cfg) {
		lines.clear();
		BlockPos pos = cam.getBlockPos();
		lines.add(Text.literal(String.format(Locale.ROOT, "X %d   Y %d   Z %d", pos.getX(), pos.getY(), pos.getZ())));

		Direction facing = cam.getHorizontalFacing();
		String axis = switch (facing) {
			case NORTH -> "-Z";
			case SOUTH -> "+Z";
			case WEST -> "-X";
			case EAST -> "+X";
			default -> "";
		};
		lines.add(Text.translatable("nitrogenium.info.facing",
				Text.translatable("nitrogenium.info.dir." + facing.asString()), axis));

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
		if (cfg.infoHudTime && world != null) {
			long time = world.getTimeOfDay();
			long day = time / 24000L + 1;
			int ticks = (int) (time % 24000L);
			int hours = (ticks / 1000 + 6) % 24;
			int minutes = (ticks % 1000) * 60 / 1000;
			lines.add(Text.translatable("nitrogenium.info.time", day,
					String.format(Locale.ROOT, "%02d:%02d", hours, minutes)));
		}
	}
}
