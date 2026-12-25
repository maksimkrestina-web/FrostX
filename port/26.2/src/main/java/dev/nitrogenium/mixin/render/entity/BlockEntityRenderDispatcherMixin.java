package dev.nitrogenium.mixin.render.entity;

import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** As {@link EntityRenderDispatcherMixin}, for chests, signs and the like. */
@Mixin(BlockEntityRenderDispatcher.class)
public abstract class BlockEntityRenderDispatcherMixin {
	@Shadow
	private Map<BlockEntityType<?>, BlockEntityRenderer<?, ?>> renderers;

	@Inject(method = "onResourceManagerReload", at = @At("RETURN"))
	private void nitrogenium$faster(CallbackInfo ci) {
		renderers = new Reference2ObjectOpenHashMap<>(renderers, 0.25f);
	}
}
