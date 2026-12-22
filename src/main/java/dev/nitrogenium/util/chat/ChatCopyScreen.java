package dev.nitrogenium.util.chat;

import dev.nitrogenium.compat.Gfx;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoScreen;
import dev.nitrogenium.gui.cryo.CryoTheme;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import dev.nitrogenium.compat.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Chat history in the menu style: one glass card per message, a tap copies it. Newest at the bottom. */
public final class ChatCopyScreen extends CryoScreen {
	private static final int LINE = 10, PAD = 4, GAP = 3;
	private final List<ChatCopy.Entry> all = ChatCopy.snapshot();
	private List<ChatCopy.Entry> entries = all;
	private EditBox search;
	private String query = "";
	private final List<List<FormattedCharSequence>> wrapped = new ArrayList<>();
	private final List<Integer> tops = new ArrayList<>();
	private int contentH;
	private double scroll;
	private int copied = -1;
	private long copiedAt;
	private double pressY;
	private boolean moved;

	public ChatCopyScreen(Screen parent) {
		super(Component.translatable("nitrogenium.chat.copy_title"), parent);
	}

	private int left() {
		return Math.max(8, (width - 420) / 2);
	}

	private int right() {
		return width - left();
	}

	private int top() {
		return HEADER + 28;
	}

	private int bottom() {
		return height - 32;
	}

	@Override
	protected void init() {
		int fw = Math.min(150, (right() - left()) / 2);
		search = field(right() - fw, HEADER + 4, fw, 20, Component.translatable("nitrogenium.chat.search"));
		search.setMaxLength(40);
		search.setHint(Component.translatable("nitrogenium.chat.search").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
		search.setValue(query);
		addRenderableWidget(search);
		wrap();
		addRenderableWidget(new CryoButton(width / 2 - 60, height - 26, 120, 20, Component.translatable("gui.done"), b -> onClose()).primary());
	}

	@Override
	public void tick() {
		super.tick();
		if (search == null || search.getValue().equals(query)) return;
		query = search.getValue();
		String q = query.trim().toLowerCase(java.util.Locale.ROOT);
		entries = q.isEmpty() ? all : all.stream().filter(e -> e.plain().toLowerCase(java.util.Locale.ROOT).contains(q)).toList();
		copied = -1;
		wrap();
	}

	/** Lays the shown messages out and scrolls to the newest. */
	private void wrap() {
		wrapped.clear();
		tops.clear();
		int w = right() - left() - 2 * PAD - 10;
		int y = 0;
		for (ChatCopy.Entry e : entries) {
			List<FormattedCharSequence> lines = font.split(e.text(), w - 34 - (e.repeats() > 1 ? 24 : 0));
			wrapped.add(lines);
			tops.add(y);
			y += lines.size() * LINE + 2 * PAD + GAP;
		}
		contentH = y;
		scroll = Math.max(0, contentH - (bottom() - top()));
	}

	private int entryAt(double y) {
		double cy = y - top() + scroll;
		for (int i = 0; i < tops.size(); i++) {
			int t = tops.get(i), h = wrapped.get(i).size() * LINE + 2 * PAD;
			if (cy >= t && cy < t + h) return i;
		}
		return -1;
	}

	@Override
	protected void drawContent(GuiGraphics c, int mouseX, int mouseY, float delta) {
		fieldFrame(c, search);
		String hint = Component.translatable("nitrogenium.chat.copy_hint").getString();
		Gfx.text(c, font, CryoTheme.fit(font, hint, search.getX() - 12 - left()), left(), HEADER + 10, CryoTheme.TEXT_DIM, false);
		int top = top(), bottom = bottom();
		if (entries.isEmpty()) {
			panel(c, left(), top, right() - left(), 30);
			Gfx.centered(c, font, Component.translatable(all.isEmpty() ? "nitrogenium.chat.copy_empty" : "nitrogenium.chat.search_none"), width / 2, top + 11, CryoTheme.TEXT_DIM);
			return;
		}
		c.enableScissor(left(), top, right(), bottom);
		int hover = mouseY >= top && mouseY < bottom ? entryAt(mouseY) : -1;
		for (int i = 0; i < wrapped.size(); i++) {
			int y = top + tops.get(i) - (int) scroll;
			int h = wrapped.get(i).size() * LINE + 2 * PAD;
			if (y + h < top || y > bottom) continue;
			boolean flash = i == copied && System.currentTimeMillis() - copiedAt < 1500;
			int border = flash ? CryoTheme.EMERALD : i == hover ? CryoTheme.BORDER_HI : CryoTheme.BORDER;
			int fill = flash ? CryoTheme.alpha(CryoTheme.EMERALD, 0x40) : i == hover ? CryoTheme.PANEL_RAISED : CryoTheme.PANEL;
			CryoTheme.glass(c, left(), y, right() - left() - 6, h, fill, border);
			ChatCopy.Entry entry = entries.get(i);
			Gfx.text(c, font, entry.time(), left() + PAD, y + PAD, CryoTheme.TEXT_MUTED, false);
			if (entry.repeats() > 1) {
				String rep = "×" + entry.repeats();
				// right edge of the card's first line (the "copied" note uses the same place and wins while shown)
				if (!(i == copied && System.currentTimeMillis() - copiedAt < 1500)) {
					Gfx.text(c, font, rep, right() - 12 - font.width(rep), y + PAD, CryoTheme.AMBER, false);
				}
			}
			int ly = y + PAD;
			for (FormattedCharSequence line : wrapped.get(i)) {
				Gfx.text(c, font, line, left() + PAD + 32, ly, CryoTheme.TEXT, false);
				ly += LINE;
			}
			if (flash) {
				Component t = Component.translatable("nitrogenium.chat.copied");
				Gfx.text(c, font, t, right() - 12 - font.width(t), y + PAD, CryoTheme.EMERALD, false);
			}
		}
		// scrollbar
		int viewH = bottom - top;
		if (contentH > viewH) {
			int barH = Math.max(12, viewH * viewH / contentH);
			int barY = top + (int) ((viewH - barH) * (scroll / (contentH - viewH)));
			CryoTheme.rounded(c, right() - 3, barY, 3, barH, CryoTheme.alpha(CryoTheme.ICE, 0x90));
		}
		c.disableScissor();
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		return mouseClicked(new MouseButtonEvent(mouseX, mouseY, button), false);
	}

	private boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		if (super.mouseClicked(click.x(), click.y(), click.button())) return true;
		pressY = click.y();
		moved = false;
		return true;
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double offsetX, double offsetY) {
		return mouseDragged(new MouseButtonEvent(mouseX, mouseY, button), offsetX, offsetY);
	}

	private boolean mouseDragged(MouseButtonEvent click, double offsetX, double offsetY) {
		if (Math.abs(click.y() - pressY) > 4) moved = true;
		scrollBy(-offsetY);
		return true;
	}

	@Override
	public boolean mouseReleased(double mouseX, double mouseY, int button) {
		return mouseReleased(new MouseButtonEvent(mouseX, mouseY, button));
	}

	private boolean mouseReleased(MouseButtonEvent click) {
		if (!moved && click.y() >= top() && click.y() < bottom()) {
			int i = entryAt(click.y());
			if (i >= 0 && minecraft != null) {
				minecraft.keyboardHandler.setClipboard(entries.get(i).plain());
				copied = i;
				copiedAt = System.currentTimeMillis();
			}
		}
		return super.mouseReleased(click.x(), click.y(), click.button());
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		scrollBy(-verticalAmount * LINE * 3);
		return true;
	}

	private void scrollBy(double d) {
		scroll = Math.max(0, Math.min(Math.max(0, contentH - (bottom() - top())), scroll + d));
	}
}
