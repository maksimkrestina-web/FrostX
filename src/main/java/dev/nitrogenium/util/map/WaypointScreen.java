package dev.nitrogenium.util.map;

import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoScreen;
import dev.nitrogenium.gui.cryo.CryoTheme;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.List;
import java.util.Locale;

/** Waypoint list in the menu style: add one here, tap a card to select it, then show/hide, rename or delete. */
public final class WaypointScreen extends CryoScreen {
	private static final int ROW = 22;
	private TextFieldWidget name;
	private CryoButton toggle, rename, delete;
	private int selected = -1;
	private double scroll;

	public WaypointScreen(Screen parent) {
		super(Text.translatable("nitrogenium.waypoint.title"), parent);
	}

	private int left() {
		return Math.max(8, (width - 360) / 2);
	}

	private int w() {
		return width - 2 * left();
	}

	private int listTop() {
		return HEADER + 36;
	}

	private int listBottom() {
		return height - 34;
	}

	@Override
	protected void init() {
		int x = left(), w = w();
		name = field(x, HEADER + 8, w - 114, 20, Text.translatable("nitrogenium.waypoint.name"));
		name.setMaxLength(32);
		name.setText(Waypoints.nextName());
		addDrawableChild(name);
		addDrawableChild(new CryoButton(x + w - 110, HEADER + 8, 110, 20, Text.translatable("nitrogenium.waypoint.add_here"), b -> {
			String n = name.getText().isBlank() ? Waypoints.nextName() : name.getText().trim();
			Waypoints.addHere(client, n);
			selected = Waypoints.all().size() - 1;
			name.setText(Waypoints.nextName());
			updateButtons();
		}).primary());
		int bw = (w - 6) / 4;
		int by = height - 28;
		toggle = addDrawableChild(new CryoButton(x, by, bw, 20, Text.translatable("nitrogenium.waypoint.hide"), b -> {
			Waypoints.Waypoint wp = sel();
			if (wp != null) {
				wp.visible = !wp.visible;
				Waypoints.save();
			}
			updateButtons();
		}));
		rename = addDrawableChild(new CryoButton(x + bw + 2, by, bw, 20, Text.translatable("nitrogenium.waypoint.rename"), b -> {
			Waypoints.Waypoint wp = sel();
			if (wp != null && !name.getText().isBlank()) {
				wp.name = name.getText().trim();
				Waypoints.save();
			}
		}));
		delete = addDrawableChild(new CryoButton(x + 2 * (bw + 2), by, bw, 20, Text.translatable("nitrogenium.waypoint.delete"), b -> {
			if (sel() != null) {
				Waypoints.all().remove(selected);
				Waypoints.save();
				selected = -1;
			}
			updateButtons();
		}).danger());
		addDrawableChild(new CryoButton(x + 3 * (bw + 2), by, w - 3 * (bw + 2), 20, Text.translatable("gui.done"), b -> close()).primary());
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
	protected void drawContent(DrawContext c, int mouseX, int mouseY, float delta) {
		fieldFrame(c, name);
		int x = left(), w = w();
		int top = listTop(), bottom = listBottom();
		List<Waypoints.Waypoint> all = Waypoints.all();
		if (all.isEmpty()) {
			panel(c, x, top, w, 30);
			c.drawCenteredTextWithShadow(textRenderer, Text.translatable("nitrogenium.waypoint.empty"), width / 2, top + 11, CryoTheme.TEXT_DIM);
			return;
		}
		var player = client.player;
		String dim = Waypoints.dimension(client);
		c.enableScissor(x, top, x + w, bottom);
		for (int i = 0; i < all.size(); i++) {
			int y = top + i * ROW - (int) scroll;
			if (y + ROW < top || y > bottom) continue;
			Waypoints.Waypoint wp = all.get(i);
			boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + ROW - 2 && mouseY >= top && mouseY < bottom;
			int border = i == selected ? CryoTheme.BORDER_HI : hover ? CryoTheme.alpha(CryoTheme.BORDER_HI, 0x90) : CryoTheme.BORDER;
			CryoTheme.glass(c, x, y, w, ROW - 2, i == selected ? CryoTheme.alpha(CryoTheme.CYAN, 0x38) : CryoTheme.PANEL, border);
			int dot = wp.visible ? wp.color : CryoTheme.SLATE;
			CryoTheme.rounded(c, x + 5, y + 6, 8, 8, 0xC0000000);
			CryoTheme.rounded(c, x + 6, y + 7, 6, 6, dot);
			c.drawText(textRenderer, wp.name, x + 18, y + 6, wp.visible ? CryoTheme.TEXT : CryoTheme.TEXT_MUTED, false);
			String dist;
			if (player != null && wp.dimension.equals(dim)) {
				double d = Math.sqrt(player.squaredDistanceTo(wp.x + 0.5, wp.y, wp.z + 0.5));
				dist = d < 1000 ? String.format(Locale.ROOT, "%.0f m", d) : String.format(Locale.ROOT, "%.1f km", d / 1000);
			} else {
				dist = wp.dimension.substring(wp.dimension.indexOf(':') + 1);
			}
			int dw = textRenderer.getWidth(dist);
			c.drawText(textRenderer, dist, x + w - 6 - dw, y + 6, CryoTheme.ICE, false);
			String coords = wp.x + "  " + wp.y + "  " + wp.z;
			c.drawText(textRenderer, coords, x + w - 16 - dw - textRenderer.getWidth(coords), y + 6, CryoTheme.TEXT_DIM, false);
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
		scroll = Math.max(0, Math.min(max, scroll - verticalAmount * ROW));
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
