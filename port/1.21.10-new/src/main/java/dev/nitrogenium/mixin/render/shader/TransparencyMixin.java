package dev.nitrogenium.mixin.render.shader;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.nitrogenium.render.light.Lighting;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** "Improved transparency" draws see-through things into targets of its own; the built-in shaders need them in one. */
@Mixin(Minecraft.class)
public abstract class TransparencyMixin {
	@ModifyReturnValue(method = "useShaderTransparency", at = @At("RETURN"))
	private static boolean nitrogenium$oneTarget(boolean improved) {
		return improved && !Lighting.running();
	}
}
