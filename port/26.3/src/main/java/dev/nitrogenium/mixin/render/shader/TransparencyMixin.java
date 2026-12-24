package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** "Improved transparency" draws see-through things into targets of its own; the built-in shaders need them in one. */
@Mixin(GameRenderer.class)
public abstract class TransparencyMixin {
	@ModifyReturnValue(method = "useImprovedTransparency", at = @At("RETURN"))
	private boolean nitrogenium$oneTarget(boolean improved) {
		return improved && !Lighting.running();
	}
}
