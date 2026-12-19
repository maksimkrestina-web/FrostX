package dev.nitrogenium.util.map;

import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.List;
import java.util.Locale;

/**
 * Waypoint list: add one here (with the typed name), tap a row to select it, then show/hide,
 * rename or delete it. Works with touch: every action is a full-size button.
 */
public final class WaypointScreen extends Screen {
	private static final int ROW = 14;
	private final Screen parent;
	private TextFieldWidget name;
	private ButtonWidget toggle, rename, delete;
	private int selected = -1;
	private double scroll;

	public WaypointScreen(Screen parent) {
		super(Text.translatable("nitrogenium.waypoint.title"));
		this.parent = parent;
	}

	private int listTop() {
		return 60;
	}

	private int listBottom() {
		return height - 34;
	}

	@Override
	protected void init() {
		int w = Math.min(340, width - 20);
		int x = (width - w) / 2;
		name = new TextFieldWidget(textRenderer, x, 24, w - 110, 20, Text.translatable("nitrogenium.waypoint.name"));
		name.setMaxLength(32);
		name.setText(Waypoints.nextName());
		addDrawableChild(name);
		addDrawableChild(ButtonWidget.builder(Text.translatable("nitrogenium.waypoint.add_here"), b -> {
			String n = name.getText().isBlank() ? Waypoints.nextName() : name.getText().trim();
			Waypoints.addHere(client, n);
			selected = Waypoints.all().size() - 1;
			name.setText(Waypoints.nextName());
			updateButtons();
		}).dimensions(x + w - 106, 24, 106, 20).build());
		int bw = (w - 8) / 4;
		int by = height - 28;
		toggle = addDrawableChild(ButtonWidget.builder(Text.translatable("nitrogenium.waypoint.hide"), b -> {
			Waypoints.Waypoint wp = sel();
			if (wp != null) {
				wp.visible = !wp.visible;
				Waypoints.save();
			}
			updateButtons();
		}).dimensions(x, by, bw, 20).build());
		rename = addDrawableChild(ButtonWidget.builder(Text.translatable("nitrogenium.waypoint.rename"), b -> {
			Waypoints.Waypoint wp = sel();
			if (wp != null && !name.getText().isBlank()) {
				wp.name = name.getText().trim();
				Waypoints.save();
			}
		}).dimensions(x + bw + 2, by, bw, 20).build());
		delete = addDrawableChild(ButtonWidget.builder(Text.translatable("nitrogenium.waypoint.delete"), b -> {
			if (sel() != null) {
				Waypoints.all().remove(selected);
				Waypoints.save();
				selected = -1;
			}
			updateButtons();
		}).dimensions(x + 2 * (bw + 2), by, bw, 20).build());
		addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"), b -> close())
				.dimensions(x + 3 * (bw + 2), by, w - 3 * (bw + 2), 20).build());
		updateButtons();
	}

	private Waypoints.Waypoint sel() {
		List<Waypoints.Waypoint> all = Waypoints.all();
		return selected >= 0 && selected < all.size() ? all.get(selected) : null;
	}

	private void updateButtons() {
		Waypoints.Waypoint wp = sel();
		toggle.active = rename.active = delete.active = wp != null;
		toggle.setMessage(Text.translatable(wp != null && !wp.visible ? "nitrogenium.waypoint.show" : "nitrogenium.waypoint.hide"));
	}

	@Override
	public void close() {
		if (client != null) client.setScreen(parent);
	}

	@Override
	public void render(DrawContext c, int mouseX, int mouseY, float delta) {
		super.render(c, mouseX, mouseY, delta);
		c.drawCenteredTextWithShadow(textRenderer, title, width / 2, 8, 0xFFFFFFFF);
		int w = Math.min(340, width - 20);
		int x = (width - w) / 2;
		int top = listTop(), bottom = listBottom();
		c.fill(x - 2, top - 2, x + w + 2, bottom + 2, 0x90000000);
		List<Waypoints.Waypoint> all = Waypoints.all();
		if (all.isEmpty()) {
			c.drawCenteredTextWithShadow(textRenderer, Text.translatable("nitrogenium.waypoint.empty"), width / 2, top + 8, 0xFFB0BEC5);
			return;
		}
		var player = client.player;
		String dim = Waypoints.dimension(client);
		c.enableScissor(x - 2, top - 2, x + w + 2, bottom + 2);
		for (int i = 0; i < all.size(); i++) {
			int y = top + i * ROW - (int) scroll;
			if (y + ROW < top || y > bottom) continue;
			Waypoints.Waypoint wp = all.get(i);
			if (i == selected) c.fill(x, y - 2, x + w, y + ROW - 3, 0x5034D399);
			c.fill(x + 2, y + 1, x + 8, y + 7, wp.visible ? wp.color : 0xFF555555);
			String coords = wp.x + " " + wp.y + " " + wp.z;
			String dist = "";
			if (player != null && wp.dimension.equals(dim)) {
				double d = Math.sqrt(player.squaredDistanceTo(wp.x + 0.5, wp.y, wp.z + 0.5));
				dist = String.format(Locale.ROOT, "%.0f m", d);
			} else {
				dist = wp.dimension.substring(wp.dimension.indexOf(':') + 1);
			}
			c.drawText(textRenderer, wp.name, x + 12, y, wp.visible ? 0xFFFFFFFF : 0xFF888888, true);
			int dw = textRenderer.getWidth(dist);
			c.drawText(textRenderer, dist, x + w - 4 - dw, y, 0xFF94A3B8, true);
			int cw = textRenderer.getWidth(coords);
			c.drawText(textRenderer, coords, x + w - 12 - dw - cw, y, 0xFFB0BEC5, true);
		}
		c.disableScissor();
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		if (super.mouseClicked(click, doubled)) return true;
		if (click.y() >= listTop() && click.y() < listBottom()) {
			int i = (int) ((click.y() - listTop() + scroll) / ROW);
			if (i >= 0 && i < Waypoints.all().size()) {
				selected = i;
				name.setText(Waypoints.all().get(i).name);
				updateButtons();
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		int max = Math.max(0, Waypoints.all().size() * ROW - (listBottom() - listTop()));
		scroll = Math.max(0, Math.min(max, scroll - verticalAmount * ROW * 2));
		return true;
	}

	@Override
	public boolean mouseDragged(Click click, double offsetX, double offsetY) {
		if (super.mouseDragged(click, offsetX, offsetY)) return true;
		int max = Math.max(0, Waypoints.all().size() * ROW - (listBottom() - listTop()));
		scroll = Math.max(0, Math.min(max, scroll - offsetY));
		return true;
	}

	@Override
	public boolean shouldPause() {
		return false;
	}
}
