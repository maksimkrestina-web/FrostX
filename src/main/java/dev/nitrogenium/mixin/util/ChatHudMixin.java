package dev.nitrogenium.mixin.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.text.TextColor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Chat in the Nitrogenium style: a dim time stamp in front of every message, and messages that
 * mention the player's name get an ice-blue marker and a soft ping sound.
 */
@Mixin(ChatHud.class)
public abstract class ChatHudMixin {
	@Unique
	private static final DateTimeFormatter NITROGENIUM$TIME = DateTimeFormatter.ofPattern("HH:mm");

	@ModifyVariable(method = "addMessage(Lnet/minecraft/text/Text;Lnet/minecraft/network/message/MessageSignatureData;Lnet/minecraft/client/gui/hud/MessageIndicator;)V",
			at = @At("HEAD"), argsOnly = true, require = 0)
	private Text nitrogenium$decorate(Text message) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (message == null || (!cfg.chatTimestamps && !cfg.chatMentions)) return message;
		var out = Text.empty();
		if (cfg.chatMentions && nitrogenium$mentions(message)) {
			out.append(Text.literal("\u25B6 ").styled(s -> s.withColor(TextColor.fromRgb(0x7DD3FC))));
			MinecraftClient client = MinecraftClient.getInstance();
			client.getSoundManager().play(PositionedSoundInstance.ui(SoundEvents.BLOCK_NOTE_BLOCK_PLING, 1.6f));
		}
		if (cfg.chatTimestamps) {
			out.append(Text.literal(LocalTime.now().format(NITROGENIUM$TIME) + " ").styled(s -> s.withColor(TextColor.fromRgb(0x64748B))));
		}
		return out.append(message);
	}

	@Unique
	private static boolean nitrogenium$mentions(Text message) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.getSession() == null) return false;
		String name = client.getSession().getUsername();
		if (name == null || name.length() < 3) return false;
		String text = message.getString();
		String lower = text.toLowerCase(Locale.ROOT), n = name.toLowerCase(Locale.ROOT);
		// your own chat line ("<Name> ...") is not a mention
		if (lower.startsWith("<" + n + ">") || lower.startsWith("[" + n + "]")) return false;
		return lower.contains(n);
	}
}
