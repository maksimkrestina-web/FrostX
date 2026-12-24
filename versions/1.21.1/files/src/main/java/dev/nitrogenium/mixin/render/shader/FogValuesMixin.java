package dev.nitrogenium.mixin.render.shader;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.terrain.Terrain;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.FogRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** With the built-in shaders the air is drawn by them: the game's own fog is moved out of sight, its values are kept. */
@Mixin(FogRenderer.class)
public abstract class FogValuesMixin {
	@Inject(method = "setupFog", at = @At("RETURN"))
	private static void nitrogenium$clearAir(Camera camera, FogRenderer.FogMode mode, float distance, boolean thick, float partialTick, CallbackInfo ci) {
		if (mode == FogRenderer.FogMode.FOG_TERRAIN) Terrain.fog(RenderSystem.getShaderFogEnd());
		if (!Lighting.drawing()) return;
		if (mode == FogRenderer.FogMode.FOG_TERRAIN) Lighting.fog(RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd());
		RenderSystem.setShaderFogStart(1e8f);
		RenderSystem.setShaderFogEnd(2e8f);
	}
}
