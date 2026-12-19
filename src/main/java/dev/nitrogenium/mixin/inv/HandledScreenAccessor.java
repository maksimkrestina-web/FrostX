package dev.nitrogenium.mixin.inv;

import net.minecraft.client.gui.screen.ingame.HandledScreen;
import org.spongepowered.asm.mixin.Mixin;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Background position (sort button) and slot helpers of container screens. */
@Mixin(HandledScreen.class)
public interface HandledScreenAccessor {
	@Accessor("x")
	int nitrogenium$x();

	@Accessor("y")
	int nitrogenium$y();

	@Accessor("backgroundWidth")
	int nitrogenium$backgroundWidth();

	@Invoker("getSlotAt")
	Slot nitrogenium$slotAt(double x, double y);

	@Invoker("onMouseClick")
	void nitrogenium$click(Slot slot, int slotId, int button, SlotActionType actionType);
}
