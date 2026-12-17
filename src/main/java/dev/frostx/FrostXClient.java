package dev.frostx;

import dev.frostx.config.FrostXConfig;
import dev.frostx.config.Preset;
import dev.frostx.core.detect.DriverProfile;
import dev.frostx.core.detect.EnvironmentDetector;
import dev.frostx.core.detect.EnvironmentInfo;
import dev.frostx.core.detect.GraphicsBackend;
import dev.frostx.governor.PerformanceGovernor;
import dev.frostx.governor.ThermalProbe;
import dev.frostx.gui.FrostXOptionsScreen;
import dev.frostx.gui.FrostXHudOverlay;
import dev.frostx.mixin.client.MinecraftClientInvoker;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

public final class FrostXClient implements ClientModInitializer {
	private static KeyBinding openOptionsKey;
	private static KeyBinding toggleHudKey;

	@Override
	public void onInitializeClient() {
		FrostXConfig.get();
		EnvironmentDetector.detectEarly();
		ThermalProbe.start();
		dev.frostx.governor.AllocationMonitor.start();

		KeyBinding.Category category = KeyBinding.Category.create(Identifier.of(FrostX.MOD_ID, "main"));
		openOptionsKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.frostx.open_options", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_O, category));
		toggleHudKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
				"key.frostx.toggle_hud", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_F8, category));
		dev.frostx.util.Utilities.registerKeys(category);

		HudElementRegistry.addLast(Identifier.of(FrostX.MOD_ID, "telemetry"), FrostXHudOverlay::render);
		HudElementRegistry.addLast(Identifier.of(FrostX.MOD_ID, "info"), dev.frostx.util.InfoHud::render);
		HudElementRegistry.addLast(Identifier.of(FrostX.MOD_ID, "extras"), dev.frostx.util.HudExtras::render);

		ClientLifecycleEvents.CLIENT_STARTED.register(FrostXClient::onClientStarted);
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			PerformanceGovernor.get().restoreBaseline(client);
			client.options.write();
			FrostXConfig.save();
		});
		ClientTickEvents.END_CLIENT_TICK.register(FrostXClient::onEndTick);

		FrostX.LOGGER.info("[FrostX] Initialized");
	}

	/** Render thread, GL context current, first resource load finished. */
	private static void onClientStarted(MinecraftClient client) {
		EnvironmentInfo env = EnvironmentDetector.probeGl();
		dev.frostx.core.jvm.JvmTuner.applyAsync(env);
		FrostXConfig cfg = FrostXConfig.get();
		GameOptions options = client.options;
		boolean reloadTextures = false;

		if (FrostXConfig.wasCreatedFresh() && env.android()) {
			Preset preset = choosePreset(env);
			int mipmapsBefore = options.getMipmapLevels().getValue();
			preset.apply(cfg, options);
			reloadTextures = mipmapsBefore != options.getMipmapLevels().getValue();
			FrostX.LOGGER.info("[FrostX] First launch on {}: applied preset {}", env.launcher().displayName(), preset);
		}

		if (cfg.autoDriverWorkarounds && env.android()) {
			DriverProfile driver = env.driver();
			int mipmaps = options.getMipmapLevels().getValue();
			if (mipmaps > driver.maxMipmapLevels()) {
				options.getMipmapLevels().setValue(driver.maxMipmapLevels());
				reloadTextures = true;
			}
			if (driver.disableAnisotropy() && options.getMaxAnisotropy().getValue() != 0) {
				options.getMaxAnisotropy().setValue(0);
				reloadTextures = true;
			}
		}

		if (reloadTextures) {
			MinecraftClientInvoker invoker = (MinecraftClientInvoker) client;
			invoker.frostx$setMipmapLevels(options.getMipmapLevels().getValue());
			invoker.frostx$reloadResourcesConcurrently();
		}
		options.write();
		FrostXConfig.save();
	}

	private static Preset choosePreset(EnvironmentInfo env) {
		if (env.heapMaxMb() < 1200) return Preset.EXTREME_POTATO;
		if (env.heapMaxMb() < 2200 || env.backend() == GraphicsBackend.GL4ES || env.cpuCores() <= 4) {
			return Preset.BATTERY_SAVER;
		}
		return Preset.BALANCED;
	}

	private static void onEndTick(MinecraftClient client) {
		dev.frostx.util.Utilities.onTick(client);
		dev.frostx.util.Reminders.onTick(client);
		while (openOptionsKey.wasPressed()) {
			if (client.currentScreen == null) {
				client.setScreen(new FrostXOptionsScreen(null));
			}
		}
		while (toggleHudKey.wasPressed()) {
			FrostXConfig cfg = FrostXConfig.get();
			cfg.telemetryHud = !cfg.telemetryHud;
			FrostXConfig.save();
		}
	}
}
