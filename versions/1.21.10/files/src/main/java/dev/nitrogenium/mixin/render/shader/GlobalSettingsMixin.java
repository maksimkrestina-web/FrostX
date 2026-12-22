package dev.nitrogenium.mixin.render.shader;

import dev.nitrogenium.render.post.SunState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlobalSettingsUniform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Updates the sun direction once a frame, when vanilla fills its Globals block. On 1.21.10 that block
 * has no spare bytes (GameTime sits where 1.21.11 left padding), so the terrain shader gets the sun
 * through the terrain draws' texture matrix instead (see TerrainTransformMixin).
 */
@Mixin(GlobalSettingsUniform.class)
public abstract class GlobalSettingsMixin {
	@Inject(method = "update", at = @At("HEAD"))
	private void nitrogenium$sun(CallbackInfo ci) {
		SunState.update(Minecraft.getInstance());
	}
}
