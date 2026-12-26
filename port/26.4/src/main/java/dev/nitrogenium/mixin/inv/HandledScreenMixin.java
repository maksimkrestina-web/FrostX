package dev.nitrogenium.mixin.inv;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.util.inv.ChestSearch;
import dev.nitrogenium.util.inv.SlotLocks;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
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
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Windows with slots: a stroke over them with nothing on the pointer moves each stack to the other side (the game does nothing on such
 * a stroke), locks are set by touching, and what is locked or not found is marked.
 */
@Mixin(AbstractContainerScreen.class)
public abstract class HandledScreenMixin {
	@Shadow
	@Final
	protected AbstractContainerMenu menu;
	/** Slots this stroke has been to. */
	@Unique
	private final IntOpenHashSet nitrogenium$been = new IntOpenHashSet();

	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$press(MouseButtonEvent click, boolean doubled, CallbackInfoReturnable<Boolean> cir) {
		nitrogenium$been.clear();
		SlotWidget at = ((HandledScreenAccessor) this).nitrogenium$hoveredSlot();
		if (at == null) return;
		Slot s = at.slot();
		// the game itself takes care of the first one
		nitrogenium$been.add(s.index);
		if (SlotLocks.touched(Minecraft.getInstance(), s)) cir.setReturnValue(true);
	}

	@Inject(method = "mouseReleased", at = @At("HEAD"))
	private void nitrogenium$release(MouseButtonEvent click, CallbackInfoReturnable<Boolean> cir) {
		nitrogenium$been.clear();
	}

	@Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$stroke(MouseButtonEvent click, double dx, double dy, CallbackInfoReturnable<Boolean> cir) {
		if (click.button() != 0 || !NitrogeniumConfig.get().dragMove || !menu.getCarried().isEmpty() || (Object) this instanceof CreativeModeInventoryScreen) return;
		HandledScreenAccessor self = (HandledScreenAccessor) this;
		SlotWidget at = self.nitrogenium$hoveredSlot();
		if (at == null) return;
		Slot s = at.slot();
		if (!s.hasItem() || !nitrogenium$been.add(s.index) || SlotLocks.touched(Minecraft.getInstance(), s)) return;
		self.nitrogenium$click(at, s.index, 0, ContainerInput.QUICK_MOVE);
		cir.setReturnValue(true);
	}
}
