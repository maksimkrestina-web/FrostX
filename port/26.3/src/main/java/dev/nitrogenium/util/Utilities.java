package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.util.hud.DangerGlow;
import dev.nitrogenium.util.hud.HudPanels;
import dev.nitrogenium.util.hud.PickupLog;
import dev.nitrogenium.util.inv.ContainerTooltip;
import dev.nitrogenium.util.inv.InventoryTweaks;
import dev.nitrogenium.util.tool.AutoSprint;
import dev.nitrogenium.util.tool.AutoTool;
import dev.nitrogenium.util.tool.DropGuard;
import dev.nitrogenium.util.tool.Reminders;
import dev.nitrogenium.util.view.FreeLook;
import dev.nitrogenium.util.view.ViewKeys;
import dev.nitrogenium.util.view.Zoom;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import com.mojang.blaze3d.platform.InputConstants;

import java.util.function.Consumer;
import java.util.function.Predicate;

/** All utilities in one place: their keys, what they do every tick, and what they forget when a world is left. */
public final class Utilities {
	/** A key that switches something on and off. {@code quiet}: one sees at once whether it is on. */
	private record Switch(KeyMapping key, String option, boolean quiet, Predicate<NitrogeniumConfig> is, Consumer<NitrogeniumConfig> turn) {
	}

	private interface Tick {
		void tick(Minecraft client);
	}

	private static Switch[] switches = {};
	private static final Tick[] TICKS = {Reminders::onTick, DangerGlow::onTick, AutoTool::onTick, DropGuard::onTick, PickupLog::onTick, MemoryGuard::onTick, InventoryTweaks::onTick, AutoSprint::onTick,
			dev.nitrogenium.util.shots.Shots::onTick};

	private Utilities() {
	}

	public static void registerKeys(KeyMapping.Category category) {
		ViewKeys.register(category);
		switches = new Switch[]{
				new Switch(Ui.unboundKey("key.nitrogenium.fullbright", category), "fullbright", false, c -> c.fullbright, c -> c.fullbright = !c.fullbright),
				new Switch(Ui.unboundKey("key.nitrogenium.info_hud", category), "info_hud", true, c -> c.infoHud, c -> c.infoHud = !c.infoHud),
				new Switch(Ui.unboundKey("key.nitrogenium.hide_weather", category), "hide_weather", false, c -> c.hideWeather, c -> c.hideWeather = !c.hideWeather),
				new Switch(Ui.key("key.nitrogenium.light_overlay", InputConstants.KEY_F7, category), "light_overlay", false, c -> c.lightOverlay, c -> c.lightOverlay = !c.lightOverlay),
				new Switch(Ui.unboundKey("key.nitrogenium.chunk_borders", category), "chunk_borders", false, c -> c.chunkBorders, c -> c.chunkBorders = !c.chunkBorders),
				new Switch(Ui.unboundKey("key.nitrogenium.compass", category), "compass_bar", true, c -> c.compassBar, c -> c.compassBar = !c.compassBar),
				new Switch(Ui.unboundKey("key.nitrogenium.auto_tool", category), "auto_tool", false, c -> c.autoTool, c -> c.autoTool = !c.autoTool),
				new Switch(Ui.unboundKey("key.nitrogenium.theme", category), "theme", true, c -> c.theme, c -> c.theme = !c.theme)};
	}

	public static void onTick(Minecraft client) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		for (Switch s : switches) {
			while (s.key.consumeClick()) {
				s.turn.accept(cfg);
				NitrogeniumConfig.save();
				if (!s.quiet) say(client, s.option, s.is.test(cfg));
			}
		}
		ViewKeys.onTick(client);
		for (Tick t : TICKS) t.tick(client);
	}

	private static void say(Minecraft client, String option, boolean on) {
		Ui.overlay(client, Component.translatable("nitrogenium.toggle.message", Component.translatable("nitrogenium.option." + option),
				Component.translatable(on ? "options.on" : "options.off").withStyle(on ? ChatFormatting.GREEN : ChatFormatting.RED)));
	}

	/** Beginning of every frame, render thread. */
	public static void onFrame(Minecraft client) {
		dev.nitrogenium.bench.Benchmark.onFrame(client);
		ViewKeys.onFrame(client);
	}

	/** Leaving the world: nothing of it is kept. */
	public static void leave(Minecraft client) {
		HudPanels.reset();
		Zoom.reset();
		FreeLook.reset(client);
		AutoTool.reset();
		InventoryTweaks.reset();
		ContainerTooltip.reset();
	}
}
