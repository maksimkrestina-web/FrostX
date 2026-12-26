package dev.nitrogenium.mixin.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The list of players says how many milliseconds away each is, from green to red, instead of drawing bars. */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerListHudMixin {
	/** Room for three digits; the bars need less. */
	@ModifyConstant(method = "extractRenderState", constant = @Constant(intValue = 13), require = 0)
	private int nitrogenium$room(int room) {
		return NitrogeniumConfig.get().pingNumbers ? 24 : room;
	}

	@Inject(method = "extractPingIcon", at = @At("HEAD"), cancellable = true, require = 0)
	private void nitrogenium$ping(GuiGraphicsExtractor c, int width, int x, int y, PlayerInfo who, CallbackInfo ci) {
		if (!NitrogeniumConfig.get().pingNumbers) return;
		int ms = who.getLatency();
		String text = ms < 0 ? "?" : ms > 9999 ? "9999" : Integer.toString(ms);
		int color = ms < 0 ? CryoTheme.TEXT_MUTED : ms < 150 ? CryoTheme.lerpColor(0xFF6EE7A8, 0xFFFDE047, ms / 150f) : CryoTheme.lerpColor(0xFFFDE047, 0xFFFB7185, (ms - 150) / 200f);
		var font = Minecraft.getInstance().font;
		Ui.text(c, font, text, x + width - font.width(text) - 1, y, color, true);
		ci.cancel();
	}
}
