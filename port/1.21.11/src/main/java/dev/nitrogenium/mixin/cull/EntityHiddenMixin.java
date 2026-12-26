package dev.nitrogenium.mixin.cull;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.nitrogenium.cull.Hidden;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** What the game would draw is left out if walls hide it. */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityHiddenMixin {
	@ModifyReturnValue(method = "shouldRender", at = @At("RETURN"))
	private boolean nitrogenium$behindWalls(boolean shown, @Local(argsOnly = true) Entity entity) {
		return shown && !Hidden.hides(entity);
	}
}
