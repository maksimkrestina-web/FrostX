package dev.nitrogenium.mixin.inv;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.nitrogenium.util.inv.ContainerTooltip;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Optional;

/** Boxes show what is in them. */
@Mixin(ItemStack.class)
public abstract class ItemStackTooltipMixin {
	@ModifyReturnValue(method = "getTooltipImage", at = @At("RETURN"))
	private Optional<TooltipComponent> nitrogenium$picture(Optional<TooltipComponent> usual) {
		return ContainerTooltip.picture((ItemStack) (Object) this, usual);
	}
}
