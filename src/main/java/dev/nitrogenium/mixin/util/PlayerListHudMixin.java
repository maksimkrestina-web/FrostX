package dev.nitrogenium.mixin.util;

import dev.nitrogenium.compat.Gfx;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ping in milliseconds (coloured green to red) in place of the five signal bars. */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerListHudMixin {
	@Inject(method = "renderPingIcon", at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$pingNumber(GuiGraphics context, int width, int x, int y, PlayerInfo entry, CallbackInfo ci) {
		if (!NitrogeniumConfig.get().pingNumbers) return;
		int ms = entry.getLatency();
		String text = ms < 0 ? "?" : Integer.toString(ms);
		int color = ms < 0 ? 0xFFAAAAAA : ms < 80 ? 0xFF55FF55 : ms < 150 ? 0xFFFFFF55 : ms < 300 ? 0xFFFFAA00 : 0xFFFF5555;
		var tr = Minecraft.getInstance().font;
		Gfx.text(context, tr, text, x + width - tr.width(text) - 1, y, color, true);
		ci.cancel();
	}
}
