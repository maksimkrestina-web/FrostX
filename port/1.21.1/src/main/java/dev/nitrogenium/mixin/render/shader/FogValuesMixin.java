package dev.nitrogenium.mixin.render.shader;

import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.terrain.Terrain;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** With the built-in shaders the air is drawn by them: the game's own fog is moved out of sight, its values are kept. */
@Mixin(FogRenderer.class)
public abstract class FogValuesMixin {
	@Inject(method = "setupFog", at = @At("RETURN"))
	private static void nitrogenium$clearAir(Camera camera, FogRenderer.FogMode mode, float distance, boolean thick, float partialTick, CallbackInfo ci) {
		boolean land = mode == FogRenderer.FogMode.FOG_TERRAIN;
		float end = RenderSystem.getShaderFogEnd();
		if (land) {
			boolean open = !thick && camera.getFluidInCamera() == FogType.NONE
					&& !(camera.getEntity() instanceof LivingEntity e && (e.hasEffect(MobEffects.BLINDNESS) || e.hasEffect(MobEffects.DARKNESS)));
			float rain = Minecraft.getInstance().level == null ? 0f : Minecraft.getInstance().level.getRainLevel(partialTick);
			// the air of later versions: a veil that is thick after a thousand blocks, earlier in the rain, apart from the edge of the world
			float[] f = {0f, open ? 1024f - 512f * rain : end, RenderSystem.getShaderFogStart(), end, end};
			FarWorld.fog(f, open);
			if (FarWorld.on()) {
				RenderSystem.setShaderFogStart(f[0]);
				RenderSystem.setShaderFogEnd(f[1]);
				RenderSystem.setShaderFogShape(FogShape.SPHERE);
			}
			Terrain.fog(RenderSystem.getShaderFogEnd());
		} else if (FarWorld.on()) RenderSystem.setShaderFogEnd(Math.max(end, Math.min(512f, FarWorld.reach(end))));
		if (!Lighting.drawing()) return;
		if (land) Lighting.fog(RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd());
		RenderSystem.setShaderFogStart(1e8f);
		RenderSystem.setShaderFogEnd(2e8f);
	}
}
