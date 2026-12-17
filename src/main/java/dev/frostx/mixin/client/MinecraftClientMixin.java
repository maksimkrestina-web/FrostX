package dev.frostx.mixin.client;

import dev.frostx.config.FrostXConfig;
import dev.frostx.governor.PerformanceGovernor;
import dev.frostx.gui.FrostXOptionsScreen;
import dev.frostx.gui.ScreenRedirect;
import dev.frostx.render.terrain.ChunkStreaming;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.option.GameOptionsScreen;
import net.minecraft.client.gui.screen.option.VideoOptionsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin {

	/** Frame timing for the governor and telemetry HUD (render thread). */
	@Inject(method = "render(Z)V", at = @At("HEAD"))
	private void frostx$onFrameStart(boolean tick, CallbackInfo ci) {
		MinecraftClient self = (MinecraftClient) (Object) this;
		PerformanceGovernor.get().onFrame(self);
		ChunkStreaming.updateCamera(self);
		dev.frostx.util.Utilities.onFrame(self);
		dev.frostx.render.region.RegionRenderer.onFrameStart(self);
		dev.frostx.render.cull.OcclusionCuller.onFrameStart(self);
	}

	/**
	 * Every path that opens vanilla Video Settings (options menu, pause menu, Mod Menu, other mods)
	 * goes through setScreen, so swapping the screen here covers all of them.
	 */
	@ModifyVariable(method = "setScreen(Lnet/minecraft/client/gui/screen/Screen;)V", at = @At("HEAD"), argsOnly = true)
	private Screen frostx$redirectVideoSettings(Screen screen) {
		MinecraftClient self = (MinecraftClient) (Object) this;
		if (screen instanceof GameOptionsScreen) {
			// Show the user's real values in any options screen, never governor-lowered ones.
			PerformanceGovernor.get().restoreBaseline(self);
		}
		if (screen instanceof VideoOptionsScreen video && !ScreenRedirect.consumeBypass()
				&& FrostXConfig.get().replaceVideoSettings) {
			Screen parent = ((GameOptionsScreenAccessor) video).frostx$getParent();
			return new FrostXOptionsScreen(parent);
		}
		return screen;
	}
}
