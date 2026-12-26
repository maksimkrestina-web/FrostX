package dev.nitrogenium.mixin.render.entity;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * In every frame the game prepares room for an item in each hand and on the head of every creature, and Fabric's renderer
 * hangs a buffer on it. Hardly any of them holds something: the room is made when an item needs it.
 */
@Mixin(ItemStackRenderState.class)
public abstract class ItemStackRenderStateMixin {
	@Shadow
	private int activeLayerCount;
	@Shadow
	private ItemStackRenderState.LayerRenderState[] layers;

	@WrapOperation(method = "<init>", at = @At(value = "NEW", target = "net/minecraft/client/renderer/item/ItemStackRenderState$LayerRenderState"))
	private ItemStackRenderState.LayerRenderState nitrogenium$later(ItemStackRenderState owner, Operation<ItemStackRenderState.LayerRenderState> original) {
		return null;
	}

	@ModifyReturnValue(method = "newLayer", at = @At("RETURN"))
	private ItemStackRenderState.LayerRenderState nitrogenium$now(ItemStackRenderState.LayerRenderState layer) {
		return layer != null ? layer : nitrogenium$make(activeLayerCount - 1);
	}

	/** Asked for its light even when it is empty. */
	@ModifyReturnValue(method = "firstLayer", at = @At("RETURN"))
	private ItemStackRenderState.LayerRenderState nitrogenium$first(ItemStackRenderState.LayerRenderState layer) {
		return layer != null ? layer : nitrogenium$make(0);
	}

	@Unique
	private ItemStackRenderState.LayerRenderState nitrogenium$make(int i) {
		return layers[i] = ((ItemStackRenderState) (Object) this).new LayerRenderState();
	}
}
