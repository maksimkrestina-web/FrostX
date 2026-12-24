package dev.nitrogenium.mixin.util;

import dev.nitrogenium.util.tool.AutoTool;
import dev.nitrogenium.util.tool.ToolGuard;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Digging: the best tool is selected before the first hit, and a tool about to break stops. */
@Mixin(MultiPlayerGameMode.class)
public abstract class DiggingMixin {
	@Shadow
	private void ensureHasSentCarriedItem() {
	}

	@Inject(method = "startDestroyBlock", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$start(BlockPos pos, Direction side, CallbackInfoReturnable<Boolean> cir) {
		Minecraft client = Minecraft.getInstance();
		// the server must know about the new tool before it hears about the block
		if (AutoTool.onStartDigging(client, pos)) ensureHasSentCarriedItem();
		if (ToolGuard.blocks(client, pos)) cir.setReturnValue(false);
	}

	@Inject(method = "continueDestroyBlock", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$continue(BlockPos pos, Direction side, CallbackInfoReturnable<Boolean> cir) {
		if (ToolGuard.blocks(Minecraft.getInstance(), pos)) {
			((MultiPlayerGameMode) (Object) this).stopDestroyBlock();
			cir.setReturnValue(false);
		}
	}
}
