package dev.nitrogenium.mixin.client;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.governor.FrameSections;
import dev.nitrogenium.governor.PerformanceGovernor;
import dev.nitrogenium.gui.NitrogeniumOptionsScreen;
import dev.nitrogenium.gui.ScreenRedirect;
import dev.nitrogenium.render.terrain.ChunkStreaming;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftClientMixin {

	/** Frame timing for the governor and telemetry HUD (render thread). */
	@Inject(method = "runTick(Z)V", at = @At("HEAD"))
	private void nitrogenium$onFrameStart(boolean tick, CallbackInfo ci) {
		Minecraft self = (Minecraft) (Object) this;
		PerformanceGovernor.get().onFrame(self);
		FrameSections.enter("nitrogenium:frame");
		ChunkStreaming.updateCamera(self);
		dev.nitrogenium.util.Utilities.onFrame(self);
		dev.nitrogenium.render.region.RegionRenderer.onFrameStart(self);
		dev.nitrogenium.render.cull.OcclusionCuller.onFrameStart(self);
		dev.nitrogenium.render.terrain.TerrainShader.onFrame(self);
		dev.nitrogenium.render.post.Taa.nextFrame();
		FrameSections.leave();
	}

	/**
	 * Every path that opens vanilla Video Settings (options menu, pause menu, Mod Menu, other mods)
	 * goes through setScreen, so swapping the screen here covers all of them.
	 */
	@ModifyVariable(method = "setScreen(Lnet/minecraft/client/gui/screens/Screen;)V", at = @At("HEAD"), argsOnly = true)
	private Screen nitrogenium$redirectVideoSettings(Screen screen) {
		Minecraft self = (Minecraft) (Object) this;
		if (screen instanceof OptionsSubScreen) {
			// Show the user's real values in any options screen, never governor-lowered ones.
			PerformanceGovernor.get().restoreBaseline(self);
		}
		if (screen instanceof VideoSettingsScreen video && !ScreenRedirect.consumeBypass()
				&& NitrogeniumConfig.get().replaceVideoSettings) {
			Screen parent = ((GameOptionsScreenAccessor) video).nitrogenium$getParent();
			return new NitrogeniumOptionsScreen(parent);
		}
		return screen;
	}
}
