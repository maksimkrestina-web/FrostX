package dev.nitrogenium.mixin.inv;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Background position (sort button) and slot helpers of container screens. */
@Mixin(AbstractContainerScreen.class)
public interface HandledScreenAccessor {
	@Accessor("leftPos")
	int nitrogenium$x();

	@Accessor("topPos")
	int nitrogenium$y();

	@Accessor("imageWidth")
	int nitrogenium$backgroundWidth();

	@Invoker("getHoveredSlot")
	SlotWidget nitrogenium$hoveredSlot();

	@Invoker("slotClicked")
	void nitrogenium$click(SlotWidget slot, int slotId, int button, ContainerInput actionType);
}
