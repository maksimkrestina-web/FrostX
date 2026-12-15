package dev.frostx.mixin.util;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.frostx.render.scale.RenderScaler;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Hands the reduced-resolution framebuffer to the world renderer while the scaled pass runs. */
@Mixin(MinecraftClient.class)
public abstract class FramebufferOverrideMixin {
	@ModifyReturnValue(method = "getFramebuffer", at = @At("RETURN"))
	private Framebuffer frostx$scaledWorldFramebuffer(Framebuffer original) {
		Framebuffer scaled = RenderScaler.override();
		return scaled != null ? scaled : original;
	}
}
