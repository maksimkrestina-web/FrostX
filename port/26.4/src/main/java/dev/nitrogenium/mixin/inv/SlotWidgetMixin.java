package dev.nitrogenium.mixin.inv;

import dev.nitrogenium.util.Ui;
import dev.nitrogenium.util.inv.ChestSearch;
import dev.nitrogenium.util.inv.SlotLocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks on slots: what is locked, what the search has not found. Since 26.4 a slot draws itself. */
@Mixin(SlotWidget.class)
public abstract class SlotWidgetMixin {
	@Shadow
	@Final
	private Slot slot;

	@Inject(method = "extractWidgetRenderState", at = @At("RETURN"))
	private void nitrogenium$mark(GuiGraphicsExtractor c, CallbackInfo ci) {
		if (!(Minecraft.getInstance().gui.screen() instanceof AbstractContainerScreen<?> w) || w instanceof CreativeModeInventoryScreen) return;
		HandledScreenAccessor at = (HandledScreenAccessor) w;
		Ui.push(c);
		Ui.move(c, at.nitrogenium$x(), at.nitrogenium$y());
		ChestSearch.draw(c, w, slot);
		SlotLocks.draw(c, slot);
		Ui.pop(c);
	}
}
