package dev.nitrogenium.mixin.inv;

import dev.nitrogenium.config.NitrogeniumConfig;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Drag-to-move (like Mouse Tweaks): with nothing on the cursor, dragging over slots moves each
 * stack to the other side, as a shift-click would. Vanilla does nothing for an empty-cursor drag,
 * so nothing it does is replaced; on touch screens it is a plain swipe that starts on an empty slot.
 */
@Mixin(AbstractContainerScreen.class)
public abstract class HandledScreenMixin {
	@Shadow
	@Final
	protected AbstractContainerMenu menu;

	@Unique
	private final IntOpenHashSet nitrogenium$dragged = new IntOpenHashSet();

	@Inject(method = "mouseClicked", at = @At("HEAD"))
	private void nitrogenium$dragStart(MouseButtonEvent click, boolean doubled, CallbackInfoReturnable<Boolean> cir) {
		nitrogenium$dragged.clear();
		// the slot under the press is handled by vanilla's own click
		SlotWidget slot = ((HandledScreenAccessor) this).nitrogenium$hoveredSlot();
		if (slot != null) nitrogenium$dragged.add(slot.slot().index);
	}

	@Inject(method = "mouseReleased", at = @At("HEAD"))
	private void nitrogenium$dragEnd(MouseButtonEvent click, CallbackInfoReturnable<Boolean> cir) {
		nitrogenium$dragged.clear();
	}

	@Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$dragMove(MouseButtonEvent click, double offsetX, double offsetY, CallbackInfoReturnable<Boolean> cir) {
		if (click.button() != 0 || !NitrogeniumConfig.get().dragMove) return;
		if ((Object) this instanceof CreativeModeInventoryScreen) return;
		if (!menu.getCarried().isEmpty()) return;
		SlotWidget widget = ((HandledScreenAccessor) this).nitrogenium$hoveredSlot();
		Slot slot = widget != null ? widget.slot() : null;
		if (slot == null || !slot.hasItem() || !nitrogenium$dragged.add(slot.index)) return;
		((HandledScreenAccessor) this).nitrogenium$click(widget, slot.index, 0, ContainerInput.QUICK_MOVE);
		cir.setReturnValue(true);
	}
}
