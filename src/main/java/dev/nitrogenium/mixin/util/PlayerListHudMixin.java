package dev.nitrogenium.mixin.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.hud.PlayerListHud;
import net.minecraft.client.network.PlayerListEntry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Ping in milliseconds (coloured green to red) in place of the five signal bars. */
@Mixin(PlayerListHud.class)
public abstract class PlayerListHudMixin {
	@Inject(method = "renderLatencyIcon", at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$pingNumber(DrawContext context, int width, int x, int y, PlayerListEntry entry, CallbackInfo ci) {
		if (!NitrogeniumConfig.get().pingNumbers) return;
		int ms = entry.getLatency();
		String text = ms < 0 ? "?" : Integer.toString(ms);
		int color = ms < 0 ? 0xFFAAAAAA : ms < 80 ? 0xFF55FF55 : ms < 150 ? 0xFFFFFF55 : ms < 300 ? 0xFFFFAA00 : 0xFFFF5555;
		var tr = MinecraftClient.getInstance().textRenderer;
		context.drawText(tr, text, x + width - tr.getWidth(text) - 1, y, color, true);
		ci.cancel();
	}
}
