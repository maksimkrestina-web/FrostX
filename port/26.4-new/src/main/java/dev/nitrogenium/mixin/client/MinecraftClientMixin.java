package dev.nitrogenium.mixin.client;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.governor.Pace;
import dev.nitrogenium.gui.NitrogeniumOptionsScreen;
import dev.nitrogenium.gui.ScreenRedirect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftClientMixin {

	@Inject(method = "runTick(Z)V", at = @At("HEAD"))
	private void nitrogenium$onFrameStart(boolean tick, CallbackInfo ci) {
		Minecraft self = (Minecraft) (Object) this;
		Pace.frame(self);
		dev.nitrogenium.util.Utilities.onFrame(self);
		dev.nitrogenium.cull.Hidden.frame(self);
		dev.nitrogenium.cull.Particles.frame(self);
		dev.nitrogenium.render.light.Lighting.onFrame(self);
	}

}
