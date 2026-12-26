package dev.nitrogenium.mixin.render.entity;

import dev.nitrogenium.render.entity.Groups;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** The renderer of a creature is looked up four times per creature and frame: in a map that compares by identity, as the kinds of creatures do. */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {
	@Shadow
	private Map<EntityType<?>, EntityRenderer<?, ?>> renderers;
	@Shadow
	@Final
	private static RenderType SHADOW_RENDER_TYPE;

	@Inject(method = "onResourceManagerReload", at = @At("RETURN"))
	private void nitrogenium$faster(CallbackInfo ci) {
		renderers = new Reference2ObjectOpenHashMap<>(renderers, 0.25f);
		Groups.shadow(SHADOW_RENDER_TYPE);
	}
}
