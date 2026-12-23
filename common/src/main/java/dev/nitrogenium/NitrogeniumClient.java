package dev.nitrogenium;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.config.Preset;
import dev.nitrogenium.core.detect.DriverProfile;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.core.detect.EnvironmentInfo;
import dev.nitrogenium.core.detect.GraphicsBackend;
import dev.nitrogenium.governor.PerformanceGovernor;
import dev.nitrogenium.governor.ThermalProbe;
import dev.nitrogenium.gui.NitrogeniumOptionsScreen;
import dev.nitrogenium.gui.NitrogeniumHudOverlay;
import dev.nitrogenium.mixin.client.MinecraftClientInvoker;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

public final class NitrogeniumClient implements ClientModInitializer {
	private static KeyMapping openOptionsKey;
	private static KeyMapping toggleHudKey;

	@Override
	public void onInitializeClient() {
		NitrogeniumConfig.get();
		EnvironmentDetector.detectEarly();
		ThermalProbe.start();
		dev.nitrogenium.governor.AllocationMonitor.start();

		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(Nitrogenium.MOD_ID, "main"));
		openOptionsKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.nitrogenium.open_options", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_O, category));
		toggleHudKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.nitrogenium.toggle_hud", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_F8, category));
		dev.nitrogenium.util.Utilities.registerKeys(category);
		dev.nitrogenium.util.inv.InventoryTweaks.register();
		dev.nitrogenium.util.chat.ChatCopy.register();
		dev.nitrogenium.util.AutoReconnect.register();
		dev.nitrogenium.util.inv.ContainerTooltip.register();
		dev.nitrogenium.util.map.Waypoints.register();
		dev.nitrogenium.util.map.WaypointKeys.register(category);

		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Nitrogenium.MOD_ID, "telemetry"), (c, t) -> hud(NitrogeniumHudOverlay::render, c, t));
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Nitrogenium.MOD_ID, "info"), (c, t) -> hud(dev.nitrogenium.util.InfoHud::render, c, t));
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(Nitrogenium.MOD_ID, "extras"), (c, t) -> hud(dev.nitrogenium.util.HudExtras::render, c, t));

		ClientLifecycleEvents.CLIENT_STARTED.register(NitrogeniumClient::onClientStarted);
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			PerformanceGovernor.get().restoreBaseline(client);
			client.options.save();
			NitrogeniumConfig.save();
		});
		ClientTickEvents.END_CLIENT_TICK.register(NitrogeniumClient::onEndTick);
		// leaving a world: drop per-world caches so the closed ClientWorld and its buffers are not kept
		// in the old generation while the menus (or the next world) load
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register(
				(handler, client) -> client.execute(NitrogeniumClient::onWorldLeave));
		// a (re)loaded chunk is sampled again by the map cache on its next pass
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_LOAD.register(
				(world, chunk) -> dev.nitrogenium.util.map.MapTiles.onChunkLoad(world, chunk.getPos().x, chunk.getPos().z));
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents.CHUNK_LOAD.register(
				(world, chunk) -> dev.nitrogenium.bench.Flight.chunkArrived());

		Nitrogenium.LOGGER.info("[Nitrogenium] Initialized");
	}

	/** Render thread, GL context current, first resource load finished. */
	private static void onClientStarted(Minecraft client) {
		EnvironmentInfo env = EnvironmentDetector.probeGl();
		dev.nitrogenium.core.jvm.JvmTuner.applyAsync(env);
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		Options options = client.options;
		boolean reloadTextures = false;

		if (NitrogeniumConfig.wasCreatedFresh() && env.android()) {
			Preset preset = choosePreset(env);
			int mipmapsBefore = options.mipmapLevels().get();
			preset.apply(cfg, options);
			reloadTextures = mipmapsBefore != options.mipmapLevels().get();
			Nitrogenium.LOGGER.info("[Nitrogenium] First launch on {}: applied preset {}", env.launcher().displayName(), preset);
		}

		if (cfg.autoDriverWorkarounds && env.android()) {
			DriverProfile driver = env.driver();
			int mipmaps = options.mipmapLevels().get();
			if (mipmaps > driver.maxMipmapLevels()) {
				options.mipmapLevels().set(driver.maxMipmapLevels());
				reloadTextures = true;
			}
			if (driver.disableAnisotropy()) {
				OptionInstance<Integer> anisotropy = options.maxAnisotropyBit();
				int off = lowestAccepted(anisotropy, anisotropy.get());
				if (anisotropy.get() != off) {
					anisotropy.set(off);
					reloadTextures = true;
				}
			}
		}

		if (reloadTextures) {
			MinecraftClientInvoker invoker = (MinecraftClientInvoker) client;
			invoker.nitrogenium$setMipmapLevels(options.mipmapLevels().get());
			invoker.nitrogenium$reloadResourcesConcurrently();
		}
		options.save();
		NitrogeniumConfig.save();
	}

	/**
	 * Smallest value of 0 or 1 that the option accepts, i.e. anisotropic filtering off. 1.21.11 rejects
	 * 0 ("Illegal option value 0") and then falls back to the default, so writing 0 never sticks and
	 * the comparison would trigger a full resource reload on every launch. If neither is accepted the
	 * current value is returned, which leaves the option untouched.
	 */
	public static int lowestAccepted(OptionInstance<Integer> option, int fallback) {
		for (int candidate = 0; candidate <= 1; candidate++) {
			if (option.values().validateValue(candidate).isPresent()) return candidate;
		}
		return fallback;
	}

	private static Preset choosePreset(EnvironmentInfo env) {
		if (env.heapMaxMb() < 1200) return Preset.EXTREME_POTATO;
		if (env.heapMaxMb() < 2200 || env.backend() == GraphicsBackend.GL4ES || env.cpuCores() <= 4) {
			return Preset.BATTERY_SAVER;
		}
		return Preset.BALANCED;
	}

	/** Client thread, after a disconnect (also when a singleplayer world is closed). */
	private static void onWorldLeave() {
		Minecraft client = Minecraft.getInstance();
		dev.nitrogenium.util.HudExtras.reset();
		dev.nitrogenium.util.InfoHud.reset();
		dev.nitrogenium.util.Zoom.reset();
		dev.nitrogenium.util.DangerAlerts.reset();
		dev.nitrogenium.util.tool.AutoTool.reset();
		dev.nitrogenium.util.hud.PickupLog.reset();
		dev.nitrogenium.util.hud.FlightPanel.reset();
		dev.nitrogenium.util.FreeLook.reset(client);
		dev.nitrogenium.util.inv.InventoryTweaks.reset();
		dev.nitrogenium.util.inv.ContainerTooltip.reset();
		dev.nitrogenium.util.map.MapTiles.clear();
		dev.nitrogenium.util.map.Minimap.reset();
		dev.nitrogenium.render.post.LightOverlay.reset();
		dev.nitrogenium.render.terrain.SnapshotPool.clearPool();
		dev.nitrogenium.render.region.RegionRenderer.onWorldLeave();
	}

	/** The mod's own panels, marked for the frame profiler. */
	private static void hud(java.util.function.BiConsumer<net.minecraft.client.gui.GuiGraphics, net.minecraft.client.DeltaTracker> panels,
			net.minecraft.client.gui.GuiGraphics c, net.minecraft.client.DeltaTracker t) {
		dev.nitrogenium.governor.FrameSections.enter("nitrogenium:hud");
		try {
			panels.accept(c, t);
		} finally {
			dev.nitrogenium.governor.FrameSections.leave();
		}
	}

	private static void onEndTick(Minecraft client) {
		dev.nitrogenium.governor.FrameSections.enter("nitrogenium:tick");
		try {
			tick(client);
		} finally {
			dev.nitrogenium.governor.FrameSections.leave();
		}
	}

	private static void tick(Minecraft client) {
		dev.nitrogenium.bench.Flight.onTick(client);
		dev.nitrogenium.util.Utilities.onTick(client);
		dev.nitrogenium.util.Reminders.onTick(client);
		dev.nitrogenium.core.Faults.onTick(client);
		dev.nitrogenium.util.DangerAlerts.onTick(client);
		dev.nitrogenium.util.tool.AutoTool.onTick(client);
		dev.nitrogenium.util.tool.DropGuard.onTick(client);
		dev.nitrogenium.util.hud.PickupLog.onTick(client);
		dev.nitrogenium.util.MemoryGuard.onTick(client);
		dev.nitrogenium.util.inv.InventoryTweaks.onTick(client);
		dev.nitrogenium.util.AutoSprint.onTick(client);
		dev.nitrogenium.util.ScreenshotGallery.onTick(client);
		dev.nitrogenium.render.post.LightOverlay.onTick(client);
		dev.nitrogenium.util.map.Minimap.onTick(client);
		dev.nitrogenium.util.map.Waypoints.onTick(client);
		dev.nitrogenium.util.map.WaypointKeys.onTick(client);
		dev.nitrogenium.governor.HealthWarnings.onTick(client);
		while (openOptionsKey.consumeClick()) {
			if (client.screen == null) {
				client.setScreen(new NitrogeniumOptionsScreen(null));
			}
		}
		while (toggleHudKey.consumeClick()) {
			NitrogeniumConfig cfg = NitrogeniumConfig.get();
			cfg.telemetryHud = !cfg.telemetryHud;
			NitrogeniumConfig.save();
		}
	}
}
