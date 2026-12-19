package dev.nitrogenium.util.chat;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;

/** Chat history list: tap a message to copy it to the clipboard. Newest at the bottom. */
public final class ChatCopyScreen extends Screen {
	private static final int LINE = 10;
	private final Screen parent;
	private final List<ChatCopy.Entry> entries = ChatCopy.snapshot();
	/** Each entry wrapped to the list width, and the y of its first line; built in init. */
	private final List<List<OrderedText>> wrapped = new ArrayList<>();
	private final List<Integer> tops = new ArrayList<>();
	private int contentH;
	private double scroll;
	private int copied = -1;
	private long copiedAt;
	private double pressY;
	private boolean moved;

	public ChatCopyScreen(Screen parent) {
		super(Text.translatable("nitrogenium.chat.copy_title"));
		this.parent = parent;
	}

	private int left() {
		return 10;
	}

	private int top() {
		return 32;
	}

	private int bottom() {
		return height - 32;
	}

	@Override
	protected void init() {
		wrapped.clear();
		tops.clear();
		int w = width - 20 - 8;
		int y = 0;
		for (ChatCopy.Entry e : entries) {
			Text line = Text.literal("[" + e.time() + "] ").formatted(net.minecraft.util.Formatting.GRAY).append(e.text());
			List<OrderedText> lines = textRenderer.wrapLines(line, w);
			wrapped.add(lines);
			tops.add(y);
			y += lines.size() * LINE + 4;
		}
		contentH = y;
		scroll = Math.max(0, contentH - (bottom() - top())); // start at the newest
		addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"), b -> close())
				.dimensions(width / 2 - 75, height - 26, 150, 20).build());
	}

	@Override
	public void close() {
		if (client != null) client.setScreen(parent);
	}

	private int entryAt(double y) {
		double cy = y - top() + scroll;
		for (int i = 0; i < tops.size(); i++) {
			int t = tops.get(i), h = wrapped.get(i).size() * LINE;
			if (cy >= t - 2 && cy < t + h + 2) return i;
		}
		return -1;
	}

	@Override
	public void render(DrawContext c, int mouseX, int mouseY, float delta) {
		super.render(c, mouseX, mouseY, delta);
		c.drawCenteredTextWithShadow(textRenderer, title, width / 2, 6, 0xFFFFFFFF);
		int top = top(), bottom = bottom();
		c.fill(left() - 4, top - 4, width - 6, bottom + 4, 0x90000000);
		if (entries.isEmpty()) {
			c.drawCenteredTextWithShadow(textRenderer, Text.translatable("nitrogenium.chat.copy_empty"), width / 2, top + 10, 0xFFB0BEC5);
			return;
		}
		c.enableScissor(left() - 4, top - 2, width - 6, bottom + 2);
		int hover = mouseY >= top && mouseY < bottom ? entryAt(mouseY) : -1;
		for (int i = 0; i < wrapped.size(); i++) {
			int y = top + tops.get(i) - (int) scroll;
			int h = wrapped.get(i).size() * LINE;
			if (y + h < top || y > bottom) continue;
			boolean recent = i == copied && System.currentTimeMillis() - copiedAt < 1500;
			if (recent) c.fill(left() - 2, y - 2, width - 8, y + h + 1, 0x6034D399);
			else if (i == hover) c.fill(left() - 2, y - 2, width - 8, y + h + 1, 0x30FFFFFF);
			for (OrderedText line : wrapped.get(i)) {
				c.drawText(textRenderer, line, left(), y, 0xFFFFFFFF, true);
				y += LINE;
			}
		}
		c.disableScissor();
		c.drawCenteredTextWithShadow(textRenderer, Text.translatable("nitrogenium.chat.copy_hint"), width / 2, 18, 0xFF94A3B8);
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		if (super.mouseClicked(click, doubled)) return true;
		pressY = click.y();
		moved = false;
		return true;
	}

	@Override
	public boolean mouseDragged(Click click, double offsetX, double offsetY) {
		if (Math.abs(click.y() - pressY) > 4) moved = true;
		scrollBy(-offsetY);
		return true;
	}

	@Override
	public boolean mouseReleased(Click click) {
		if (!moved && click.y() >= top() && click.y() < bottom()) {
			int i = entryAt(click.y());
			if (i >= 0 && client != null) {
				client.keyboard.setClipboard(entries.get(i).plain());
				copied = i;
				copiedAt = System.currentTimeMillis();
			}
		}
		return super.mouseReleased(click);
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
