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
 * Everything is drawn by hand (no vanilla widgets): a header with device badges and a live
 * frame-time sparkline, a sidebar with the categories (icon + name, colour per category), a page
 * title with a one-line explanation, and a kinetic-scrolling list of option cards grouped under
 * foldable section titles. Each card shows what the option does in one line; tapping its name
 * unfolds the full text. The most important choices (performance profile, shader quality) are rows
 * of chips, so every level is visible at once. Input is touch-first: toggles and chips apply on
 * release only if the finger did not scroll, sliders apply when released.
 */
public final class NitrogeniumOptionsScreen extends Screen {
	private static final int M = 8;           // outer margin
	private static final int HEADER_H = 24;
	private static final int ROW_H = 20;
	private static final int CARD_H = 30;
	private static final int HEAD_H = 18;
	private static final int CHOICE_H = 40;
	private static final int CARD_GAP = 4;
	private static final int FOOTER_H = 26;
	private static final int TITLE_H = 16;
	private static Tab lastTab = Tab.GENERAL;
	/** Folded state of section titles, by key; kept while the game runs. */
	private static final java.util.Map<String, Boolean> FOLDED = new java.util.HashMap<>();
	private static final int[] TAB_COLORS = {ICE, LIME, AMBER, VIOLET, EMERALD, CYAN, ROSE, YELLOW};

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
	private int sideX, sideW, titleY;
	private boolean sideIcons;
	private int tapChip = -1;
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

		// sidebar with the categories; icons only on very narrow screens
		sideIcons = width < 400;
		sideW = sideIcons ? 24 : width >= 560 ? 118 : 96;
		sideX = M;
		tabsY = HEADER_H + 6;
		presetsY = tabsY;

		int contentX = sideX + sideW + 8;
		footerY = height - FOOTER_H + 3;
		titleY = HEADER_H + 6;
		int bodyTop = titleY + TITLE_H + 2;
		int bodyBottom = footerY - 5;

		sideInspector = width >= 680;
		if (sideInspector) {
			insW = Math.max(160, Math.min(220, (int) (width * 0.27f)));
			insX = width - M - insW;
			insY = bodyTop;
			insH = bodyBottom - bodyTop;
			bodyW = insX - 6 - contentX;
		} else {
			insH = 0;
			insW = 0;
			bodyW = width - M - contentX;
		}
		bodyX = contentX;
		bodyY = bodyTop;
		bodyH = Math.max(CARD_H, bodyBottom - bodyTop);
		columns = 1;
		colW = bodyW - 6;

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

	private static final Icons[] TAB_ICONS = {Icons.SUN, Icons.LENS, Icons.LAYERS, Icons.PALETTE, Icons.MOUNTAIN, Icons.CHIP, Icons.EYE, Icons.GAUGE};

	/** Vertical category list on the left. */
	private void initTabs() {
		Tab[] tabs = Tab.values();
		int avail = footerY - 4 - tabsY;
		int h = Math.max(14, Math.min(20, (avail - (tabs.length - 1) * 2) / tabs.length));
		for (int i = 0; i < tabs.length; i++) {
			Tab t = tabs[i];
			Btn b = new Btn(sideX, tabsY + i * (h + 2), sideW, h, t.title(), TAB_ICONS[i], () -> switchTab(t));
			b.tab = t;
			b.side = true;
			b.accent = TAB_COLORS[i];
			buttons.add(b);
		}
	}

	private void initFooter() {
		int left = bodyX;
		int right = width - M;
		int gap = 5;
		int w = Math.min(104, (right - left - 3 * gap) / 4);
		int x = right - 4 * w - 3 * gap;
		buttons.add(new Btn(x, footerY, w, ROW_H, Text.translatable("nitrogenium.button.undo"), Icons.UNDO, this::undo));
		x += w + gap;
		buttons.add(new Btn(x, footerY, w, ROW_H, Text.translatable("nitrogenium.button.reset"), Icons.RESET, this::reset));
		x += w + gap;
		buttons.add(new Btn(x, footerY, w, ROW_H, Text.translatable(dev.nitrogenium.compat.Compat.SODIUM ? "nitrogenium.button.sodium" : "nitrogenium.button.vanilla"), Icons.CUBE, this::openVanilla));
		x += w + gap;
		Btn done = new Btn(x, footerY, w, ROW_H, Text.translatable("gui.done"), Icons.CHECK, this::close);
		done.primary = true;
		buttons.add(done);
	}

	private void buildCards() {
		OptionControl keepSelected = selected != null ? selected.control : null;
		cards.clear();
		selected = null;
		List<OptionControl> controls = OptionPages.entries(tab);
		Card section = null;
		for (OptionControl control : controls) {
			Card card = new Card(control, 0, cards.size());
			if (control.kind() == OptionControl.Kind.HEADER) {
				section = card;
				String key = ((dev.nitrogenium.gui.option.SectionOption) control).key();
				card.folded = FOLDED.getOrDefault(key, control.collapsedByDefault());
			} else {
				card.section = section;
				if (section != null) section.children++;
			}
			cards.add(card);
			if (keepSelected != null && sameOption(keepSelected, card.control)) selected = card;
		}
		if (selected == null) {
			for (Card c : cards) {
				if (c.control.kind() != OptionControl.Kind.HEADER) {
					selected = c;
					break;
				}
			}
		}
		layoutCards();
		clampScroll();
	}

	private static boolean sameOption(OptionControl a, OptionControl b) {
		return a.kind() == b.kind() && a.label().getString().equals(b.label().getString());
	}

	/** Positions visible cards one under another; folded sections hide their options. */
	private void layoutCards() {
		int y = 0;
		for (Card card : cards) {
			card.hidden = card.section != null && card.section.folded;
			if (card.hidden) continue;
			if (card.control.kind() == OptionControl.Kind.HEADER && y > 0) y += 4;
			card.layoutY = y;
			y += card.height() + CARD_GAP;
		}
	}

	private int contentHeight() {
		int h = 0;
		for (Card card : cards) {
			if (!card.hidden) h = Math.max(h, card.layoutY + card.height());
		}
		return h + 6;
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
			if (c.hidden) continue;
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
			if (c != null && c.control.kind() == OptionControl.Kind.HEADER) {
				tapCard = c;
				tapDir = 2; // fold / unfold the section
			} else if (c != null && c.control.kind() == OptionControl.Kind.CHOICE) {
				selected = c;
				tapCard = c;
				tapChip = c.chipAt(mx, my);
				tapDir = tapChip >= 0 ? 3 : 0;
			} else if (c != null) {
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
						default -> {
						}
					}
				} else {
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
			if (tapDir == 2) {
				tapCard.folded = !tapCard.folded;
				FOLDED.put(((dev.nitrogenium.gui.option.SectionOption) tapCard.control).key(), tapCard.folded);
				layoutCards();
				clampScroll();
			} else if (tapDir == 3) {
				ctl.choose(tapChip);
				buildBadges();
			} else if (tapDir == 0) {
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
		tapChip = -1;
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
		drawSidebar(c);
		for (Btn b : buttons) b.render(c, mouseX, mouseY);
		drawPageTitle(c);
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

	private void drawSidebar(DrawContext c) {
		glass(c, sideX - 3, tabsY - 3, sideW + 6, footerY + ROW_H - tabsY + 6, 0x800B1017, 0x331E293B);
	}

	/** Category name in its colour, and one line saying what is on this page. */
	private void drawPageTitle(DrawContext c) {
		int i = tab.ordinal();
		int col = TAB_COLORS[i];
		int x = bodyX;
		int y = titleY + 3;
		TAB_ICONS[i].draw(c, x, y - 1, col);
		String title = tab.title().getString();
		c.drawTextWithShadow(textRenderer, title, x + 13, y, col);
		int dx = x + 13 + textRenderer.getWidth(title) + 8;
		int limit = (sideInspector ? insX + insW : width - M) - dx;
		if (limit > 30) {
			String desc = fit(Text.translatable("nitrogenium.tab." + tab.name().toLowerCase(java.util.Locale.ROOT) + ".desc").getString(), limit);
			c.drawText(textRenderer, desc, dx, y, TEXT_DIM, false);
		}
		c.fillGradient(x, titleY + TITLE_H - 2, width - M, titleY + TITLE_H - 1, alpha(col, 0x88), 0x00000000);
	}

	private void drawList(DrawContext c, int mouseX, int mouseY) {
		glass(c, bodyX - 2, bodyY - 2, bodyW + 4, bodyH + 4, 0x800B1017, 0x331E293B);
		c.enableScissor(bodyX, bodyY, bodyX + bodyW, bodyY + bodyH);
		for (Card card : cards) {
			if (card.hidden) continue;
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
		Card card = hovered != null && hovered.control.kind() != OptionControl.Kind.HEADER ? hovered : selected;
		glass(c, insX, insY, insW, insH, PANEL, BORDER);
		if (card == null || card.control.kind() == OptionControl.Kind.HEADER) {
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

	/** Hand-drawn button: sidebar category or footer action. */
	private final class Btn {
		int x, w;
		final int y, h;
		final Text label;
		final Icons icon;
		final Runnable action;
		java.util.function.BooleanSupplier activeSupplier = () -> false;
		Tab tab;
		boolean side;
		boolean primary;
		int accent = CYAN;
		float hover, act;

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
			act = approach(act, active ? 1f : 0f, 14f, dt);
			if (side) {
				if (act > 0.01f || hover > 0.01f) {
					rounded(c, x, y, w, h, alpha(accent, (int) (0x30 * act + 0x14 * hover)));
				}
				if (act > 0.01f) c.fill(x, y + 2, x + 2, y + h - 2, withAlpha(accent, act));
				int col = lerpColor(lerpColor(TEXT_DIM, TEXT, hover), accent, act);
				int cy = y + (h - 9) / 2;
				if (sideIcons) {
					icon.draw(c, x + (w - 9) / 2, cy, lerpColor(alpha(accent, 0xB0), accent, Math.max(act, hover)));
				} else {
					icon.draw(c, x + 6, cy, lerpColor(alpha(accent, 0xB0), accent, Math.max(act, hover)));
					String s = textRenderer.trimToWidth(label.getString(), w - 22);
					c.drawText(textRenderer, s, x + 19, cy + 1, col, false);
				}
				return;
			}
			if (primary) {
				rounded(c, x, y, w, h, lerpColor(0xFF0369A1, CYAN, hover));
				outline(c, x, y, w, h, BORDER_HI);
			} else {
				glass(c, x, y, w, h, PANEL_RAISED, lerpColor(BORDER, BORDER_HI, hover));
			}
			int textColor = primary ? 0xFFFFFFFF : lerpColor(TEXT_DIM, TEXT, hover);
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

	/** One row in the scrolling list: a section title, a row of chips or an option card. */
	private final class Card {
		final OptionControl control;
		final int col, row;
		float hover, knob = -1f, fill = -1f, barAnim = 1f, select, expand, fold = -1f;
		boolean expanded;
		boolean folded, hidden;
		Card section;
		int children;
		int layoutY;
		private List<OrderedText> details;
		private int detailsWidth = -1;
		private int detailColor;

		Card(OptionControl control, int col, int row) {
			this.control = control;
			this.col = col;
			this.row = row;
		}

		OptionControl.Kind kind() {
			return control.kind();
		}

		int x() {
			return bodyX + 3;
		}

		int y() {
			return bodyY + 3 + layoutY - Math.round(scroll);
		}

		int baseHeight() {
			return switch (kind()) {
				case HEADER -> HEAD_H;
				case CHOICE -> CHOICE_H;
				default -> CARD_H;
			};
		}

		int height() {
			if (kind() == OptionControl.Kind.HEADER || expand <= 0.001f) return baseHeight();
			return baseHeight() + Math.round(detailHeight() * easeOutCubic(expand));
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
			return details().size() * 10 + 18;
		}

		int controlW() {
			return switch (kind()) {
				case TOGGLE -> 30;
				case SLIDER -> Math.max(60, Math.min(120, (int) (colW * 0.38f)));
				case CYCLE, ACTION -> Math.max(56, Math.min(116, (int) (colW * 0.34f)));
				default -> 0;
			};
		}

		int controlX() {
			return x() + colW - 8 - controlW();
		}

		boolean inControl(double mx, double my) {
			int cx = controlX();
			return mx >= cx - 6 && mx < cx + controlW() + 8 && my >= y() && my < y() + CARD_H;
		}

		/** Chip under the pointer for CHOICE rows, or -1. */
		int chipAt(double mx, double my) {
			int n = control.choiceCount();
			if (n == 0) return -1;
			int cy = y() + 18;
			if (my < cy - 2 || my >= cy + 18) return -1;
			int x0 = x() + 6, w = colW - 12;
			int i = (int) ((mx - x0) * n / w);
			return i >= 0 && i < n ? i : -1;
		}

		double progressAt(double mx) {
			return Math.max(0, Math.min(1, (mx - controlX()) / (double) controlW()));
		}

		void animate(float dt, boolean hovered) {
			hover = approach(hover, hovered ? 1f : 0f, 12f, dt);
			select = approach(select, this == selected ? 1f : 0f, 12f, dt);
			fold = fold < 0 ? (folded ? 1f : 0f) : approach(fold, folded ? 1f : 0f, 16f, dt);
			if (kind() == OptionControl.Kind.TOGGLE) {
				float target = control.isOn() ? 1f : 0f;
				knob = knob < 0 ? target : approach(knob, target, 16f, dt);
			} else if (kind() == OptionControl.Kind.SLIDER) {
				float target = (float) control.progress();
				fill = fill < 0 || sliderDrag == this ? target : approach(fill, target, 18f, dt);
			}
		}

		void render(DrawContext c, int mx, int my) {
			int x = x();
			int y = y();
			boolean isHovered = hovered == this;
			animate(dt, isHovered);
			if (kind() == OptionControl.Kind.HEADER) {
				renderHeader(c, x, y);
				return;
			}

			int h = height();
			int border = lerpColor(BORDER, BORDER_HI, Math.max(hover * 0.6f, Math.max(select * 0.7f, expand)));
			glass(c, x, y, colW, h, lerpColor(PANEL, 0xF0162434, hover), border);
			int accent = TAB_COLORS[tab.ordinal()];
			if (select > 0.01f) {
				c.fill(x + 1, y + 3, x + 3, y + baseHeight() - 3, withAlpha(accent, select));
			}
			if (h > baseHeight() + 2) {
				List<OrderedText> lines = details();
				int ly = y + baseHeight() - 1;
				c.fill(x + 8, ly - 1, x + colW - 8, ly, 0x331E293B);
				int pillY = ly + 3;
				if (pillY + 10 <= y + h) drawPills(c, control, x + 8, pillY, colW - 16);
				for (int i = 0; i < lines.size(); i++) {
					int lineY = ly + 16 + i * 10;
					if (lineY + 9 > y + h) break;
					int color = i < detailColor ? TEXT_DIM : (control.pending() ? AMBER : LIME);
					c.drawText(textRenderer, lines.get(i), x + 8, lineY, withAlpha(color, Math.min(1f, expand * 1.5f)), false);
				}
			}

			if (kind() == OptionControl.Kind.CHOICE) {
				renderChoice(c, x, y, mx, my, accent);
				return;
			}

			int textMax = controlX() - x - 14;
			String label = fit(control.label().getString(), textMax);
			c.drawText(textRenderer, label, x + 8, y + 5, control.pending() ? TEXT_DIM : TEXT, false);
			// what it does, in one line (full text when unfolded)
			if (expand < 0.5f) {
				String summary = firstLine(control.description());
				if (!summary.isEmpty()) {
					c.drawText(textRenderer, fit(summary, textMax), x + 8, y + 17,
							withAlpha(TEXT_MUTED, 1f - expand * 2f), false);
				}
			}

			switch (kind()) {
				case TOGGLE -> renderToggle(c, y);
				case SLIDER -> renderSlider(c, y);
				case CYCLE -> renderCycle(c, y, mx, my);
				case ACTION -> renderAction(c, y, mx, my);
				default -> {
				}
			}
		}

		private void renderHeader(DrawContext c, int x, int y) {
			int accent = TAB_COLORS[tab.ordinal()];
			int col = lerpColor(accent, 0xFFFFFFFF, hover * 0.3f);
			int cy = y + 5;
			// chevron: down when open, right when folded
			float f = fold;
			if (f < 0.5f) {
				for (int i = 0; i < 4; i++) c.fill(x + 2 + i, cy + 2 + i, x + 9 - i, cy + 3 + i, col);
			} else {
				for (int i = 0; i < 4; i++) c.fill(x + 3 + i, cy + i, x + 4 + i, cy + 7 - i, col);
			}
			String title = control.label().getString().toUpperCase(java.util.Locale.ROOT);
			c.drawText(textRenderer, title, x + 13, cy, col, false);
			int tx = x + 13 + textRenderer.getWidth(title) + 6;
			String count = Integer.toString(children);
			int cw = textRenderer.getWidth(count) + 6;
			pill(c, tx, cy - 1, cw, 10, alpha(accent, 0x2E));
			c.drawText(textRenderer, count, tx + 3, cy, alpha(accent, 0xDD), false);
			int lx = tx + cw + 6;
			if (lx < x + colW) c.fillGradient(lx, cy + 4, x + colW, cy + 5, alpha(accent, 0x66), 0x00000000);
		}

		private void renderChoice(DrawContext c, int x, int y, int mx, int my, int accent) {
			String label = control.label().getString();
			c.drawText(textRenderer, textRenderer.trimToWidth(label, colW - 16), x + 8, y + 5, TEXT, false);
			String status = firstLine(statusOf(control.description()));
			int lw = textRenderer.getWidth(label);
			if (!status.isEmpty() && lw + 30 < colW - 16) {
				String st = textRenderer.trimToWidth(status, colW - 24 - lw);
				c.drawText(textRenderer, st, x + colW - 8 - textRenderer.getWidth(st), y + 5, TEXT_MUTED, false);
			}
			int n = control.choiceCount();
			int idx = control.choiceIndex();
			int x0 = x + 6, w = colW - 12, cy = y + 18, gap = 3;
			for (int i = 0; i < n; i++) {
				int cx = x0 + i * w / n;
				int cw = (i + 1) * w / n - i * w / n - gap;
				boolean on = i == idx;
				boolean over = mx >= cx && mx < cx + cw && my >= cy && my < cy + 18;
				if (on) {
					rounded(c, cx, cy, cw, 18, alpha(accent, 0xD0));
					outline(c, cx, cy, cw, 18, lerpColor(accent, 0xFFFFFFFF, 0.4f));
				} else {
					rounded(c, cx, cy, cw, 18, over ? 0xFF1B2A3D : SLATE_DARK);
					outline(c, cx, cy, cw, 18, over ? alpha(accent, 0xAA) : BORDER);
				}
				// a little bar meter under the chip: how heavy this level is (left = lightest)
				String t = textRenderer.trimToWidth(control.choiceLabel(i).getString(), cw - 6);
				c.drawText(textRenderer, t, cx + (cw - textRenderer.getWidth(t)) / 2, cy + 5, on ? 0xFF0B1017 : TEXT, false);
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

	/** Trims to the width, ending with an ellipsis when something was cut. */
	private String fit(String s, int w) {
		if (textRenderer.getWidth(s) <= w) return s;
		return textRenderer.trimToWidth(s, Math.max(0, w - textRenderer.getWidth("…"))).stripTrailing() + "…";
	}

	/** First line of a (possibly multi-line) text. */
	private static String firstLine(Text t) {
		String s = t.getString();
		int nl = s.indexOf('\n');
		return nl >= 0 ? s.substring(0, nl) : s;
	}

	/** The live status appended after the description's first line break, if any. */
	private static Text statusOf(Text description) {
		String s = description.getString();
		int nl = s.indexOf('\n');
		return nl >= 0 ? Text.literal(s.substring(nl + 1)) : Text.empty();
	}
}
