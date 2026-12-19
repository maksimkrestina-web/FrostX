package dev.nitrogenium.mixin.inv;

import dev.nitrogenium.config.NitrogeniumConfig;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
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
@Mixin(HandledScreen.class)
public abstract class HandledScreenMixin {
	@Shadow
	@Final
	protected ScreenHandler handler;

	@Unique
	private final IntOpenHashSet nitrogenium$dragged = new IntOpenHashSet();

	@Inject(method = "mouseClicked", at = @At("HEAD"))
	private void nitrogenium$dragStart(Click click, boolean doubled, CallbackInfoReturnable<Boolean> cir) {
		nitrogenium$dragged.clear();
		// the slot under the press is handled by vanilla's own click
		Slot slot = ((HandledScreenAccessor) this).nitrogenium$slotAt(click.x(), click.y());
		if (slot != null) nitrogenium$dragged.add(slot.id);
	}

	@Inject(method = "mouseReleased", at = @At("HEAD"))
	private void nitrogenium$dragEnd(Click click, CallbackInfoReturnable<Boolean> cir) {
		nitrogenium$dragged.clear();
	}

	@Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$dragMove(Click click, double offsetX, double offsetY, CallbackInfoReturnable<Boolean> cir) {
		if (click.button() != 0 || !NitrogeniumConfig.get().dragMove) return;
		if ((Object) this instanceof CreativeInventoryScreen) return;
		if (!handler.getCursorStack().isEmpty()) return;
		Slot slot = ((HandledScreenAccessor) this).nitrogenium$slotAt(click.x(), click.y());
		if (slot == null || !slot.hasStack() || !nitrogenium$dragged.add(slot.id)) return;
		((HandledScreenAccessor) this).nitrogenium$click(slot, slot.id, 0, SlotActionType.QUICK_MOVE);
		cir.setReturnValue(true);
	}
}
