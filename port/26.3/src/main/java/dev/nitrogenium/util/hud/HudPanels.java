package dev.nitrogenium.util.hud;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.hud.HudLayout;
import dev.nitrogenium.core.Faults;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.util.map.Minimap;
import dev.nitrogenium.util.map.WaypointMarkers;
import dev.nitrogenium.util.view.Zoom;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Everything the utilities draw over the world, one after the other. What fails is left out from then on; the others go on. */
public final class HudPanels {
	private interface Part {
		void draw(GuiGraphicsExtractor c, Minecraft client);
	}

	private static final Part[] PARTS = {dev.nitrogenium.egg.Eggs::render, DangerGlow::render, HudPanels::marks, MeterPanel::render, HudPanels::map, InfoPanel::render, CompassBar::render, Zoom::render, LookPanel::render, GearPanel::render, EffectsPanel::render,
			FoodBar::render, KeysPanel::render, dev.nitrogenium.util.shots.Shots::render, PickupLog::render, FlightPanel::render, dev.nitrogenium.bench.Benchmark::render};
	private static final boolean[] BROKEN = new boolean[PARTS.length];

	private HudPanels() {
	}

	public static void render(GuiGraphicsExtractor c, DeltaTracker ticks) {
		Minecraft client = Minecraft.getInstance();
		if (client.gui.hud.isHidden() || client.level == null || client.player == null) return;
		HudLayout.newFrame();
		for (int i = 0; i < PARTS.length; i++) {
			if (BROKEN[i]) continue;
			try {
				PARTS[i].draw(c, client);
			} catch (RuntimeException e) {
				BROKEN[i] = true;
				Nitrogenium.LOGGER.error("[Nitrogenium] A panel has failed and is left out until the next start", e);
				Faults.report("panel");
			}
		}
	}

	private static void map(GuiGraphicsExtractor c, Minecraft client) {
		if (NitrogeniumConfig.get().minimap) Minimap.render(c, client);
	}

	private static void marks(GuiGraphicsExtractor c, Minecraft client) {
		if (NitrogeniumConfig.get().waypoints) WaypointMarkers.render(c, client);
	}

	/** Leaving the world: nothing of it is kept. */
	public static void reset() {
		MeterPanel.reset();
		InfoPanel.reset();
		LookPanel.reset();
		GearPanel.reset();
		EffectsPanel.reset();
		PickupLog.reset();
		FlightPanel.reset();
		DangerGlow.reset();
	}
}
