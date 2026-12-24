package dev.nitrogenium.util.map;

import dev.nitrogenium.compat.Gfx;
import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoScreen;
import dev.nitrogenium.gui.cryo.CryoTheme;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import dev.nitrogenium.compat.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Waypoint list in the menu style. Top row: name and "add here". Second row: search by name and a
 * switch between this dimension and all of them. Tap a card to select it, then show/hide, rename
 * or delete (delete asks once more: the button turns into a confirmation for three seconds).
 */
public final class WaypointScreen extends CryoScreen {
	private static final int ROW = 22;
	private static final long CONFIRM_MS = 3000;
	private static boolean allDimensions;

	private EditBox name, search;
	private CryoButton toggle, rename, delete, dimensions;
	private Waypoints.Waypoint selected;
	private List<Waypoints.Waypoint> view = List.of();
	private String lastQuery = "";
	private int lastSize = -1;
	private double scroll;
	private long confirmUntil;

	public WaypointScreen(Screen parent) {
		super(Component.translatable("nitrogenium.waypoint.title"), parent);
	}

	private int left() {
		return Math.max(8, (width - 360) / 2);
	}

	private int w() {
		return width - 2 * left();
	}

	private int listTop() {
		return HEADER + 58;
	}

	private int listBottom() {
		return height - 34;
	}

	@Override
	protected void init() {
		int x = left(), w = w();
		name = field(x, HEADER + 8, w - 114, 20, Component.translatable("nitrogenium.waypoint.name"));
		name.setMaxLength(32);
		name.setValue(selected != null ? selected.name : Waypoints.nextName());
		addRenderableWidget(name);
		addRenderableWidget(new CryoButton(x + w - 110, HEADER + 8, 110, 20, Component.translatable("nitrogenium.waypoint.add_here"), b -> {
			String n = name.getValue().isBlank() ? Waypoints.nextName() : name.getValue().trim();
			selected = Waypoints.addHere(minecraft, n);
			name.setValue(Waypoints.nextName());
			refresh(true);
		}).primary());
		search = field(x, HEADER + 32, w - 114, 20, Component.translatable("nitrogenium.waypoint.search"));
		search.setMaxLength(32);
		search.setHint(Component.translatable("nitrogenium.waypoint.search").withStyle(net.minecraft.ChatFormatting.DARK_GRAY));
		search.setValue(lastQuery);
		addRenderableWidget(search);
		dimensions = addRenderableWidget(new CryoButton(x + w - 110, HEADER + 32, 110, 20, dimensionsLabel(), b -> {
			allDimensions = !allDimensions;
			b.setMessage(dimensionsLabel());
			refresh(true);
		}));
		int bw = (w - 6) / 4;
		int by = height - 28;
		toggle = addRenderableWidget(new CryoButton(x, by, bw, 20, Component.translatable("nitrogenium.waypoint.hide"), b -> {
			if (selected != null) {
				selected.visible = !selected.visible;
				Waypoints.save();
			}
			updateButtons();
		}));
		rename = addRenderableWidget(new CryoButton(x + bw + 2, by, bw, 20, Component.translatable("nitrogenium.waypoint.rename"), b -> {
			if (selected != null && !name.getValue().isBlank()) {
				selected.name = name.getValue().trim();
				Waypoints.save();
				refresh(true);
			}
		}));
		delete = addRenderableWidget(new CryoButton(x + 2 * (bw + 2), by, bw, 20, Component.translatable("nitrogenium.waypoint.delete"), b -> {
			if (selected == null) return;
			long now = System.currentTimeMillis();
			if (now > confirmUntil) {
				confirmUntil = now + CONFIRM_MS;
				updateButtons();
				return;
			}
			Waypoints.all().remove(selected);
			Waypoints.save();
			selected = null;
			confirmUntil = 0;
			name.setValue(Waypoints.nextName());
			refresh(true);
		}).danger());
		addRenderableWidget(new CryoButton(x + 3 * (bw + 2), by, w - 3 * (bw + 2), 20, Component.translatable("gui.done"), b -> onClose()).primary());
		refresh(true);
	}

	private static Component dimensionsLabel() {
		return Component.translatable(allDimensions ? "nitrogenium.waypoint.all_dimensions" : "nitrogenium.waypoint.this_dimension");
	}

	/** Rebuilds the filtered list when the query, the list or the filter changed. */
	private void refresh(boolean force) {
		String q = search == null ? "" : search.getValue();
		int size = Waypoints.all().size();
		if (!force && q.equals(lastQuery) && size == lastSize) return;
		lastQuery = q;
		lastSize = size;
		view = Waypoints.filter(q, Waypoints.dimension(minecraft), allDimensions);
		if (selected != null && !Waypoints.all().contains(selected)) selected = null;
		int max = Math.max(0, view.size() * ROW - (listBottom() - listTop()));
		scroll = Math.max(0, Math.min(max, scroll));
		updateButtons();
	}

	private void updateButtons() {
		boolean has = selected != null;
		toggle.active = rename.active = delete.active = has;
		toggle.setMessage(Component.translatable(has && !selected.visible ? "nitrogenium.waypoint.show" : "nitrogenium.waypoint.hide"));
		boolean confirming = has && System.currentTimeMillis() <= confirmUntil;
		delete.setMessage(Component.translatable(confirming ? "nitrogenium.waypoint.delete_confirm" : "nitrogenium.waypoint.delete"));
	}

	@Override
	public void tick() {
		super.tick();
		refresh(false);
		if (confirmUntil != 0 && System.currentTimeMillis() > confirmUntil) {
			confirmUntil = 0;
			updateButtons();
		}
	}

	@Override
	protected void drawContent(GuiGraphics c, int mouseX, int mouseY, float delta) {
		fieldFrame(c, name);
		fieldFrame(c, search);
		int x = left(), w = w();
		int top = listTop(), bottom = listBottom();
		if (view.isEmpty()) {
			panel(c, x, top, w, 30);
			Component empty = Component.translatable(Waypoints.all().isEmpty() ? "nitrogenium.waypoint.empty" : "nitrogenium.waypoint.none_found");
			Gfx.centered(c, font, empty, width / 2, top + 11, CryoTheme.TEXT_DIM);
			return;
		}
		var player = minecraft.player;
		String dim = Waypoints.dimension(minecraft);
		c.enableScissor(x, top, x + w, bottom);
		for (int i = 0; i < view.size(); i++) {
			int y = top + i * ROW - (int) scroll;
			if (y + ROW < top || y > bottom) continue;
			Waypoints.Waypoint wp = view.get(i);
			boolean sel = wp == selected;
			boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + ROW - 2 && mouseY >= top && mouseY < bottom;
			int border = sel ? CryoTheme.BORDER_HI : hover ? CryoTheme.alpha(CryoTheme.BORDER_HI, 0x90) : CryoTheme.BORDER;
			CryoTheme.glass(c, x, y, w, ROW - 2, sel ? CryoTheme.alpha(CryoTheme.CYAN, 0x38) : CryoTheme.PANEL, border);
			int dot = wp.visible ? wp.color : CryoTheme.SLATE;
			CryoTheme.rounded(c, x + 5, y + 6, 8, 8, 0xC0000000);
			CryoTheme.rounded(c, x + 6, y + 7, 6, 6, dot);
			String dist;
			if (player != null && wp.dimension.equals(dim)) {
				double d = Math.sqrt(player.distanceToSqr(wp.x + 0.5, wp.y, wp.z + 0.5));
				dist = d < 1000 ? String.format(Locale.ROOT, "%.0f m", d) : String.format(Locale.ROOT, "%.1f km", d / 1000);
			} else {
				dist = wp.dimension.substring(wp.dimension.indexOf(':') + 1);
			}
			int dw = font.width(dist);
			Gfx.text(c, font, dist, x + w - 6 - dw, y + 6, CryoTheme.ICE, false);
			String coords = wp.x + "  " + wp.y + "  " + wp.z;
			int cw = font.width(coords);
			int nameMax = w - 18 - 16 - dw - cw - 8;
			if (nameMax < 40) {
				// narrow: the coordinates make room for the name
				nameMax = w - 18 - 16 - dw;
				cw = 0;
			} else {
				Gfx.text(c, font, coords, x + w - 16 - dw - cw, y + 6, CryoTheme.TEXT_DIM, false);
			}
			Gfx.text(c, font, CryoTheme.fit(font, wp.name, nameMax), x + 18, y + 6,
					wp.visible ? CryoTheme.TEXT : CryoTheme.TEXT_MUTED, false);
		}
		c.disableScissor();
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		return mouseClicked(new MouseButtonEvent(mouseX, mouseY, button), false);
	}

	private boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		if (super.mouseClicked(click.x(), click.y(), click.button())) return true;
		if (click.y() >= listTop() && click.y() < listBottom()) {
			int i = (int) ((click.y() - listTop() + scroll) / ROW);
			if (i >= 0 && i < view.size()) {
				selected = view.get(i);
				confirmUntil = 0;
				name.setValue(selected.name);
				updateButtons();
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		int max = Math.max(0, view.size() * ROW - (listBottom() - listTop()));
		scroll = Math.max(0, Math.min(max, scroll - verticalAmount * ROW));
		return true;
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double offsetX, double offsetY) {
		return mouseDragged(new MouseButtonEvent(mouseX, mouseY, button), offsetX, offsetY);
	}

	private boolean mouseDragged(MouseButtonEvent click, double offsetX, double offsetY) {
		if (super.mouseDragged(click.x(), click.y(), click.button(), offsetX, offsetY)) return true;
		int max = Math.max(0, view.size() * ROW - (listBottom() - listTop()));
		scroll = Math.max(0, Math.min(max, scroll - offsetY));
		return true;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
