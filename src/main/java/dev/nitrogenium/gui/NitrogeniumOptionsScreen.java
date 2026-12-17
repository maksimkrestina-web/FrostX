package dev.nitrogenium.gui;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.config.Preset;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.core.detect.EnvironmentInfo;
import dev.nitrogenium.governor.PerformanceGovernor;
import dev.nitrogenium.gui.OptionPages.Tab;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.cryo.Icons;
import dev.nitrogenium.gui.option.Impact;
import dev.nitrogenium.gui.option.OptionControl;
import dev.nitrogenium.mixin.client.MinecraftClientInvoker;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.Click;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.option.VideoOptionsScreen;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static dev.nitrogenium.gui.cryo.CryoTheme.*;

/**
 * Nitrogenium video settings in the "CryoGlass" style.
 * <p>
 * Everything is drawn by hand (no vanilla widgets): header with device badges and a live
 * frame-time sparkline, preset chips, tabs with a sliding underline, a kinetic-scrolling list of
 * option cards (toggle pills, glowing sliders, cycle chips, impact pills) and an inspector card.
 * Input is touch-first: toggles and cycles apply on release only if the finger did not scroll,
 * sliders apply when released so expensive options (render distance) reload once.
 */
public final class NitrogeniumOptionsScreen extends Screen {
	private static final int M = 8;           // outer margin
	private static final int HEADER_H = 24;
	private static final int ROW_H = 20;
	private static final int CARD_H = 30;
	private static final int CARD_GAP = 4;
	private static final int FOOTER_H = 26;
	private static Tab lastTab = Tab.GENERAL;

	private final Screen parent;
	private final NitrogeniumConfig configAtOpen;
	private final List<SimpleOption<?>> vanillaOptions;
	private final List<Object> vanillaAtOpen = new ArrayList<>();
	private int mipmapsApplied;
	private int anisotropyApplied;
	private Object filteringApplied;

	private Tab tab;
	private final List<Btn> buttons = new ArrayList<>();
	private final List<Card> cards = new ArrayList<>();
	private Card selected;
	private Card hovered;

	// layout
	private int bodyX, bodyY, bodyW, bodyH;
	private int insX, insY, insW, insH;
	private boolean sideInspector;
	private int columns, colW;
	private int tabsY, presetsY, footerY;
	private int sparkX, sparkY, sparkW, sparkH;
	private String version = "";
	private final List<Badge> badges = new ArrayList<>();

	// animation / input state
	private long lastNanos;
	private float time;
	private float dt;
	private float scroll, scrollTarget, scrollVelocity;
	private boolean listPressed, listMoved;
	private double pressY;
	private float pressScroll;
	private double lastDragY;
	private long lastDragNanos;
	private Card sliderDrag;
	private Card tapCard;
	private int tapDir;
	private float underlineX, underlineW;
	private boolean underlineInit;
	private Text status;
	private float statusAlpha;
	private long statusUntil;

	private final float[] spark = new float[160];
	private final float[] particleX = new float[30];
	private final float[] particleY = new float[30];
	private final float[] particleSpeed = new float[30];
	private final float[] particlePhase = new float[30];
	private boolean particlesInit;

	/** Opens the screen on a specific tab (used by Mod Menu style deep links and the game tests). */
	public static NitrogeniumOptionsScreen openOn(Screen parent, Tab tab) {
		lastTab = tab;
		return new NitrogeniumOptionsScreen(parent);
	}

	public NitrogeniumOptionsScreen(Screen parent) {
		super(Text.translatable("nitrogenium.options.title"));
		this.parent = parent;
		MinecraftClient mc = MinecraftClient.getInstance();
		PerformanceGovernor.get().restoreBaseline(mc);

		this.tab = lastTab;
		this.configAtOpen = NitrogeniumConfig.get().copy();
		GameOptions options = mc.options;
		this.vanillaOptions = OptionPages.allVanilla(options);
		for (SimpleOption<?> option : vanillaOptions) {
			vanillaAtOpen.add(option.getValue());
		}
		this.mipmapsApplied = options.getMipmapLevels().getValue();
		this.anisotropyApplied = options.getMaxAnisotropy().getValue();
		this.filteringApplied = options.getTextureFiltering().getValue();
	}

	// =============================================================================================
	// Layout
	// =============================================================================================

	@Override
	protected void init() {
		buttons.clear();
		version = FabricLoader.getInstance().getModContainer(Nitrogenium.MOD_ID)
				.map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("");
		buildBadges();

		sparkW = Math.min(130, Math.max(64, width / 5));
		sparkH = 18;
		sparkX = width - M - sparkW;
		sparkY = 3;

		presetsY = HEADER_H + 4;
		tabsY = presetsY + ROW_H + 4;
		footerY = height - FOOTER_H + 3;
		int bodyTop = tabsY + ROW_H + 6;
		int bodyBottom = footerY - 6;

		sideInspector = width >= 500;
		if (sideInspector) {
			insW = Math.max(160, Math.min(230, (int) (width * 0.32f)));
			insX = width - M - insW;
			insY = bodyTop;
			insH = bodyBottom - bodyTop;
			bodyX = M;
			bodyW = insX - 6 - M;
			bodyY = bodyTop;
			bodyH = insH;
		} else {
			// Narrow phones: no separate inspector; tapping a card's title expands it in place.
			insH = 0;
			insW = 0;
			bodyX = M;
			bodyW = width - 2 * M;
			bodyY = bodyTop;
			bodyH = Math.max(CARD_H, bodyBottom - bodyTop);
		}
		columns = bodyW >= 440 ? 2 : 1;
		colW = (bodyW - 6 - (columns - 1) * 6) / columns;

		initPresets();
		initTabs();
		initFooter();
		buildCards();
	}

	private record Badge(Icons icon, String text, int color) {
	}

	private void buildBadges() {
		badges.clear();
		EnvironmentInfo env = EnvironmentDetector.get();
		badges.add(new Badge(Icons.PHONE, env.launcher() == dev.nitrogenium.core.detect.Launcher.DESKTOP
				? Text.translatable("nitrogenium.launcher.desktop").getString() : env.launcher().displayName(), ICE));
		badges.add(new Badge(Icons.CHIP, env.gpuLabel(), VIOLET));
		badges.add(new Badge(Icons.LAYERS, env.backend().displayName(), CYAN));
		String ram = env.deviceRamMb() > 0
				? net.minecraft.client.resource.language.I18n.translate("nitrogenium.unit.mb", env.heapMaxMb() + "/" + env.deviceRamMb())
				: net.minecraft.client.resource.language.I18n.translate("nitrogenium.unit.mb", env.heapMaxMb());
		badges.add(new Badge(Icons.RAM, ram, AMBER));
	}

	private void initPresets() {
		Preset[] presets = Preset.values();
		int avail = width - 2 * M;
		int w = Math.min(130, (avail - (presets.length - 1) * 6) / presets.length);
		int total = presets.length * w + (presets.length - 1) * 6;
		int x = (width - total) / 2;
		Icons[] icons = {Icons.BATTERY, Icons.SCALE, Icons.BOLT, Icons.POTATO};
		for (int i = 0; i < presets.length; i++) {
			Preset preset = presets[i];
			Btn b = new Btn(x, presetsY, w, ROW_H, Text.translatable(preset.translationKey()), icons[i],
					() -> applyPreset(preset));
			b.activeSupplier = () -> preset.name().equals(NitrogeniumConfig.get().lastPreset);
			buttons.add(b);
			x += w + 6;
		}
	}

	private static final Icons[] TAB_ICONS = {Icons.SUN, Icons.LENS, Icons.LAYERS, Icons.PALETTE, Icons.MOUNTAIN, Icons.CHIP, Icons.EYE, Icons.GAUGE};

	private void initTabs() {
		Tab[] tabs = Tab.values();
		int[][] geo = tabGeometry();
		for (int i = 0; i < tabs.length; i++) {
			Tab t = tabs[i];
			Btn b = new Btn(geo[i][0], tabsY, geo[i][1], ROW_H, t.title(), TAB_ICONS[i], () -> switchTab(t));
			b.tab = t;
			b.flat = true;
			buttons.add(b);
			if (t == tab && !underlineInit) {
				underlineX = geo[i][0];
				underlineW = geo[i][1];
				underlineInit = true;
			}
		}
	}

	/** Re-flows the tab row after switching, so the active tab always shows its name. */
	private void relayoutTabs() {
		int[][] geo = tabGeometry();
		for (Btn b : buttons) {
			if (b.tab == null) continue;
			int i = b.tab.ordinal();
			b.x = geo[i][0];
			b.w = geo[i][1];
		}
	}

	/**
	 * Tab x/width. Everything with icon and name if it fits; else names only; else the active tab
	 * keeps icon and name and the others shrink to icons.
	 */
	private int[][] tabGeometry() {
		Tab[] tabs = Tab.values();
		int n = tabs.length;
		int avail = width - 2 * M;
		int gap = 4;
		int[] ws = new int[n];
		int sum = (n - 1) * gap;
		for (int i = 0; i < n; i++) {
			ws[i] = textRenderer.getWidth(tabs[i].title()) + 12 + 8;
			sum += ws[i];
		}
		if (sum <= avail) {
			int extra = Math.min((avail - sum) / n, 40);
			for (int i = 0; i < n; i++) ws[i] += extra;
			sum += extra * n;
		} else {
			sum = (n - 1) * gap;
			for (int i = 0; i < n; i++) {
				ws[i] = textRenderer.getWidth(tabs[i].title()) + 8;
				sum += ws[i];
			}
			if (sum > avail) {
				int active = tab.ordinal();
				int activeW = textRenderer.getWidth(tabs[active].title()) + 12 + 10;
				int rest = Math.max(16, (avail - activeW - (n - 1) * gap) / (n - 1));
				activeW = Math.max(activeW, avail - rest * (n - 1) - (n - 1) * gap);
				for (int i = 0; i < n; i++) ws[i] = i == active ? activeW : rest;
				sum = activeW + rest * (n - 1) + (n - 1) * gap;
			}
		}
		int[][] out = new int[n][2];
		int x = (width - sum) / 2;
		for (int i = 0; i < n; i++) {
			out[i][0] = x;
			out[i][1] = ws[i];
			x += ws[i] + gap;
		}
		return out;
	}

	private void initFooter() {
		int avail = width - 2 * M;
		int w = Math.min(96, (avail - 4 * 6) / 5);
		int total = 5 * w + 4 * 6;
		int x = (width - total) / 2;
		Btn apply = new Btn(x, footerY, w, ROW_H, Text.translatable("nitrogenium.button.apply"), Icons.CHECK, this::apply);
		apply.primary = true;
		buttons.add(apply);
		x += w + 6;
		buttons.add(new Btn(x, footerY, w, ROW_H, Text.translatable("nitrogenium.button.undo"), Icons.UNDO, this::undo));
		x += w + 6;
		buttons.add(new Btn(x, footerY, w, ROW_H, Text.translatable("nitrogenium.button.reset"), null, this::reset));
		x += w + 6;
		buttons.add(new Btn(x, footerY, w, ROW_H, Text.translatable(dev.nitrogenium.compat.Compat.SODIUM ? "nitrogenium.button.sodium" : "nitrogenium.button.vanilla"), Icons.CUBE, this::openVanilla));
		x += w + 6;
		buttons.add(new Btn(x, footerY, w, ROW_H, Text.translatable("gui.done"), null, this::close));
	}

	private void buildCards() {
		OptionControl keepSelected = selected != null ? selected.control : null;
		cards.clear();
		selected = null;
		List<OptionControl> controls = OptionPages.entries(tab);
		for (int i = 0; i < controls.size(); i++) {
			Card card = new Card(controls.get(i), i % columns, i / columns);
			cards.add(card);
			if (keepSelected != null && sameOption(keepSelected, card.control)) selected = card;
		}
		if (selected == null && !cards.isEmpty()) selected = cards.get(0);
		clampScroll();
	}

	private static boolean sameOption(OptionControl a, OptionControl b) {
		return a.label().getString().equals(b.label().getString());
	}

	/** Positions cards; in single-column (phone) mode expanded cards push the following ones down. */
	private void layoutCards() {
		int y = 0;
		for (Card card : cards) {
			if (columns == 1) {
				card.layoutY = y;
				y += card.height() + CARD_GAP;
			} else {
				card.layoutY = card.row * (CARD_H + CARD_GAP);
			}
		}
	}

	private int contentHeight() {
		if (cards.isEmpty()) return 0;
		Card last = cards.get(cards.size() - 1);
		if (columns == 1) return last.layoutY + last.height() + 6;
		int rows = (cards.size() + columns - 1) / columns;
		return rows * (CARD_H + CARD_GAP) - CARD_GAP + 6;
	}

	private float maxScroll() {
		return Math.max(0, contentHeight() - bodyH);
	}

	private void clampScroll() {
		scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget));
		scroll = Math.max(0, Math.min(maxScroll(), scroll));
	}

	// =============================================================================================
	// Actions
	// =============================================================================================

	private void switchTab(Tab t) {
		if (t == tab) return;
		tab = t;
		scroll = scrollTarget = 0;
		selected = null;
		relayoutTabs();
		buildCards();
	}

	private void applyPreset(Preset preset) {
		preset.apply(NitrogeniumConfig.get(), client.options);
		showStatus(Text.translatable("nitrogenium.status.preset", Text.translatable(preset.translationKey())));
		buildBadges();
	}

	private void apply() {
		persist();
		showStatus(Text.translatable("nitrogenium.status.saved"));
	}

	private void undo() {
		NitrogeniumConfig.set(configAtOpen.copy());
		for (int i = 0; i < vanillaOptions.size(); i++) {
			restore(vanillaOptions.get(i), vanillaAtOpen.get(i));
		}
		showStatus(Text.translatable("nitrogenium.status.undone"));
	}

	private void reset() {
		NitrogeniumConfig defaults = new NitrogeniumConfig();
		defaults.sanitize();
		NitrogeniumConfig.set(defaults);
		showStatus(Text.translatable("nitrogenium.status.reset"));
	}

	private void openVanilla() {
		ScreenRedirect.bypassNext();
		client.setScreen(new VideoOptionsScreen(this, client, client.options));
	}

	@SuppressWarnings("unchecked")
	private static <T> void restore(SimpleOption<T> option, Object value) {
		if (!Objects.equals(option.getValue(), value)) {
			option.setValue((T) value);
		}
	}

	private void showStatus(Text text) {
		status = text;
		statusUntil = System.currentTimeMillis() + 2200L;
	}

	/** Writes options.txt and nitrogenium.json, and reloads textures if mipmap/filtering changed. */
	private void persist() {
		GameOptions options = client.options;
		options.write();
		NitrogeniumConfig.save();

		int mipmaps = options.getMipmapLevels().getValue();
		int anisotropy = options.getMaxAnisotropy().getValue();
		Object filtering = options.getTextureFiltering().getValue();
		if (mipmaps != mipmapsApplied || anisotropy != anisotropyApplied || !Objects.equals(filtering, filteringApplied)) {
			MinecraftClientInvoker invoker = (MinecraftClientInvoker) client;
			invoker.nitrogenium$setMipmapLevels(mipmaps);
			invoker.nitrogenium$reloadResourcesConcurrently();
			mipmapsApplied = mipmaps;
			anisotropyApplied = anisotropy;
			filteringApplied = filtering;
		}
	}

	private void click() {
		client.getSoundManager().play(PositionedSoundInstance.ui(SoundEvents.UI_BUTTON_CLICK, 1.0f));
	}

	@Override
	public void close() {
		client.setScreen(parent);
	}

	@Override
	public void removed() {
		lastTab = tab;
		if (sliderDrag != null) {
			sliderDrag.control.commit();
			sliderDrag = null;
		}
		persist();
	}

	// =============================================================================================
	// Input (touch first)
	// =============================================================================================

	private boolean inBody(double mx, double my) {
		return mx >= bodyX && mx < bodyX + bodyW && my >= bodyY && my < bodyY + bodyH;
	}

	private Card cardAt(double mx, double my) {
		if (!inBody(mx, my)) return null;
		for (Card c : cards) {
			int cy = c.y();
			if (mx >= c.x() && mx < c.x() + colW && my >= cy && my < cy + c.height()) return c;
		}
		return null;
	}

	@Override
	public boolean mouseClicked(Click click, boolean doubled) {
		if (click.button() != 0) return super.mouseClicked(click, doubled);
		double mx = click.x();
		double my = click.y();
		for (Btn b : buttons) {
			if (b.contains(mx, my)) {
				click();
				b.action.run();
				return true;
			}
		}
		if (inBody(mx, my)) {
			listPressed = true;
			listMoved = false;
			pressY = my;
			pressScroll = scrollTarget;
			lastDragY = my;
			lastDragNanos = System.nanoTime();
			scrollVelocity = 0;
			Card c = cardAt(mx, my);
			if (c != null) {
				selected = c;
				OptionControl ctl = c.control;
				if (c.inControl(mx, my)) {
					switch (ctl.kind()) {
						case SLIDER -> {
							sliderDrag = c;
							listPressed = false;
							ctl.preview(c.progressAt(mx));
						}
						case TOGGLE -> {
							tapCard = c;
							tapDir = 1;
						}
						case CYCLE -> {
							tapCard = c;
							tapDir = mx < c.controlX() + c.controlW() / 3.0 ? -1 : 1;
						}
						case ACTION -> {
							tapCard = c;
							tapDir = 1;
						}
					}
				} else if (!sideInspector) {
					tapCard = c;
					tapDir = 0; // expand / collapse details
				}
			}
			return true;
		}
		return super.mouseClicked(click, doubled);
	}

	@Override
	public boolean mouseDragged(Click click, double offsetX, double offsetY) {
		if (sliderDrag != null) {
			sliderDrag.control.preview(sliderDrag.progressAt(click.x()));
			return true;
		}
		if (listPressed) {
			double total = click.y() - pressY;
			if (Math.abs(total) > 4) {
				listMoved = true;
				tapCard = null;
			}
			if (listMoved) {
				scrollTarget = (float) Math.max(0, Math.min(maxScroll(), pressScroll - total));
				scroll = scrollTarget;
				long now = System.nanoTime();
				double secs = Math.max(1e-3, (now - lastDragNanos) / 1e9);
				float v = (float) (-(click.y() - lastDragY) / secs);
				scrollVelocity = scrollVelocity * 0.6f + v * 0.4f;
				lastDragY = click.y();
				lastDragNanos = now;
			}
			return true;
		}
		return super.mouseDragged(click, offsetX, offsetY);
	}

	@Override
	public boolean mouseReleased(Click click) {
		boolean handled = false;
		if (sliderDrag != null) {
			sliderDrag.control.preview(sliderDrag.progressAt(click.x()));
			sliderDrag.control.commit();
			sliderDrag = null;
			click();
			handled = true;
		}
		if (tapCard != null && !listMoved) {
			OptionControl ctl = tapCard.control;
			if (tapDir == 0) {
				boolean open = !tapCard.expanded;
				for (Card other : cards) other.expanded = false;
				tapCard.expanded = open;
			} else if (ctl.kind() == OptionControl.Kind.TOGGLE) {
				ctl.toggle();
			} else {
				ctl.cycle(tapDir);
			}
			click();
			handled = true;
		}
		tapCard = null;
		if (listPressed) {
			if (listMoved && System.nanoTime() - lastDragNanos < 80_000_000L) {
				scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget + scrollVelocity * 0.18f));
			}
			listPressed = false;
			listMoved = false;
			handled = true;
		}
		return handled || super.mouseReleased(click);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (inBody(mouseX, mouseY)) {
			scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget - (float) verticalAmount * (CARD_H + CARD_GAP) * 1.5f));
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	// =============================================================================================
	// Rendering
	// =============================================================================================

	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
		super.renderBackground(context, mouseX, mouseY, delta);
		context.fill(0, 0, width, height, OBSIDIAN);
	}

	@Override
	public void render(DrawContext c, int mouseX, int mouseY, float delta) {
		super.render(c, mouseX, mouseY, delta);
		long now = System.nanoTime();
		dt = lastNanos == 0 ? 0f : Math.min(0.1f, (now - lastNanos) / 1e9f);
		lastNanos = now;
		time += dt;

		for (Card card : cards) card.expand = approach(card.expand, card.expanded ? 1f : 0f, 12f, dt);
		layoutCards();
		scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget));
		if (!listPressed) {
			scroll = approach(scroll, scrollTarget, 16f, dt);
		}
		hovered = sliderDrag != null ? sliderDrag : cardAt(mouseX, mouseY);

		drawParticles(c);
		drawHeader(c);
		for (Btn b : buttons) b.render(c, mouseX, mouseY);
		drawTabUnderline(c);
		drawList(c, mouseX, mouseY);
		drawInspector(c);
		drawStatus(c);
	}

	private void drawParticles(DrawContext c) {
		if (!particlesInit) {
			java.util.Random r = new java.util.Random(7);
			for (int i = 0; i < particleX.length; i++) {
				particleX[i] = r.nextFloat() * width;
				particleY[i] = r.nextFloat() * height;
				particleSpeed[i] = 3f + r.nextFloat() * 9f;
				particlePhase[i] = r.nextFloat() * 6.283f;
			}
			particlesInit = true;
		}
		for (int i = 0; i < particleX.length; i++) {
			particleY[i] += particleSpeed[i] * dt;
			if (particleY[i] > height) {
				particleY[i] = -2;
				particleX[i] = (particleX[i] * 7.31f + 53f) % Math.max(1, width);
			}
			float sway = (float) Math.sin(time * 0.8f + particlePhase[i]) * 6f;
			int px = (int) (particleX[i] + sway);
			int py = (int) particleY[i];
			float twinkle = 0.25f + 0.35f * (0.5f + 0.5f * (float) Math.sin(time * 2f + particlePhase[i] * 3f));
			int size = particleSpeed[i] > 9f ? 2 : 1;
			c.fill(px, py, px + size, py + size, withAlpha(0xFFE0F2FE, twinkle));
		}
	}

	private void drawHeader(DrawContext c) {
		// header glass band
		c.fill(0, 0, width, HEADER_H, PANEL);
		c.fill(0, HEADER_H - 1, width, HEADER_H, BORDER);
		c.fill(0, HEADER_H, width, tabsY + ROW_H + 3, 0x400B1017);
		// animated aurora along the top edge
		int strip = 4;
		for (int x = 0; x < width; x += strip) {
			float k = 0.5f + 0.5f * (float) Math.sin(time * 0.9f + x * 0.018f);
			float k2 = 0.5f + 0.5f * (float) Math.sin(time * 0.6f - x * 0.011f + 1.7f);
			int col = lerpColor(CYAN, lerpColor(ICE, VIOLET, k2), k);
			c.fill(x, 0, Math.min(width, x + strip), 2, withAlpha(col, 0.95f));
			c.fillGradient(x, 2, Math.min(width, x + strip), 16, withAlpha(col, 0.22f * (0.6f + 0.4f * k)), 0x00000000);
		}

		Icons.SNOWFLAKE.draw(c, M, 7, ICE);
		c.drawTextWithShadow(textRenderer, "Nitrogenium", M + 13, 8, TEXT);
		int vx = M + 13 + textRenderer.getWidth("Nitrogenium") + 4;
		c.drawText(textRenderer, version, vx, 8, TEXT_MUTED, false);

		// device badges on the same row
		int bx = vx + textRenderer.getWidth(version) + 8;
		int by = 6;
		int limit = sparkX - 8;
		for (Badge badge : badges) {
			String text = textRenderer.trimToWidth(badge.text(), 90);
			int w = 14 + textRenderer.getWidth(text) + 4;
			if (bx + w > limit) break;
			pill(c, bx, by, w, 12, alpha(badge.color(), 0x26));
			badge.icon().draw(c, bx + 3, by + 2, badge.color());
			c.drawText(textRenderer, text, bx + 14, by + 2, TEXT, false);
			bx += w + 4;
		}
		drawSparkline(c);
	}

	private void drawSparkline(DrawContext c) {
		glass(c, sparkX, sparkY, sparkW, sparkH, 0xCC0B1017, BORDER);
		PerformanceGovernor gov = PerformanceGovernor.get();
		int n = gov.copyRecentFrames(spark);
		int samples = Math.min(n, sparkW - 4);
		int base = sparkY + sparkH - 2;
		int maxH = sparkH - 4;
		float targetMs = 1000f / Math.max(10, NitrogeniumConfig.get().targetFps);
		int ty = base - (int) (Math.min(1f, targetMs / 50f) * maxH);
		c.fill(sparkX + 2, ty, sparkX + sparkW - 2, ty + 1, 0x447DD3FC);
		for (int i = 0; i < samples; i++) {
			float ms = spark[n - samples + i];
			int h = Math.max(1, (int) (Math.min(1f, ms / 50f) * maxH));
			int col = ms < 16.7f ? EMERALD : ms < 33.4f ? YELLOW : ROSE;
			int x = sparkX + sparkW - 2 - samples + i;
			c.fill(x, base - h, x + 1, base, alpha(col, 0xCC));
		}
		String fps = Math.round(gov.hudFps()) + " FPS";
		c.drawText(textRenderer, fps, sparkX + 4, sparkY + 3, TEXT, true);
		String low = "1% " + Math.round(gov.hudOnePercentLowFps());
		c.drawText(textRenderer, low, sparkX + sparkW - 4 - textRenderer.getWidth(low), sparkY + 3, TEXT_DIM, true);
	}

	private void drawTabUnderline(DrawContext c) {
		for (Btn b : buttons) {
			if (b.tab == tab) {
				underlineX = approach(underlineX, b.x, 14f, dt);
				underlineW = approach(underlineW, b.w, 14f, dt);
			}
		}
		int y = tabsY + ROW_H + 1;
		c.fill(M, y + 1, width - M, y + 2, 0x331E293B);
		int ux = Math.round(underlineX);
		int uw = Math.round(underlineW);
		c.fill(ux + 4, y, ux + uw - 4, y + 2, CYAN);
		c.fillGradient(ux + 4, y - 4, ux + uw - 4, y, 0x000EA5E9, 0x400EA5E9);
	}

	private void drawList(DrawContext c, int mouseX, int mouseY) {
		glass(c, bodyX - 2, bodyY - 2, bodyW + 4, bodyH + 4, 0x800B1017, 0x331E293B);
		c.enableScissor(bodyX, bodyY, bodyX + bodyW, bodyY + bodyH);
		for (Card card : cards) {
			int y = card.y();
			if (y + card.height() < bodyY || y > bodyY + bodyH) {
				card.animate(dt, false);
				continue;
			}
			card.render(c, mouseX, mouseY);
		}
		c.disableScissor();

		float max = maxScroll();
		if (max > 0) {
			int trackX = bodyX + bodyW - 2;
			c.fill(trackX, bodyY + 2, trackX + 1, bodyY + bodyH - 2, 0x331E293B);
			float frac = bodyH / (float) contentHeight();
			int thumbH = Math.max(12, (int) ((bodyH - 4) * frac));
			int thumbY = bodyY + 2 + (int) ((bodyH - 4 - thumbH) * (scroll / max));
			c.fill(trackX - 1, thumbY, trackX + 1, thumbY + thumbH, ICE);
		}
	}

	private void drawInspector(DrawContext c) {
		if (!sideInspector) return;
		Card card = hovered != null ? hovered : selected;
		glass(c, insX, insY, insW, insH, PANEL, BORDER);
		if (card == null) {
			c.drawText(textRenderer, Text.translatable("nitrogenium.inspector.empty"), insX + 8, insY + 8, TEXT_DIM, false);
			return;
		}
		OptionControl ctl = card.control;
		int x = insX + 8;
		int y = insY + 7;
		int w = insW - 16;
		c.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(ctl.label().getString(), w), x, y, TEXT);
		y += 11;
		c.drawText(textRenderer, textRenderer.trimToWidth(ctl.valueText().getString(), w), x, y, ICE, false);
		y += 12;
		y = drawPills(c, ctl, x, y, w) + 4;

		if (!sideInspector) {
			List<OrderedText> lines = textRenderer.wrapLines(ctl.description(), w);
			if (!lines.isEmpty() && y + 9 <= insY + insH) c.drawText(textRenderer, lines.get(0), x, y, TEXT_DIM, false);
			return;
		}

		int bottom = insY + insH - 6;
		for (OrderedText line : textRenderer.wrapLines(ctl.description(), w)) {
			if (y + 9 > bottom - 44) break;
			c.drawText(textRenderer, line, x, y, TEXT_DIM, false);
			y += 10;
		}
		y += 4;

		// before -> after estimated load bars
		Impact imp = ctl.impact();
		if (y + 30 < bottom) {
			c.drawText(textRenderer, Text.translatable("nitrogenium.inspector.load"), x, y, TEXT_MUTED, false);
			y += 10;
			float after = 1f - 0.15f * imp.fps().ordinal();
			card.barAnim = approach(card.barAnim, after, 8f, dt);
			int barW = w - 34;
			c.drawText(textRenderer, Text.translatable("nitrogenium.inspector.before"), x, y, TEXT_MUTED, false);
			rounded(c, x + 32, y + 2, barW, 5, SLATE);
			y += 9;
			c.drawText(textRenderer, Text.translatable("nitrogenium.inspector.after"), x, y, TEXT_MUTED, false);
			rounded(c, x + 32, y + 2, barW, 5, SLATE_DARK);
			rounded(c, x + 32, y + 2, Math.max(2, (int) (barW * card.barAnim)), 5, imp.fps().ordinal() >= 2 ? EMERALD : CYAN);
			y += 12;
		}
		Text rec = ctl.pending()
				? Text.translatable("nitrogenium.status.pending")
				: Text.translatable("nitrogenium.inspector.tip", ctl.recommendation());
		int recColor = ctl.pending() ? AMBER : LIME;
		for (OrderedText line : textRenderer.wrapLines(rec, w)) {
			if (y + 9 > bottom) break;
			c.drawText(textRenderer, line, x, y, recColor, false);
			y += 10;
		}
	}

	/** Draws impact pills left to right; returns the y below them. */
	private int drawPills(DrawContext c, OptionControl ctl, int x, int y, int maxW) {
		int cx = x;
		Impact imp = ctl.impact();
		if (ctl.pending()) cx = pillText(c, cx, y, Text.translatable("nitrogenium.pill.soon").getString(), AMBER, x + maxW);
		if (imp.fps() != Impact.Level.NONE) {
			cx = pillText(c, cx, y, "FPS " + "+".repeat(imp.fps().ordinal()), EMERALD, x + maxW);
		}
		String target = switch (imp.target()) {
			case GPU -> Text.translatable("nitrogenium.pill.gpu").getString();
			case CPU -> Text.translatable("nitrogenium.pill.cpu").getString();
			case MEMORY -> Text.translatable("nitrogenium.pill.memory").getString();
			case GPU_CPU -> Text.translatable("nitrogenium.pill.gpu_cpu").getString();
			case NONE -> null;
		};
		if (target != null) {
			int col = switch (imp.target()) {
				case CPU -> VIOLET;
				case MEMORY -> AMBER;
				default -> CYAN;
			};
			cx = pillText(c, cx, y, target, col, x + maxW);
		}
		if (imp.battery() != Impact.Level.NONE) {
			pillText(c, cx, y, Text.translatable("nitrogenium.pill.eco").getString() + " " + "+".repeat(imp.battery().ordinal()),
					LIME, x + maxW);
		}
		return y + 11;
	}

	private int pillText(DrawContext c, int x, int y, String text, int color, int limit) {
		int w = textRenderer.getWidth(text) + 6;
		if (x + w > limit) return x;
		pill(c, x, y, w, 10, alpha(color, 0x2E));
		c.drawText(textRenderer, text, x + 3, y + 1, color, false);
		return x + w + 3;
	}

	private void drawStatus(DrawContext c) {
		boolean visible = status != null && System.currentTimeMillis() < statusUntil;
		statusAlpha = approach(statusAlpha, visible ? 1f : 0f, 10f, dt);
		if (status == null || statusAlpha < 0.02f) return;
		int w = textRenderer.getWidth(status) + 16;
		int x = (width - w) / 2;
		int y = footerY - 18 - (int) (4 * (1f - easeOutCubic(statusAlpha)));
		pill(c, x, y, w, 14, withAlpha(0xFF064E3B, 0.85f * statusAlpha));
		c.drawText(textRenderer, status, x + 8, y + 3, withAlpha(0xFF6EE7B7, statusAlpha), false);
	}

	// =============================================================================================
	// Components
	// =============================================================================================

	/** Hand-drawn button: preset chip, tab or footer action. */
	private final class Btn {
		int x, w;
		final int y, h;
		final Text label;
		final Icons icon;
		final Runnable action;
		java.util.function.BooleanSupplier activeSupplier = () -> false;
		Tab tab;
		boolean flat;
		boolean primary;
		float hover;

		Btn(int x, int y, int w, int h, Text label, Icons icon, Runnable action) {
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
			this.label = label;
			this.icon = icon;
			this.action = action;
		}

		boolean contains(double mx, double my) {
			return mx >= x && mx < x + w && my >= y && my < y + h;
		}

		boolean active() {
			return tab != null ? tab == NitrogeniumOptionsScreen.this.tab : activeSupplier.getAsBoolean();
		}

		void render(DrawContext c, int mx, int my) {
			hover = approach(hover, contains(mx, my) ? 1f : 0f, 12f, dt);
			boolean active = active();
			if (flat) {
				if (active || hover > 0.01f) {
					rounded(c, x, y, w, h, alpha(CYAN, (int) ((active ? 0x22 : 0) + 0x18 * hover)));
				}
			} else if (primary) {
				rounded(c, x, y, w, h, lerpColor(0xFF0369A1, CYAN, hover));
				outline(c, x, y, w, h, BORDER_HI);
			} else {
				glass(c, x, y, w, h, active ? 0xE6133048 : PANEL_RAISED,
						lerpColor(active ? BORDER_HI : BORDER, BORDER_HI, hover));
			}
			int textColor = primary ? 0xFFFFFFFF : active ? ICE : lerpColor(TEXT_DIM, TEXT, hover);
			String s = label.getString();
			int textW = textRenderer.getWidth(s);
			// narrow buttons: icon + text, else text alone, else icon alone
			boolean withIcon = icon != null && (textW + 12 <= w - 6 || textW > w - 6);
			int iconW = withIcon ? 12 : 0;
			boolean showText = iconW + textW <= w - 6;
			if (!showText) s = "";
			int contentW = iconW + (showText ? textW : -3);
			int cx = x + (w - contentW) / 2;
			int cy = y + (h - 9) / 2;
			if (withIcon) {
				icon.draw(c, cx, cy, textColor);
				cx += iconW;
			}
			if (!s.isEmpty()) c.drawText(textRenderer, s, cx, cy + 1, textColor, false);
		}
	}

	/** One option card in the scrolling list. */
	private final class Card {
		final OptionControl control;
		final int col, row;
		float hover, knob = -1f, fill = -1f, barAnim = 1f, select, expand;
		boolean expanded;
		int layoutY;
		private List<OrderedText> details;
		private int detailsWidth = -1;
		private int detailColor;

		Card(OptionControl control, int col, int row) {
			this.control = control;
			this.col = col;
			this.row = row;
		}

		int x() {
			return bodyX + 3 + col * (colW + 6);
		}

		int y() {
			return bodyY + 3 + layoutY - Math.round(scroll);
		}

		int height() {
			if (expand <= 0.001f) return CARD_H;
			return CARD_H + Math.round(detailHeight() * easeOutCubic(expand));
		}

		private List<OrderedText> details() {
			int w = colW - 16;
			if (details == null || detailsWidth != w) {
				detailsWidth = w;
				List<OrderedText> lines = new ArrayList<>(textRenderer.wrapLines(control.description(), w));
				Text tip = control.pending()
						? Text.translatable("nitrogenium.status.pending")
						: Text.translatable("nitrogenium.inspector.tip", control.recommendation());
				detailColor = lines.size();
				lines.addAll(textRenderer.wrapLines(tip, w));
				details = lines;
			}
			return details;
		}

		private int detailHeight() {
			return details().size() * 10 + 6;
		}

		int controlW() {
			return switch (control.kind()) {
				case TOGGLE -> 30;
				case SLIDER -> Math.max(60, Math.min(120, (int) (colW * 0.42f)));
				case CYCLE, ACTION -> Math.max(56, Math.min(110, (int) (colW * 0.36f)));
			};
		}

		int controlX() {
			return x() + colW - 8 - controlW();
		}

		boolean inControl(double mx, double my) {
			int cx = controlX();
			return mx >= cx - 6 && mx < cx + controlW() + 8 && my >= y() && my < y() + CARD_H;
		}

		double progressAt(double mx) {
			return Math.max(0, Math.min(1, (mx - controlX()) / (double) controlW()));
		}

		void animate(float dt, boolean hovered) {
			hover = approach(hover, hovered ? 1f : 0f, 12f, dt);
			select = approach(select, this == selected ? 1f : 0f, 12f, dt);
			if (control.kind() == OptionControl.Kind.TOGGLE) {
				float target = control.isOn() ? 1f : 0f;
				knob = knob < 0 ? target : approach(knob, target, 16f, dt);
			} else if (control.kind() == OptionControl.Kind.SLIDER) {
				float target = (float) control.progress();
				fill = fill < 0 || sliderDrag == this ? target : approach(fill, target, 18f, dt);
			}
		}

		void render(DrawContext c, int mx, int my) {
			int x = x();
			int y = y();
			boolean isHovered = hovered == this;
			animate(dt, isHovered);

			int h = height();
			int border = lerpColor(BORDER, BORDER_HI, Math.max(hover * 0.6f, Math.max(select, expand)));
			glass(c, x, y, colW, h, lerpColor(PANEL, 0xF0162434, hover), border);
			if (select > 0.01f) {
				c.fill(x + 1, y + 3, x + 3, y + CARD_H - 3, withAlpha(CYAN, select));
			}
			if (h > CARD_H + 2) {
				List<OrderedText> lines = details();
				int ly = y + CARD_H - 1;
				c.fill(x + 8, ly - 1, x + colW - 8, ly, 0x331E293B);
				for (int i = 0; i < lines.size(); i++) {
					int lineY = ly + 3 + i * 10;
					if (lineY + 9 > y + h) break;
					int color = i < detailColor ? TEXT_DIM : (control.pending() ? AMBER : LIME);
					c.drawText(textRenderer, lines.get(i), x + 8, lineY, withAlpha(color, Math.min(1f, expand * 1.5f)), false);
				}
			}

			int textMax = controlX() - x - 14;
			String label = textRenderer.trimToWidth(control.label().getString(), textMax);
			c.drawText(textRenderer, label, x + 8, y + 5, control.pending() ? TEXT_DIM : TEXT, false);
			if (textMax > 60) {
				drawPills(c, control, x + 8, y + 17, textMax);
			}

			switch (control.kind()) {
				case TOGGLE -> renderToggle(c, y);
				case SLIDER -> renderSlider(c, y);
				case CYCLE -> renderCycle(c, y, mx, my);
				case ACTION -> renderAction(c, y, mx, my);
			}
		}

		private void renderToggle(DrawContext c, int y) {
			int w = 26;
			int h = 12;
			int tx = controlX() + (controlW() - w) / 2;
			int ty = y + (CARD_H - h) / 2;
			pill(c, tx, ty, w, h, lerpColor(SLATE, CYAN, knob));
			if (knob > 0.5f) CryoTheme.glow(c, tx + w / 2, ty + h / 2, 3, alpha(CYAN, (int) (0x66 * knob)));
			int kx = tx + 1 + Math.round(knob * (w - 12));
			rounded(c, kx, ty + 1, 10, 10, 0xFFF8FAFC);
			rounded(c, kx + 2, ty + 3, 6, 6, lerpColor(0xFFCBD5E1, 0xFFE0F2FE, knob));
		}

		private void renderSlider(DrawContext c, int y) {
			int sx = controlX();
			int sw = controlW();
			String value = textRenderer.trimToWidth(control.valueText().getString(), sw);
			c.drawText(textRenderer, value, sx + sw - textRenderer.getWidth(value), y + 5, sliderDrag == this ? ICE : TEXT_DIM, false);
			int ty = y + 19;
			rounded(c, sx, ty, sw, 4, SLATE_DARK);
			int fw = Math.max(2, Math.round(fill * sw));
			c.fillGradient(sx + 1, ty, sx + fw, ty + 4, CYAN, 0xFF0369A1);
			int thumbX = sx + fw;
			CryoTheme.glow(c, thumbX, ty + 2, sliderDrag == this ? 6 : 4, CYAN);
			rounded(c, thumbX - 3, ty - 3, 6, 10, 0xFFF8FAFC);
			c.fill(thumbX - 1, ty - 1, thumbX + 1, ty + 5, CYAN);
		}

		private void renderAction(DrawContext c, int y, int mx, int my) {
			int cx = controlX();
			int cw = controlW();
			int cy = y + 7;
			boolean over = inControl(mx, my);
			rounded(c, cx, cy, cw, 16, over ? 0xFF1E3A52 : 0xFF17304A);
			outline(c, cx, cy, cw, 16, over ? CYAN : BORDER_HI);
			String v = textRenderer.trimToWidth(control.valueText().getString(), cw - 8);
			c.drawText(textRenderer, v, cx + (cw - textRenderer.getWidth(v)) / 2, cy + 4, ICE, false);
		}

		private void renderCycle(DrawContext c, int y, int mx, int my) {
			int cx = controlX();
			int cw = controlW();
			int cy = y + 7;
			boolean over = inControl(mx, my);
			rounded(c, cx, cy, cw, 16, over ? 0xFF1B2A3D : SLATE_DARK);
			outline(c, cx, cy, cw, 16, over ? BORDER_HI : BORDER);
			c.drawText(textRenderer, "<", cx + 4, cy + 4, TEXT_MUTED, false);
			c.drawText(textRenderer, ">", cx + cw - 9, cy + 4, TEXT_MUTED, false);
			String v = textRenderer.trimToWidth(control.valueText().getString(), cw - 22);
			c.drawText(textRenderer, v, cx + (cw - textRenderer.getWidth(v)) / 2, cy + 4, ICE, false);
		}
	}
}
