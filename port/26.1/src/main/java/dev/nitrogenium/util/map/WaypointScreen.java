package dev.nitrogenium.util.map;

import dev.nitrogenium.gui.cryo.CryoButton;
import dev.nitrogenium.gui.cryo.CryoScreen;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.Glyph;
import dev.nitrogenium.util.Ui;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.Comparator;
import java.util.List;

/**
 * All marks, the nearest first. Every line has its signs at the right: go there, show or hide, copy the place, delete (which asks
 * once). A touch on the line itself chooses it; below, its name and colour can then be changed.
 */
public final class WaypointScreen extends CryoScreen {
	private static final int ROW = 22, SIGN = 20, FOOT = 34;
	private static final Glyph[] SIGNS = {Glyph.FLAG, Glyph.EYE, Glyph.COPY, Glyph.TRASH};
	private static final String[] WHAT = {"aim", "see", "copy", "remove"};
	private static boolean everywhere;

	private List<Waypoints.Waypoint> shown = List.of();
	private Waypoints.Waypoint chosen, asked;
	private long askedAt, copiedAt;
	private EditBox search, name;
	private CryoButton where;
	private String words = "";
	private double scroll, wanted, pressed;
	private boolean moved = true;
	private int many = -1;
	private final long[] clock = new long[1];

	public WaypointScreen(Screen parent) {
		super(Component.translatable("nitrogenium.waypoint.title"), parent);
	}

	private int left() {
		return Math.max(8, (width - 400) / 2);
	}

	private int right() {
		return width - left();
	}

	private int top() {
		return HEADER + 32;
	}

	private int bottom() {
		return height - FOOT;
	}

	@Override
	protected void init() {
		int bw = Math.min(104, (right() - left()) / 4);
		search = field(left(), HEADER + 6, right() - left() - 2 * (bw + 4), 20, Component.translatable("nitrogenium.waypoint.search"));
		search.setMaxLength(32);
		search.setHint(Component.translatable("nitrogenium.waypoint.search").withStyle(ChatFormatting.DARK_GRAY));
		search.setValue(words);
		search.setResponder(s -> {
			words = s;
			list();
		});
		addRenderableWidget(search);
		where = addRenderableWidget(new CryoButton(right() - 2 * bw - 4, HEADER + 6, bw, 20, whereText(), b -> {
			everywhere = !everywhere;
			b.setMessage(whereText());
			list();
		}));
		CryoButton add = addRenderableWidget(new CryoButton(right() - bw, HEADER + 6, bw, 20, Component.translatable("nitrogenium.waypoint.add_here"), b -> {
			choose(Waypoints.addHere(minecraft, Waypoints.nextName()));
			list();
			setFocused(name);
		}).primary());
		add.active = minecraft.player != null;
		name = field(left(), height - 27, Math.max(80, right() - left() - 92 - Waypoints.COLORS.length * 16), 20, Component.translatable("nitrogenium.waypoint.name"));
		name.setMaxLength(32);
		name.setResponder(s -> {
			if (chosen == null || s.isBlank() || s.strip().equals(chosen.name)) return;
			chosen.name = s.strip();
			Waypoints.save();
		});
		addRenderableWidget(name);
		addRenderableWidget(new CryoButton(right() - 80, height - 27, 80, 20, Component.translatable("gui.done"), b -> onClose()).primary());
		choose(chosen);
		list();
	}

	private static Component whereText() {
		return Component.translatable(everywhere ? "nitrogenium.waypoint.all_dimensions" : "nitrogenium.waypoint.this_dimension");
	}

	private double far(Waypoints.Waypoint p) {
		return minecraft.player == null || !p.dimension.equals(Waypoints.dimension(minecraft)) ? Double.MAX_VALUE : Math.sqrt(minecraft.player.distanceToSqr(p.x + 0.5, p.y, p.z + 0.5));
	}

	private void list() {
		shown = Waypoints.filter(words, Waypoints.dimension(minecraft), everywhere || minecraft.level == null);
		shown.sort(Comparator.comparing((Waypoints.Waypoint p) -> !p.target).thenComparingDouble(this::far));
		many = Waypoints.all().size();
		if (chosen != null && !Waypoints.all().contains(chosen)) choose(null);
		wanted = Math.max(0, Math.min(most(), wanted));
	}

	private void choose(Waypoints.Waypoint p) {
		chosen = p;
		name.visible = p != null;
		name.setValue(p == null ? "" : p.name);
	}

	private int most() {
		return Math.max(0, shown.size() * ROW - (bottom() - top()));
	}

	@Override
	public void tick() {
		super.tick();
		if (many != Waypoints.all().size()) list();
	}

	private int colorsX() {
		return right() - 88 - Waypoints.COLORS.length * 16;
	}

	@Override
	protected void drawContent(GuiGraphicsExtractor c, int mouseX, int mouseY, float delta) {
		scroll = CryoTheme.approach((float) scroll, (float) wanted, 22f, CryoTheme.frameDelta(clock));
		fieldFrame(c, search);
		if (chosen != null) {
			fieldFrame(c, name);
			for (int i = 0; i < Waypoints.COLORS.length; i++) {
				int x = colorsX() + i * 16, y = height - 24;
				boolean is = chosen.color == Waypoints.COLORS[i], over = mouseX >= x && mouseX < x + 14 && mouseY >= y && mouseY < y + 14;
				CryoTheme.rounded(c, x + 1, y + 1, 12, 12, Waypoints.COLORS[i]);
				if (is || over) CryoTheme.outline(c, x - 1, y - 1, 16, 16, is ? 0xFFFFFFFF : CryoTheme.BORDER_HI);
			}
		} else Ui.text(c, font, CryoTheme.fit(font, Component.translatable("nitrogenium.waypoint.hint").getString(), right() - left() - 92), left() + 2, height - 21, CryoTheme.TEXT_MUTED, false);
		int l = left(), r = right(), top = top(), bottom = bottom();
		if (shown.isEmpty()) {
			panel(c, l, top, r - l, 30);
			Ui.centered(c, font, Component.translatable(Waypoints.all().isEmpty() ? "nitrogenium.waypoint.empty" : "nitrogenium.waypoint.none_found"), width / 2, top + 11, CryoTheme.TEXT_DIM);
			return;
		}
		if (asked != null && System.currentTimeMillis() - askedAt > 3000) asked = null;
		Component tip = null;
		c.enableScissor(l, top, r, bottom);
		for (int i = 0; i < shown.size(); i++) {
			int y = top + i * ROW - (int) Math.round(scroll);
			if (y + ROW < top || y > bottom) continue;
			Waypoints.Waypoint p = shown.get(i);
			boolean over = mouseX >= l && mouseX < r && mouseY >= y && mouseY < y + ROW - 2 && mouseY >= top && mouseY < bottom;
			CryoTheme.glass(c, l, y, r - l, ROW - 2, p == chosen ? CryoTheme.PANEL_HOVER : over ? CryoTheme.PANEL_RAISED : CryoTheme.PANEL, p == chosen ? CryoTheme.BORDER_HI : CryoTheme.BORDER);
			c.fill(l, y + 2, l + 2, y + ROW - 4, p.visible ? p.color : CryoTheme.SLATE);
			(p.death ? Glyph.SKULL : p.target ? Glyph.FLAG : Glyph.MARK).draw(c, l + 7, y + 6, p.visible ? p.color : CryoTheme.TEXT_DISABLED);
			int x = r - 2 - SIGNS.length * SIGN;
			for (int k = 0; k < SIGNS.length; k++) {
				boolean here = over && mouseX >= x + k * SIGN && mouseX < x + (k + 1) * SIGN, on = k == 0 && p.target, sure = k == 3 && asked == p;
				if (here) tip = Component.translatable(sure ? "nitrogenium.waypoint.delete_confirm" : k == 2 && System.currentTimeMillis() - copiedAt < 1500 ? "nitrogenium.chat.copied" : "nitrogenium.waypoint." + WHAT[k]);
				if (sure) CryoTheme.rounded(c, x + k * SIGN + 1, y + 2, SIGN - 2, ROW - 6, CryoTheme.alpha(CryoTheme.ROSE, 0x60));
				SIGNS[k].draw(c, x + k * SIGN + 6, y + 6, sure ? 0xFFFFFFFF : on ? p.color : here ? k == 3 ? CryoTheme.ROSE : 0xFFFFFFFF : k == 1 && !p.visible ? CryoTheme.TEXT_DISABLED : CryoTheme.TEXT_DIM);
			}
			double far = far(p);
			String dist = far == Double.MAX_VALUE ? dimension(p) : WaypointMarkers.distance(far), at = p.x + " " + p.y + " " + p.z;
			int dw = font.width(dist), aw = font.width(at), room = x - l - 22 - dw - 10;
			Ui.text(c, font, dist, x - dw - 6, y + 6, CryoTheme.ICE, false);
			if (room - aw > 70) {
				Ui.text(c, font, at, x - dw - 16 - aw, y + 6, CryoTheme.TEXT_MUTED, false);
				room -= aw + 10;
			}
			Ui.text(c, font, CryoTheme.fit(font, p.name, room), l + 21, y + 6, p.visible ? CryoTheme.TEXT : CryoTheme.TEXT_MUTED, false);
		}
		c.disableScissor();
		int view = bottom - top;
		if (most() > 0) {
			int h = Math.max(14, view * view / (shown.size() * ROW)), y = top + (int) ((view - h) * (scroll / most()));
			CryoTheme.rounded(c, r + 2, y, 3, h, CryoTheme.alpha(CryoTheme.ICE, 0x90));
		}
		if (tip != null) CryoTheme.tooltip(c, font, List.of(tip.getVisualOrderText()), mouseX, mouseY, width, height, 1f);
	}

	private static String dimension(Waypoints.Waypoint p) {
		String id = p.dimension.substring(p.dimension.indexOf(':') + 1);
		return Component.translatableWithFallback("nitrogenium.dimension." + id.replace('/', '.'), id).getString();
	}

	private void touch(double x, double y) {
		int i = (int) Math.floor((y - top() + scroll) / ROW);
		if (x < left() || x >= right() || i < 0 || i >= shown.size()) return;
		Waypoints.Waypoint p = shown.get(i);
		int k = (int) Math.floor((x - (right() - 2 - SIGNS.length * SIGN)) / SIGN);
		if (k != 3) asked = null;
		switch (k) {
			case 0 -> {
				Waypoints.aim(p);
				list();
			}
			case 1 -> {
				p.visible = !p.visible;
				if (!p.visible) p.target = false;
				Waypoints.save();
			}
			case 2 -> {
				minecraft.keyboardHandler.setClipboard(p.name + ": " + p.x + " " + p.y + " " + p.z);
				copiedAt = System.currentTimeMillis();
			}
			case 3 -> {
				if (asked == p) {
					asked = null;
					Waypoints.remove(p);
					list();
				} else {
					asked = p;
					askedAt = System.currentTimeMillis();
				}
			}
			default -> choose(p == chosen ? null : p);
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		if (super.mouseClicked(click, doubled)) return true;
		if (chosen != null && click.y() >= height - 26 && click.x() >= colorsX() - 1) {
			int i = (int) ((click.x() - colorsX()) / 16);
			if (i >= 0 && i < Waypoints.COLORS.length) {
				chosen.color = Waypoints.COLORS[i];
				Waypoints.save();
				return true;
			}
		}
		pressed = click.y();
		moved = click.y() < top() || click.y() >= bottom();
		return !moved;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
		if (Math.abs(click.y() - pressed) > 4) moved = true;
		wanted = scroll = Math.max(0, Math.min(most(), wanted - dy));
		return true;
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent click) {
		if (!moved) touch(click.x(), click.y());
		moved = true;
		return super.mouseReleased(click);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double sideways, double lines) {
		wanted = Math.max(0, Math.min(most(), wanted - lines * ROW * 2));
		return true;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
