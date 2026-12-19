package dev.nitrogenium.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.InactivityFpsLimiter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Pause-menu and background FPS limits: a world nobody watches at full speed only costs battery. */
@Mixin(InactivityFpsLimiter.class)
public abstract class InactivityFpsLimiterMixin {
	@ModifyReturnValue(method = "update", at = @At("RETURN"))
	private int nitrogenium$menuFps(int limit) {
		MinecraftClient client = MinecraftClient.getInstance();
		// in the background (another window or app in front) nobody looks at the game: save power
		int background = NitrogeniumConfig.get().backgroundFpsLimit;
		if (background > 0 && client.world != null && !client.isWindowFocused()) limit = Math.min(limit, background);
		int menu = NitrogeniumConfig.get().menuFpsLimit;
		if (menu <= 0) return limit;
		if (client.world == null || client.currentScreen == null || !client.currentScreen.shouldPause()) return limit;
		return Math.min(limit, menu);
	}
}
