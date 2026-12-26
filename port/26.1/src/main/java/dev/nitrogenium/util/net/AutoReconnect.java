package dev.nitrogenium.util.net;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.mixin.util.DisconnectedScreenAccessor;
import dev.nitrogenium.util.Ui;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * Back to the server after the connection broke. Waits a little longer after every try; meanwhile {@link Knock} asks whether the
 * server can be reached, and as soon as it answers again nobody waits for the rest: after a tunnel or a lift the game goes on by
 * itself. If the server has said why it does not want the player, only the button is there.
 */
public final class AutoReconnect {
	private static final int TRIES = 6;
	/** A connection that has held for so long begins the count anew; a server that lets one in and throws one out does not. */
	private static final long HELD = 30_000;
	private static final String[] FINAL = {"banned", "banned_ip", "not_whitelisted", "kicked", "outdated_client", "incompatible", "duplicate_login", "unverified_username"};

	private static ServerData server;
	private static long joined;
	private static int tries;

	/** The screen this counts on; it is laid out again when the window changes. */
	private static Screen on;
	private static long from, until;
	private static CryoButton again;

	private AutoReconnect() {
	}

	public static void register() {
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			ServerData s = client.getCurrentServer();
			if (s == null || client.isLocalServer()) return;
			server = s;
			joined = System.currentTimeMillis();
		});
		ScreenEvents.AFTER_INIT.register(AutoReconnect::opened);
	}

	private static void opened(Minecraft client, Screen screen, int w, int h) {
		if (!(screen instanceof DisconnectedScreen) || server == null) return;
		if (on != screen) {
			on = screen;
			long now = System.currentTimeMillis();
			if (joined != 0 && now - joined >= HELD) tries = 0;
			joined = 0;
			until = 0;
			if (NitrogeniumConfig.get().autoReconnect && tries < TRIES && !isFinal(screen)) {
				from = now;
				until = now + Backoff.delaySeconds(tries, Math.random()) * 1000L;
				Knock.start(server.ip);
			}
			ScreenEvents.afterTick(screen).register(s -> tick(client, s));
			ScreenEvents.remove(screen).register(s -> {
				if (on == s) stop();
			});
		}
		int y = h - 32;
		again = new CryoButton(w / 2 - 100, y, until == 0 ? 200 : 176, 20, Component.translatable("nitrogenium.reconnect.now"), b -> go(client)).primary();
		Screens.getWidgets(screen).add(again);
		if (until == 0) return;
		CryoButton no = new CryoButton(w / 2 + 80, y, 20, 20, Component.translatable("gui.cancel"), b -> {
			stop();
			Ui.show(b, false);
			again.setWidth(200);
		}).danger().sign(Glyph.CROSS);
		Screens.getWidgets(screen).add(no);
		ScreenEvents.afterExtract(screen).register((s, c, mouseX, mouseY, delta) -> draw(client, c, w, y));
	}

	private static void stop() {
		until = 0;
		Knock.stop();
	}

	private static void tick(Minecraft client, Screen screen) {
		if (on != screen || until == 0) return;
		long now = System.currentTimeMillis();
		// it answers again: a moment for the rest of the network, then in
		if (Knock.answered() && now - from > 1500) until = Math.min(until, now + 1000);
		if (now >= until) go(client);
	}

	private static void draw(Minecraft client, GuiGraphicsExtractor c, int w, int y) {
		if (until == 0) return;
		long now = System.currentTimeMillis();
		int left = (int) Math.max(0, (until - now + 999) / 1000), x = w / 2 - 100;
		boolean there = Knock.answered();
		CryoTheme.glass(c, x, y - 26, 200, 22, CryoTheme.PANEL, CryoTheme.BORDER);
		(there ? Glyph.CHECK : Glyph.SIGNAL).draw(c, x + 7, y - 20, there ? CryoTheme.EMERALD : CryoTheme.AMBER);
		Ui.text(c, client.font, Component.translatable(there ? "nitrogenium.reconnect.back" : "nitrogenium.reconnect.wait", left), x + 21, y - 19, CryoTheme.TEXT, false);
		String n = tries + 1 + " / " + TRIES;
		Ui.text(c, client.font, n, x + 194 - client.font.width(n), y - 19, CryoTheme.TEXT_MUTED, false);
		float part = Math.min(1f, (now - from) / (float) Math.max(1, until - from));
		c.fill(x + 1, y - 5, x + 1 + Math.round(198 * part), y - 4, there ? CryoTheme.EMERALD : CryoTheme.CYAN);
	}

	/** The server's own words say that another try is of no use. */
	private static boolean isFinal(Screen screen) {
		DisconnectionDetails d = screen instanceof DisconnectedScreenAccessor a ? a.nitrogenium$info() : null;
		return d != null && d.reason() != null && isFinal(d.reason());
	}

	private static boolean isFinal(Component why) {
		if (why.getContents() instanceof TranslatableContents t) for (String f : FINAL) if (t.getKey().startsWith("multiplayer.disconnect." + f)) return true;
		for (Component c : why.getSiblings()) if (isFinal(c)) return true;
		return false;
	}

	private static void go(Minecraft client) {
		tries++;
		stop();
		on = null;
		ConnectScreen.startConnecting(new JoinMultiplayerScreen(new TitleScreen()), client, ServerAddress.parseString(server.ip), server, false, null);
	}
}
