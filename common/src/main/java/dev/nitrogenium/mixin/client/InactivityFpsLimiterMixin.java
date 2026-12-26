package dev.nitrogenium.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.platform.FramerateLimitTracker;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Pause-menu and background FPS limits: a world nobody watches at full speed only costs battery. */
@Mixin(FramerateLimitTracker.class)
public abstract class InactivityFpsLimiterMixin {
	@ModifyReturnValue(method = "getFramerateLimit", at = @At("RETURN"))
	private int nitrogenium$menuFps(int limit) {
		Minecraft client = Minecraft.getInstance();
		// the game drops to 30 FPS after a minute without input, which is exactly what a benchmark looks like
		if (dev.nitrogenium.bench.Benchmark.running() || dev.nitrogenium.film.Film.busy()) return client.options.framerateLimit().get();
		// in the background (another window or app in front) nobody looks at the game: save power
		int background = NitrogeniumConfig.get().backgroundFpsLimit;
		if (background > 0 && client.level != null && !client.isWindowActive()) limit = Math.min(limit, background);
		int menu = NitrogeniumConfig.get().menuFpsLimit;
		if (menu <= 0) return limit;
		if (client.level == null || client.screen == null || !client.screen.isPauseScreen()) return limit;
		return Math.min(limit, menu);
	}
}
