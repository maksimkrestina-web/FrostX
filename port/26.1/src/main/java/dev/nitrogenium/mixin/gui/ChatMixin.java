package dev.nitrogenium.mixin.gui;

import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.theme.Theme;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The chat in the style of the mod: its lines have their own surface, new ones slide in. */
@Mixin(ChatComponent.class)
public abstract class ChatMixin {
	@Unique
	private static final float SLIDE = 220f;
	@Shadow
	private int chatScrollbarPos;
	@Unique
	private long nitrogenium$came;
	@Unique
	private boolean nitrogenium$moved;

	@Inject(method = "addMessageToDisplayQueue", at = @At("HEAD"))
	private void nitrogenium$comes(GuiMessage message, CallbackInfo ci) {
		nitrogenium$came = System.nanoTime();
	}

	@Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;IIILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;Z)V", at = @At("HEAD"))
	private void nitrogenium$begin(GuiGraphicsExtractor g, Font font, int ticks, int mouseX, int mouseY, ChatComponent.DisplayMode open, boolean click, CallbackInfo ci) {
		Theme.inChat = true;
		float t = (System.nanoTime() - nitrogenium$came) / 1e6f / SLIDE;
		nitrogenium$moved = Theme.chat() && Theme.smooth() && t < 1f && chatScrollbarPos == 0;
		if (!nitrogenium$moved) return;
		Ui.push(g);
		Ui.move(g, 0f, 9f * (1f - CryoTheme.easeOutCubic(t)));
	}

	@Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;IIILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;Z)V", at = @At("RETURN"))
	private void nitrogenium$end(GuiGraphicsExtractor g, Font font, int ticks, int mouseX, int mouseY, ChatComponent.DisplayMode open, boolean click, CallbackInfo ci) {
		Theme.inChat = false;
		if (nitrogenium$moved) Ui.pop(g);
		nitrogenium$moved = false;
	}
}
