package dev.nitrogenium.mixin.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.sounds.SoundEvents;

/**
 * Chat in the Nitrogenium style: a dim time stamp in front of every message, and messages that
 * mention the player's name get an ice-blue marker and a soft ping sound.
 */
@Mixin(ChatComponent.class)
public abstract class ChatHudMixin {
	@Unique
	private static final DateTimeFormatter NITROGENIUM$TIME = DateTimeFormatter.ofPattern("HH:mm");

	@ModifyVariable(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
			at = @At("HEAD"), argsOnly = true, require = 0)
	private Component nitrogenium$decorate(Component message) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (message == null || (!cfg.chatTimestamps && !cfg.chatMentions)) return message;
		var out = Component.empty();
		if (cfg.chatMentions && nitrogenium$mentions(message)) {
			out.append(Component.literal("\u25B6 ").withStyle(s -> s.withColor(TextColor.fromRgb(0x7DD3FC))));
			Minecraft client = Minecraft.getInstance();
			client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.6f, 0.25f));
		}
		if (cfg.chatTimestamps) {
			out.append(Component.literal(LocalTime.now().format(NITROGENIUM$TIME) + " ").withStyle(s -> s.withColor(TextColor.fromRgb(0x64748B))));
		}
		return out.append(message);
	}

	@Unique
	private static boolean nitrogenium$mentions(Component message) {
		Minecraft client = Minecraft.getInstance();
		if (client.getUser() == null) return false;
		String name = client.getUser().getName();
		if (name == null || name.length() < 3) return false;
		// "Alex joined the game", advancements and deaths name the player without addressing them
		if (message.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
				&& (t.getKey().startsWith("multiplayer.") || t.getKey().startsWith("chat.type.advancement") || t.getKey().equals("chat.type.admin") || t.getKey().startsWith("death.")
				|| t.getKey().startsWith("commands."))) return false;
		return dev.nitrogenium.util.chat.Mentions.mentioned(message.getString(), name);
	}
}
