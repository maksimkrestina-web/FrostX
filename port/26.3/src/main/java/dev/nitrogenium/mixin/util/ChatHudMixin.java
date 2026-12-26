package dev.nitrogenium.mixin.util;

import dev.nitrogenium.util.chat.ChatLines;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

/** Every line on its way into the chat passes {@link ChatLines}. */
@Mixin(ChatComponent.class)
public abstract class ChatHudMixin {
	@Shadow
	@Final
	private List<GuiMessage> allMessages;
	@Shadow
	@Final
	private List<GuiMessage.Line> trimmedMessages;

	@ModifyVariable(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
			at = @At("HEAD"), argsOnly = true, require = 0)
	private Component nitrogenium$dress(Component text) {
		if (text == null) return null;
		ChatLines.Dressed d = ChatLines.dress(text);
		if (d.again() && !allMessages.isEmpty() && !trimmedMessages.isEmpty()) {
			// the newest is the first, and of its lines the last one
			allMessages.remove(0);
			trimmedMessages.remove(0);
			while (!trimmedMessages.isEmpty() && !trimmedMessages.get(0).endOfEntry()) trimmedMessages.remove(0);
		}
		return d.line();
	}
}
