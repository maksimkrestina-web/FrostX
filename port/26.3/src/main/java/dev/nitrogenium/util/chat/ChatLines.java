package dev.nitrogenium.util.chat;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.util.Ui;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.sounds.SoundEvents;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * What the chat gets besides its words: the head of who writes, the time, a mark and a soft sound if somebody means the player, and
 * a number instead of the same line ten times. On its screen a button for the player's own place and one for the history.
 */
public final class ChatLines {
	private ChatLines() {
	}

	/** @param line what is shown; {@code again} it takes the place of the last one */
	public record Dressed(Component line, boolean again) {
	}

	/** A line on its way into the chat. */
	public static Dressed dress(Component text) {
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		Minecraft client = Minecraft.getInstance();
		String plain = text.getString();
		boolean to = !told(text) && client.getUser() != null && ChatText.mentions(plain, client.getUser().getName());
		int times = ChatHistory.add(text, plain, to);
		if (to && cfg.chatMentions) Ui.sound(client, SoundEvents.NOTE_BLOCK_PLING, 1.6f);
		MutableComponent out = Component.empty();
		if (to && cfg.chatMentions) out.append(Component.literal("\u25b6 ").withStyle(s -> s.withColor(CryoTheme.ICE & 0xffffff)));
		if (cfg.chatTimestamps) out.append(Component.literal(LocalTime.now().format(ChatHistory.TIME) + " ").withStyle(s -> s.withColor(0x64748B)));
		if (cfg.chatHeads) {
			PlayerInfo who = writer(client, plain);
			Component head = who == null ? null : Ui.head(who.getProfile());
			if (head != null) out.append(head).append(" ");
		}
		out.append(text);
		boolean again = times > 1 && cfg.chatStack;
		if (again) out.append(Component.literal("  \u00d7" + times).withStyle(s -> s.withColor(0xF7C35F)));
		return new Dressed(out, again);
	}

	/** The game itself says it: names in it are not meant to be read by their owners. */
	private static boolean told(Component c) {
		if (!(c.getContents() instanceof TranslatableContents t)) return false;
		String k = t.getKey();
		return k.startsWith("multiplayer.") || k.startsWith("chat.type.advancement") || k.equals("chat.type.admin") || k.startsWith("death.") || k.startsWith("commands.");
	}

	private static PlayerInfo writer(Minecraft client, String plain) {
		if (client.getConnection() == null) return null;
		List<String> names = new ArrayList<>();
		for (PlayerInfo p : client.getConnection().getOnlinePlayers()) names.add(Ui.name(p.getProfile()));
		String who = ChatText.sender(plain, names);
		return who == null ? null : client.getConnection().getPlayerInfo(who);
	}

	// ---------------------------------------------------------------- buttons

	public static void register() {
		ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
			if (!(screen instanceof ChatScreen) || !NitrogeniumConfig.get().chatCopy) return;
			var all = Screens.getWidgets(screen);
			all.add(new CryoButton(w - 24, 4, 20, 20, Component.translatable("nitrogenium.chat.copy_open"), b -> client.gui.setScreen(new ChatHistoryScreen(screen))).sign(Glyph.COPY)
					.tooltip(Component.translatable("nitrogenium.chat.copy_open")));
			// long to type on a phone
			all.add(new CryoButton(w - 48, 4, 20, 20, Component.translatable("nitrogenium.chat.coordinates"), b -> write(client, screen)).sign(Glyph.PIN)
					.tooltip(Component.translatable("nitrogenium.chat.coordinates")));
		});
	}

	/** The player's own place into the line that is being written. */
	private static void write(Minecraft client, Screen screen) {
		if (client.player == null) return;
		for (var e : screen.children()) {
			if (!(e instanceof EditBox field)) continue;
			BlockPos at = client.player.blockPosition();
			String where = Ui.dimension(client.level), before = field.getValue();
			String name = Component.translatableWithFallback("nitrogenium.dimension." + where.substring(where.indexOf(':') + 1).replace('/', '.'), where).getString();
			field.insertText((before.isEmpty() || before.endsWith(" ") ? "" : " ") + at.getX() + " " + at.getY() + " " + at.getZ() + " (" + name + ")");
			screen.setFocused(field);
			return;
		}
	}
}
