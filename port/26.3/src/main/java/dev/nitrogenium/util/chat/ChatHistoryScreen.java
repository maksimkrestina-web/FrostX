package dev.nitrogenium.util.chat;

import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoScreen;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.util.Ui;
import dev.nitrogenium.util.map.Waypoints;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What was said: a touch copies a line, a place in it can become a mark on the map, a link can be opened. Above it a search and what
 * to show: all of it, what was meant for the player, places, links.
 */
public final class ChatHistoryScreen extends CryoScreen {
	private enum Show { ALL, ME, PLACES, LINKS }

	private static final int LINE = 10, PAD = 5, GAP = 3, SIDE = 18;

	private record Row(ChatHistory.Entry entry, List<FormattedCharSequence> lines, int top, int height) {
	}

	private static Show show = Show.ALL;
	private final List<ChatHistory.Entry> all = ChatHistory.lines();
	private final List<Row> rows = new ArrayList<>();
	private final CryoButton[] tabs = new CryoButton[Show.values().length];
	private EditBox search;
	private String words = "";
	private int content;
	private double scroll, wanted;
	private ChatHistory.Entry done;
	private Component said = Component.empty();
	private long doneAt;
	private double pressed;
	private boolean moved;
	private final long[] clock = new long[1];

	public ChatHistoryScreen(Screen parent) {
		super(Component.translatable("nitrogenium.chat.copy_title"), parent);
	}

	private int left() {
		return Math.max(8, (width - 440) / 2);
	}

	private int right() {
		return width - left();
	}

	private int top() {
		return HEADER + 30;
	}

	private int bottom() {
		return height - 32;
	}

	@Override
	protected void init() {
		int w = right() - left(), fw = Math.min(140, w / 3), tw = (w - fw - 4) / tabs.length;
		for (Show s : Show.values()) {
			tabs[s.ordinal()] = addRenderableWidget(new CryoButton(left() + s.ordinal() * tw, HEADER + 5, tw - 2, 20, Component.translatable("nitrogenium.chat.show." + s.name().toLowerCase(Locale.ROOT)), b -> {
				show = s;
				lay(true);
			}));
		}
		search = field(right() - fw, HEADER + 5, fw, 20, Component.translatable("nitrogenium.chat.search"));
		search.setMaxLength(40);
		search.setHint(Component.translatable("nitrogenium.chat.search").withStyle(ChatFormatting.DARK_GRAY));
		search.setValue(words);
		search.setResponder(s -> {
			words = s.trim().toLowerCase(Locale.ROOT);
			lay(true);
		});
		addRenderableWidget(search);
		addRenderableWidget(new CryoButton(width / 2 - 60, height - 26, 120, 20, Component.translatable("gui.done"), b -> onClose()).primary());
		lay(true);
	}

	private static boolean wanted(ChatHistory.Entry e) {
		return switch (show) {
			case ALL -> true;
			case ME -> e.to();
			case PLACES -> e.place() != null;
			case LINKS -> e.link() != null;
		};
	}

	/** Lays out what is to be seen, the newest at the bottom. */
	private void lay(boolean end) {
		rows.clear();
		int w = right() - left() - 6 - PAD * 2 - 34 - SIDE * 2, y = 0;
		for (ChatHistory.Entry e : all) {
			if (!wanted(e) || !words.isEmpty() && !e.plain().toLowerCase(Locale.ROOT).contains(words)) continue;
			List<FormattedCharSequence> lines = font.split(e.text(), w);
			int h = Math.max(1, lines.size()) * LINE + PAD * 2 - 2;
			rows.add(new Row(e, lines, y, h));
			y += h + GAP;
		}
		content = Math.max(0, y - GAP);
		if (end) scroll = wanted = most();
		for (Show s : Show.values()) if (tabs[s.ordinal()] != null) tabs[s.ordinal()].lit(s == show);
	}

	private int most() {
		return Math.max(0, content - (bottom() - top()));
	}

	private Row at(double y) {
		double inside = y - top() + scroll;
		for (Row r : rows) if (inside >= r.top && inside < r.top + r.height) return r;
		return null;
	}

	@Override
	protected void drawContent(GuiGraphicsExtractor c, int mouseX, int mouseY, float delta) {
		scroll = CryoTheme.approach((float) scroll, (float) wanted, 22f, CryoTheme.frameDelta(clock));
		fieldFrame(c, search);
		int l = left(), r = right() - 6, top = top(), bottom = bottom();
		if (rows.isEmpty()) {
			panel(c, l, top, right() - l, 30);
			Ui.centered(c, font, Component.translatable(all.isEmpty() ? "nitrogenium.chat.copy_empty" : "nitrogenium.chat.search_none"), width / 2, top + 11, CryoTheme.TEXT_DIM);
			return;
		}
		boolean inside = mouseY >= top && mouseY < bottom && mouseX >= l && mouseX < r;
		Row over = inside ? at(mouseY) : null;
		c.enableScissor(l, top, right(), bottom);
		for (Row row : rows) {
			int y = top + row.top - (int) Math.round(scroll);
			if (y + row.height < top || y > bottom) continue;
			ChatHistory.Entry e = row.entry;
			boolean now = e == done && System.currentTimeMillis() - doneAt < 1400;
			CryoTheme.glass(c, l, y, r - l, row.height, now ? CryoTheme.alpha(CryoTheme.EMERALD, 0x38) : row == over ? CryoTheme.PANEL_RAISED : CryoTheme.PANEL,
					now ? CryoTheme.EMERALD : row == over ? CryoTheme.BORDER_HI : CryoTheme.BORDER);
			if (e.to()) c.fill(l, y + 2, l + 2, y + row.height - 2, CryoTheme.ICE);
			Ui.text(c, font, e.time(), l + PAD + 1, y + PAD, CryoTheme.TEXT_MUTED, false);
			int ly = y + PAD;
			for (FormattedCharSequence line : row.lines) {
				Ui.text(c, font, line, l + PAD + 34, ly, CryoTheme.TEXT, false);
				ly += LINE;
			}
			int x = r - SIDE;
			if (now) Ui.text(c, font, said, r - PAD - font.width(said), y + PAD, CryoTheme.EMERALD, false);
			else {
				if (e.link() != null) {
					sign(c, Glyph.SHARE, x, y, row, over, mouseX);
					x -= SIDE;
				}
				if (e.place() != null) {
					sign(c, Glyph.PIN, x, y, row, over, mouseX);
					x -= SIDE;
				}
				if (e.times() > 1) {
					String n = "\u00d7" + e.times();
					Ui.text(c, font, n, x + SIDE - PAD - font.width(n), y + PAD, CryoTheme.AMBER, false);
				}
			}
		}
		c.disableScissor();
		int view = bottom - top;
		if (content > view) {
			int h = Math.max(14, view * view / content), y = top + (int) ((view - h) * (scroll / most()));
			CryoTheme.rounded(c, right() - 3, y, 3, h, CryoTheme.alpha(CryoTheme.ICE, 0x90));
		}
	}

	private static void sign(GuiGraphicsExtractor c, Glyph g, int x, int y, Row row, Row over, int mouseX) {
		boolean here = row == over && mouseX >= x && mouseX < x + SIDE;
		g.draw(c, x + 4, y + (row.height - 9) / 2, here ? 0xFFFFFFFF : CryoTheme.ICE);
	}

	private void touch(Row row, double x) {
		ChatHistory.Entry e = row.entry;
		int at = right() - 6 - SIDE;
		if (e.link() != null) {
			if (x >= at) {
				ConfirmLinkScreen.confirmLinkNow(this, java.net.URI.create(e.link()));
				return;
			}
			at -= SIDE;
		}
		if (e.place() != null && x >= at) {
			int[] p = e.place();
			Waypoints.addAt(minecraft, Waypoints.nextName(), p[0], p[1], p[2]);
			say(e, "nitrogenium.chat.marked");
			return;
		}
		minecraft.keyboardHandler.setClipboard(e.plain());
		say(e, "nitrogenium.chat.copied");
	}

	private void say(ChatHistory.Entry e, String key) {
		done = e;
		doneAt = System.currentTimeMillis();
		said = Component.translatable(key);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		pressed = click.y();
		moved = click.y() < top() || click.y() >= bottom();
		return super.mouseClicked(click, doubled) || !moved;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
		if (Math.abs(click.y() - pressed) > 4) moved = true;
		scroll(-dy);
		scroll = wanted;
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent click) {
		if (!moved && click.x() >= left() && click.x() < right() - 6) {
			Row row = at(click.y());
			if (row != null) touch(row, click.x());
		}
		moved = true;
		return super.mouseReleased(click);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double sideways, double lines) {
		scroll(-lines * LINE * 4);
		return true;
	}

	private void scroll(double by) {
		wanted = Math.max(0, Math.min(most(), wanted + by));
	}
}
