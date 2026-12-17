package dev.frostx.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.frostx.config.FrostXConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.InactivityFpsLimiter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Pause-menu FPS limit: the world behind a pause or settings screen does not need full speed. */
@Mixin(InactivityFpsLimiter.class)
public abstract class InactivityFpsLimiterMixin {
	@ModifyReturnValue(method = "update", at = @At("RETURN"))
	private int frostx$menuFps(int limit) {
		int menu = FrostXConfig.get().menuFpsLimit;
		if (menu <= 0) return limit;
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.world == null || client.currentScreen == null || !client.currentScreen.shouldPause()) return limit;
		return Math.min(limit, menu);
	}
}
