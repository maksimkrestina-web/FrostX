package dev.nitrogenium.gui;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.config.Preset;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.core.detect.EnvironmentInfo;
import dev.nitrogenium.governor.Frames;
import dev.nitrogenium.gui.OptionPages.Tab;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.cryo.Icons;
import dev.nitrogenium.gui.option.Impact;
import dev.nitrogenium.gui.option.OptionControl;
import dev.nitrogenium.gui.option.OptionSearch;
import dev.nitrogenium.gui.option.SectionOption;
import dev.nitrogenium.mixin.client.MinecraftClientInvoker;
import dev.nitrogenium.util.Ui;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import static dev.nitrogenium.gui.cryo.CryoTheme.*;

/**
 * Nitrogenium video settings in the Cryo style.
 * <p>
 * Everything is drawn by hand (no vanilla widgets): a header with device tags and a live
 * frame-time graph, a sidebar with the categories, a title row with the page name and the search
 * field, and a scrolling list of option cards grouped under foldable sections. On wide windows an
 * inspector beside the list explains the hovered or selected option; elsewhere tapping an option's
 * name unfolds the same text inside the card.
 * <p>
 * Input: touch first (toggles and chips apply on release only if the finger did not scroll,
 * sliders apply when released), mouse wheel, and full keyboard control: arrows move through the
 * list and change values, Enter/Space toggle or open, Tab switches category, typing or Ctrl+F
 * searches every category, Delete puts the selected option back to its default.
 * <p>
 * Layout adapts from 213×120 GUI pixels (854×480 at GUI scale 4) up: compact header and rows on
 * small windows, icon-only sidebar and footer when narrow, text always clipped with an ellipsis.
 * Every animation is time based ({@link CryoTheme#approach}), so it runs the same at 20 and 240 FPS.
 */
public final class NitrogeniumOptionsScreen extends Screen {
	private static final int M = 8;
	private static final int CARD_GAP = 4;
	private static Tab lastTab = Tab.SIMPLE;
	/** Folded state of section titles, by key; kept while the game runs. */
	private static final java.util.Map<String, Boolean> FOLDED = new java.util.HashMap<>();
	private static final int[] TAB_COLORS = {0xFF38BDF8, 0xFF7DD3FC, LIME, AMBER, 0xFF2DD4BF, VIOLET, EMERALD, 0xFF60A5FA, 0xFF0EA5E9, ROSE, YELLOW};
	private static final Icons[] TAB_ICONS = {Icons.SNOWFLAKE, Icons.SUN, Icons.LENS, Icons.LAYERS, Icons.WINDOW, Icons.PALETTE, Icons.MOUNTAIN, Icons.CUBE, Icons.CHIP, Icons.EYE, Icons.GAUGE};
	private static final float TOOLTIP_DELAY = 0.45f;

	private final Screen parent;
	private final NitrogeniumConfig configAtOpen;
	private final List<OptionInstance<?>> vanillaOptions;
	private final List<Object> vanillaAtOpen = new ArrayList<>();
	private int mipmapsApplied;
	private int anisotropyApplied;
	private Object filteringApplied;

	private Tab tab;
	private final List<Btn> buttons = new ArrayList<>();
	private final List<Btn> confirmButtons = new ArrayList<>();
	private final List<Card> cards = new ArrayList<>();
	private Card selected;
	private Card hovered;

	// layout (recomputed in init)
	private boolean compact;
	private int headerH, footerH, rowH, titleH, cardH, headH, choiceH;
	private int bodyX, bodyY, bodyW, bodyH;
	private int insX, insY, insW, insH;
	private boolean sideInspector;
	private int colW;
	private int tabsY, footerY;
	private int sideX, sideW, titleY;
	private boolean sideIcons;
	private int sparkX, sparkY, sparkW, sparkH;
	private int searchX, searchY, searchW, searchH;
	private boolean searchCollapsed;
	private String version = "";
	private final List<Badge> badges = new ArrayList<>();

	// search
	private String query = "";
	private String[] queryWords = new String[0];
	private boolean searchFocused;
	private float searchFocus;
	private float caretTime;

	// animation / input state
	private final long[] lastNanos = new long[1];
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
	private int tapChip = -1;
	/** Keyboard was used last: show the focus ring. A pointer click hides it again. */
	private boolean keyboardMode;
	private float pageAnim = 1f;
	private Component status;
	private float statusAlpha;
	private long statusUntil;
	private boolean confirmReset;
	private int confirmFocus;
	private float confirmAnim;
	private boolean changed;

	// tooltip
	private Object tooltipOwner;
	private Component tooltipText;
	private float tooltipHover, tooltipAlpha;
	private int tooltipX, tooltipY;

	private final float[] spark = new float[160];
	private final float[] particleX = new float[24];
	private final float[] particleY = new float[24];
	private final float[] particleSpeed = new float[24];
	private final float[] particlePhase = new float[24];
	private boolean particlesInit;

	/** Opens the screen on a specific tab (used by deep links and the game tests). */
	public static NitrogeniumOptionsScreen openOn(Screen parent, Tab tab) {
		lastTab = tab;
		return new NitrogeniumOptionsScreen(parent);
	}

	private int taps;
	private long tapped;

	public NitrogeniumOptionsScreen(Screen parent) {
		super(Component.translatable("nitrogenium.options.title"));
		dev.nitrogenium.egg.Eggs.settingsOpened();
		this.parent = parent;
		Minecraft mc = Minecraft.getInstance();

		this.tab = lastTab;
		this.configAtOpen = NitrogeniumConfig.get().copy();
		Options options = mc.options;
		this.vanillaOptions = OptionPages.allVanilla(options);
		for (OptionInstance<?> option : vanillaOptions) {
			vanillaAtOpen.add(option.get());
		}
		this.mipmapsApplied = options.mipmapLevels().get();
		this.anisotropyApplied = options.maxAnisotropyBit().get();
		this.filteringApplied = options.textureFiltering().get();
	}

	// =============================================================================================
	// Layout
	// =============================================================================================

	@Override
	protected void init() {
		buttons.clear();
		confirmButtons.clear();
		confirmReset = false;
		version = FabricLoader.getInstance().getModContainer(Nitrogenium.MOD_ID)
				.map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("");
		buildBadges();

		compact = height < 240 || width < 360;
		headerH = compact ? 16 : 24;
		footerH = compact ? 20 : 26;
		rowH = compact ? 16 : 20;
		titleH = compact ? 14 : 18;
		cardH = compact ? 22 : 30;
		headH = compact ? 14 : 18;
		choiceH = compact ? 34 : 40;

		sparkW = Math.min(130, Math.max(56, width / 5));
		sparkH = headerH - 6;
		sparkX = width - M - sparkW;
		sparkY = 3;

		// sidebar with the categories; icons only on narrow screens
		sideIcons = width < 420;
		sideW = sideIcons ? 22 : width >= 560 ? 118 : 96;
		sideX = compact ? S2 + 1 : M;
		tabsY = headerH + S3;

		int contentX = sideX + sideW + (compact ? S3 : M);
		int right = width - (compact ? S2 + 1 : M);
		footerY = height - footerH + (footerH - rowH) / 2;
		titleY = headerH + S2;
		int bodyTop = titleY + titleH + S1;
		int bodyBottom = footerY - S2;

		sideInspector = width >= 680 && height >= 300;
		if (sideInspector) {
			insW = Math.max(160, Math.min(220, (int) (width * 0.27f)));
			insX = right - insW;
			insY = bodyTop;
			insH = bodyBottom - bodyTop;
			bodyW = insX - S3 - contentX;
		} else {
			insH = 0;
			insW = 0;
			bodyW = right - contentX;
		}
		bodyX = contentX;
		bodyY = bodyTop;
		bodyH = Math.max(cardH, bodyBottom - bodyTop);
		colW = bodyW - 6;

		// search field at the right of the title row; on narrow screens only its icon until used
		int titleRowW = (sideInspector ? insX + insW : right) - bodyX;
		searchH = titleH - 2;
		searchY = titleY;
		searchCollapsed = titleRowW < 230;
		searchW = searchCollapsed ? searchH + 2 : Math.max(80, Math.min(170, titleRowW * 2 / 5));
		searchX = bodyX + titleRowW - searchW;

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
				? Component.translatable("nitrogenium.launcher.desktop").getString() : env.launcher().displayName(), ICE));
		badges.add(new Badge(Icons.CHIP, env.gpuLabel(), VIOLET));
		badges.add(new Badge(Icons.LAYERS, env.backend().displayName(), CYAN));
		String ram = env.deviceRamMb() > 0
				? I18n.get("nitrogenium.unit.mb", env.heapMaxMb() + "/" + env.deviceRamMb())
				: I18n.get("nitrogenium.unit.mb", env.heapMaxMb());
		badges.add(new Badge(Icons.RAM, ram, AMBER));
	}

	/** All pages: chosen by the player, or a page outside the short one was opened directly. */
	private boolean advanced() {
		return NitrogeniumConfig.get().advancedMenu || tab != Tab.SIMPLE;
	}

	private Tab[] shownTabs() {
		return advanced() ? Tab.values() : new Tab[]{Tab.SIMPLE};
	}

	private void showAdvanced(boolean on) {
		NitrogeniumConfig.get().advancedMenu = on;
		configAtOpen.advancedMenu = on; // a way of looking at the settings, not a change to undo
		NitrogeniumConfig.save();
		if (on) switchTab(Tab.GENERAL);
		else switchTab(Tab.SIMPLE);
		init();
	}

	/** Vertical category list on the left. */
	private void initTabs() {
		Tab[] tabs = shownTabs();
		int count = tabs.length + 1;
		int avail = footerY - S2 - tabsY;
		// shrink the gaps first, then the rows (down to the 9px icon), so all categories stay above the footer
		int gap = avail >= count * 12 + (count - 1) * 2 ? 2 : avail >= count * 10 + count - 1 ? 1 : 0;
		int h = Math.max(9, Math.min(20, (avail - (count - 1) * gap) / count));
		for (int i = 0; i < tabs.length; i++) {
			Tab t = tabs[i];
			Btn b = new Btn(sideX, tabsY + i * (h + gap), sideW, h, t.title(), TAB_ICONS[t.ordinal()], () -> switchTab(t));
			b.tab = t;
			b.side = true;
			b.accent = TAB_COLORS[t.ordinal()];
			b.tooltip = t.title();
			buttons.add(b);
		}
		// last entry: all pages, or back to the short one
		boolean advanced = advanced();
		Component label = Component.translatable(advanced ? "nitrogenium.menu.simple" : "nitrogenium.menu.advanced");
		Btn more = new Btn(sideX, tabsY + tabs.length * (h + gap), sideW, h, label, advanced ? Icons.UNDO : Icons.LAYERS, () -> showAdvanced(!advanced));
		more.side = true;
		more.accent = ICE;
		more.tooltip = label;
		buttons.add(more);
	}

	private void initFooter() {
		int left = bodyX;
		int right = width - (compact ? S2 + 1 : M);
		int gap = compact ? 3 : 5;
		int w = Math.min(104, (right - left - 3 * gap) / 4);
		int x = right - 4 * w - 3 * gap;
		Btn undo = new Btn(x, footerY, w, rowH, Component.translatable("nitrogenium.button.undo"), Icons.UNDO, this::undo);
		undo.enabled = () -> changed;
		undo.tooltip = Component.translatable("nitrogenium.button.undo.desc");
		buttons.add(undo);
		x += w + gap;
		Btn reset = new Btn(x, footerY, w, rowH, Component.translatable("nitrogenium.button.reset"), Icons.RESET, this::armReset);
		reset.tooltip = Component.translatable("nitrogenium.button.reset.desc");
		buttons.add(reset);
		x += w + gap;
		Btn vanilla = new Btn(x, footerY, w, rowH, Component.translatable(dev.nitrogenium.compat.Compat.SODIUM
				? "nitrogenium.button.sodium" : "nitrogenium.button.vanilla"), Icons.CUBE, this::openVanilla);
		vanilla.tooltip = Component.translatable("nitrogenium.button.vanilla.desc");
		buttons.add(vanilla);
		x += w + gap;
		Btn done = new Btn(x, footerY, w, rowH, Component.translatable("gui.done"), Icons.CHECK, this::onClose);
		done.primary = true;
		done.tooltip = Component.translatable("gui.done");
		buttons.add(done);
	}

	/** The confirmation strip for Reset: defaults, the last profile (if any) or cancel. */
	private void buildConfirm() {
		confirmButtons.clear();
		Preset last = lastPreset();
		int right = width - (compact ? S2 + 1 : M);
		int gap = compact ? 3 : 5;
		int count = last != null ? 3 : 2;
		int w = Math.min(120, (right - bodyX - (count - 1) * gap) / count);
		int y = footerY;
		int x = right - count * w - (count - 1) * gap;
		Btn defaults = new Btn(x, y, w, rowH, Component.translatable("nitrogenium.reset.defaults"), Icons.RESET, this::resetDefaults);
		defaults.danger = true;
		confirmButtons.add(defaults);
		x += w + gap;
		if (last != null) {
			Btn profile = new Btn(x, y, w, rowH, Component.translatable("nitrogenium.reset.profile", Component.translatable(last.translationKey())),
					Icons.GAUGE, () -> resetToPreset(last));
			profile.tooltip = Component.translatable("nitrogenium.reset.profile.desc");
			confirmButtons.add(profile);
			x += w + gap;
		}
		Btn cancel = new Btn(x, y, w, rowH, Component.translatable("gui.cancel"), Icons.CLOSE, () -> confirmReset = false);
		confirmButtons.add(cancel);
		confirmFocus = confirmButtons.size() - 1;
	}

	private static Preset lastPreset() {
		String name = NitrogeniumConfig.get().lastPreset;
		for (Preset p : Preset.values()) if (p.name().equals(name)) return p;
		return null;
	}

	private void buildCards() {
		OptionControl keepSelected = selected != null ? selected.control : null;
		cards.clear();
		selected = null;
		if (query.isEmpty()) {
			addTab(tab, null);
		} else {
			for (Tab t : Tab.values()) if (t != Tab.SIMPLE) addTab(t, queryWords);
		}
		for (Card c : cards) {
			if (keepSelected != null && sameOption(keepSelected, c.control)) {
				selected = c;
				break;
			}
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

	/** Adds one tab's options; with search words, only the matches under a header naming the tab. */
	private void addTab(Tab t, String[] words) {
		List<OptionControl> controls = OptionPages.entries(t);
		Card section = null;
		Card tabHeader = null;
		for (OptionControl control : controls) {
			boolean header = control.kind() == OptionControl.Kind.HEADER;
			if (words != null) {
				if (header) continue;
				String name = OptionSearch.normalize(control.label().getString());
				String desc = OptionSearch.normalize(control.description().getString());
				if (OptionSearch.match(words, name, desc) == OptionSearch.NONE) continue;
				if (tabHeader == null) {
					tabHeader = new Card(new TabTitle(t), t);
					cards.add(tabHeader);
				}
				Card card = new Card(control, t);
				card.section = tabHeader;
				tabHeader.children++;
				cards.add(card);
				continue;
			}
			Card card = new Card(control, t);
			if (header) {
				section = card;
				String key = ((SectionOption) control).key();
				card.folded = FOLDED.getOrDefault(key, control.collapsedByDefault());
			} else {
				card.section = section;
				if (section != null) section.children++;
			}
			cards.add(card);
		}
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
			if (card.control.kind() == OptionControl.Kind.HEADER && y > 0) y += S2;
			card.layoutY = y;
			y += card.height() + CARD_GAP;
		}
	}

	private int contentHeight() {
		int h = 0;
		for (Card card : cards) {
			if (!card.hidden) h = Math.max(h, card.layoutY + card.height());
		}
		return h + S3;
	}

	private float maxScroll() {
		return Math.max(0, contentHeight() - bodyH);
	}

	private void clampScroll() {
		scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget));
		scroll = Math.max(0, Math.min(maxScroll(), scroll));
	}

	/** Scrolls so the card is fully inside the list. */
	private void ensureVisible(Card c) {
		if (c == null || c.hidden) return;
		int top = c.layoutY + 3;
		int bottom = top + c.height();
		if (top - S2 < scrollTarget) scrollTarget = Math.max(0, top - S2);
		else if (bottom + S2 > scrollTarget + bodyH) scrollTarget = Math.min(maxScroll(), bottom + S2 - bodyH);
	}

	// =============================================================================================
	// Actions
	// =============================================================================================

	private void switchTab(Tab t) {
		if (t == tab && query.isEmpty()) return;
		tab = t;
		query = "";
		queryWords = new String[0];
		searchFocused = false;
		scroll = scrollTarget = 0;
		selected = null;
		pageAnim = 0f;
		buildCards();
	}

	private void setQuery(String q) {
		if (q.equals(query)) return;
		query = q;
		queryWords = OptionSearch.words(OptionSearch.normalize(q));
		if (queryWords.length == 0) query = q.isBlank() ? "" : q;
		scroll = scrollTarget = 0;
		selected = null;
		pageAnim = 0.4f;
		buildCards();
	}

	private void apply() {
		persist();
		showStatus(Component.translatable("nitrogenium.status.saved"));
	}

	private void undo() {
		NitrogeniumConfig.set(configAtOpen.copy());
		for (int i = 0; i < vanillaOptions.size(); i++) {
			restore(vanillaOptions.get(i), vanillaAtOpen.get(i));
		}
		changed = false;
		buildBadges();
		showStatus(Component.translatable("nitrogenium.status.undone"));
	}

	private void armReset() {
		confirmReset = true;
		buildConfirm();
	}

	private void resetDefaults() {
		NitrogeniumConfig defaults = new NitrogeniumConfig();
		defaults.sanitize();
		NitrogeniumConfig.set(defaults);
		confirmReset = false;
		changed = true;
		showStatus(Component.translatable("nitrogenium.status.reset"));
	}

	private void resetToPreset(Preset preset) {
		preset.apply(NitrogeniumConfig.get(), minecraft.options);
		confirmReset = false;
		changed = true;
		buildBadges();
		showStatus(Component.translatable("nitrogenium.status.preset", Component.translatable(preset.translationKey())));
	}

	private void resetOption(Card c) {
		if (c == null || !c.control.resettable() || c.control.isDefault()) return;
		c.control.resetToDefault();
		changed = true;
		buildBadges();
		showStatus(Component.translatable("nitrogenium.status.option_reset", c.control.label()));
	}

	private void openVanilla() {
		ScreenRedirect.bypassNext();
		minecraft.gui.setScreen(new VideoSettingsScreen(this, minecraft, minecraft.options));
	}

	@SuppressWarnings("unchecked")
	private static <T> void restore(OptionInstance<T> option, Object value) {
		if (!Objects.equals(option.get(), value)) {
			option.set((T) value);
		}
	}

	private void showStatus(Component text) {
		status = text;
		statusUntil = System.currentTimeMillis() + 2200L;
	}

	/** Writes options.txt and nitrogenium.json, and reloads textures if mipmap/filtering changed. */
	private void persist() {
		Options options = minecraft.options;
		options.save();
		NitrogeniumConfig.save();

		int mipmaps = options.mipmapLevels().get();
		int anisotropy = options.maxAnisotropyBit().get();
		Object filtering = options.textureFiltering().get();
		if (mipmaps != mipmapsApplied || anisotropy != anisotropyApplied || !Objects.equals(filtering, filteringApplied)) {
			MinecraftClientInvoker invoker = (MinecraftClientInvoker) minecraft;
			invoker.nitrogenium$setMipmapLevels(mipmaps);
			invoker.nitrogenium$reloadResourcesConcurrently();
			mipmapsApplied = mipmaps;
			anisotropyApplied = anisotropy;
			filteringApplied = filtering;
		}
	}

	private void click() {
		minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f, 0.25f));
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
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
	// Pointer input (touch first)
	// =============================================================================================

	private boolean inBody(double mx, double my) {
		return mx >= bodyX && mx < bodyX + bodyW && my >= bodyY && my < bodyY + bodyH;
	}

	private boolean inSearch(double mx, double my) {
		int x = searchActive() ? searchExpandedX() : searchX;
		return mx >= x && mx < searchX + searchW && my >= searchY && my < searchY + searchH;
	}

	/** True while the field is open (focused or holding a query). */
	private boolean searchActive() {
		return searchFocused || !query.isEmpty();
	}

	/** Left edge of the field: collapsed fields take the whole title row while in use. */
	private int searchExpandedX() {
		return searchCollapsed ? bodyX : searchX;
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
	public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
		if (click.button() != 0) return super.mouseClicked(click, doubled);
		double mx = click.x();
		double my = click.y();
		keyboardMode = false;
		// seven taps on the snowflake
		if (my < headerH && mx >= sideX - 4 && mx < sideX + 80 && dev.nitrogenium.egg.Eggs.on()) {
			long now = System.currentTimeMillis();
			taps = now - tapped < 900 ? taps + 1 : 1;
			tapped = now;
			if (taps >= 7) {
				taps = 0;
				click();
				minecraft.gui.setScreen(new dev.nitrogenium.egg.ChoiceScreen(this));
				return true;
			}
		}
		if (confirmReset) {
			for (Btn b : confirmButtons) {
				if (b.contains(mx, my)) {
					click();
					b.action.run();
					return true;
				}
			}
		}
		if (inSearch(mx, my)) {
			if (searchActive() && !query.isEmpty() && mx >= searchX + searchW - searchH) {
				setQuery("");
			}
			searchFocused = true;
			caretTime = 0f;
			return true;
		}
		searchFocused = false;
		for (Btn b : buttons) {
			if (confirmReset && !b.side) continue;
			if (b.contains(mx, my) && b.isEnabled()) {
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
				tapDir = 2;
			} else if (c != null && c.inReset(mx, my)) {
				selected = c;
				tapCard = c;
				tapDir = 4;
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
						case TOGGLE, ACTION -> {
							tapCard = c;
							tapDir = 1;
						}
						case CYCLE -> {
							tapCard = c;
							tapDir = mx < c.controlX() + c.controlW() / 3.0 ? -1 : 1;
						}
						default -> {
						}
					}
				} else {
					tapCard = c;
					tapDir = 0;
				}
			}
			return true;
		}
		return super.mouseClicked(click, doubled);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent click, double offsetX, double offsetY) {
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
	public boolean mouseReleased(MouseButtonEvent click) {
		boolean handled = false;
		if (sliderDrag != null) {
			sliderDrag.control.preview(sliderDrag.progressAt(click.x()));
			sliderDrag.control.commit();
			sliderDrag = null;
			changed = true;
			click();
			handled = true;
		}
		if (tapCard != null && !listMoved) {
			activate(tapCard, tapDir, tapChip);
			click();
			handled = true;
		}
		tapCard = null;
		tapChip = -1;
		if (listPressed) {
			if (listMoved && System.nanoTime() - lastDragNanos < 80_000_000L) {
				// fling: carry on in the direction of the swipe, eased out by the scroll animation
				scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget + scrollVelocity * 0.18f));
			}
			listPressed = false;
			listMoved = false;
			handled = true;
		}
		return handled || super.mouseReleased(click);
	}

	/**
	 * One action on a card. {@code how}: 0 details, 1 toggle / run, -1 / 1 cycle direction for
	 * cycles, 2 fold, 3 pick chip {@code chip}, 4 reset to default.
	 */
	private void activate(Card card, int how, int chip) {
		OptionControl ctl = card.control;
		switch (how) {
			case 2 -> {
				if (!query.isEmpty()) return;
				card.folded = !card.folded;
				if (ctl instanceof SectionOption s) FOLDED.put(s.key(), card.folded);
				layoutCards();
				clampScroll();
			}
			case 3 -> {
				ctl.choose(chip);
				changed = true;
				buildBadges();
			}
			case 4 -> resetOption(card);
			case 0 -> {
				boolean open = !card.expanded;
				for (Card other : cards) other.expanded = false;
				card.expanded = open;
			}
			default -> {
				if (ctl.kind() == OptionControl.Kind.TOGGLE) {
					ctl.toggle();
					changed = true;
				} else if (ctl.kind() == OptionControl.Kind.ACTION) {
					ctl.cycle(1);
				} else {
					ctl.cycle(how);
					changed = true;
				}
			}
		}
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
		if (inBody(mouseX, mouseY)) {
			scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget - (float) verticalAmount * (cardH + CARD_GAP) * 1.5f));
			return true;
		}
		return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
	}

	// =============================================================================================
	// Keyboard
	// =============================================================================================

	@Override
	public boolean keyPressed(KeyEvent input) {
		int key = input.input();
		boolean ctrl = input.hasControlDownWithQuirk();
		keyboardMode = true;

		if (confirmReset) {
			// the destructive choice is never the default: focus starts on Cancel
			if (input.isEscape()) {
				confirmReset = false;
			} else if (input.isLeft() || (input.isCycleFocus() && input.hasShiftDown())) {
				confirmFocus = Math.floorMod(confirmFocus - 1, confirmButtons.size());
			} else if (input.isRight() || input.isCycleFocus()) {
				confirmFocus = Math.floorMod(confirmFocus + 1, confirmButtons.size());
			} else if (input.isSelection()) {
				click();
				confirmButtons.get(confirmFocus).action.run();
			}
			return true;
		}

		if (searchFocused) {
			if (input.isEscape()) {
				if (!query.isEmpty()) setQuery("");
				else searchFocused = false;
				return true;
			}
			if (key == InputConstants.KEY_BACKSPACE) {
				if (ctrl) setQuery("");
				else if (!query.isEmpty()) setQuery(query.substring(0, query.offsetByCodePoints(query.length(), -1)));
				caretTime = 0f;
				return true;
			}
			if (ctrl && key == InputConstants.KEY_V) {
				String clip = minecraft.keyboardHandler.getClipboard();
				if (clip != null) setQuery(limitQuery(query + clip.replace('\n', ' ').replace('\r', ' ')));
				return true;
			}
			if (input.isDown() || input.isConfirmation() || input.isCycleFocus()) {
				// leave the field and continue in the results
				searchFocused = false;
				ensureVisible(selected);
				return true;
			}
			if (ctrl && key == InputConstants.KEY_A) return true;
			return true; // swallow other keys while typing
		}

		if ((ctrl && key == InputConstants.KEY_F) || key == InputConstants.KEY_SLASH) {
			searchFocused = true;
			caretTime = 0f;
			return true;
		}
		if (ctrl && key == InputConstants.KEY_Z) {
			undo();
			return true;
		}
		if (ctrl && key == InputConstants.KEY_S) {
			apply();
			return true;
		}
		if (input.isEscape()) {
			if (!query.isEmpty()) {
				setQuery("");
				return true;
			}
			onClose();
			return true;
		}
		if (input.isCycleFocus()) {
			Tab[] tabs = shownTabs();
			int i = Math.floorMod(tab.ordinal() + (input.hasShiftDown() ? -1 : 1), tabs.length);
			switchTab(tabs[i]);
			return true;
		}
		if (input.isUp() || input.isDown()) {
			moveSelection(input.isUp() ? -1 : 1);
			return true;
		}
		if (key == InputConstants.KEY_PAGEUP || key == InputConstants.KEY_PAGEDOWN) {
			int steps = Math.max(1, bodyH / (cardH + CARD_GAP) - 1);
			for (int i = 0; i < steps; i++) moveSelection(key == InputConstants.KEY_PAGEUP ? -1 : 1);
			return true;
		}
		if (key == InputConstants.KEY_HOME || key == InputConstants.KEY_END) {
			Card target = null;
			for (Card c : cards) {
				if (c.hidden) continue;
				if (target == null || key == InputConstants.KEY_END) target = c;
			}
			if (target != null) {
				selected = target;
				ensureVisible(target);
			}
			return true;
		}
		Card sel = selected;
		if (sel != null && !sel.hidden) {
			OptionControl ctl = sel.control;
			if (input.isLeft() || input.isRight()) {
				int dir = input.isLeft() ? -1 : 1;
				switch (ctl.kind()) {
					case SLIDER -> {
						ctl.step(dir);
						changed = true;
					}
					case CYCLE, CHOICE -> {
						ctl.cycle(dir);
						changed = true;
						buildBadges();
					}
					case TOGGLE -> {
						if (ctl.isOn() != (dir > 0)) {
							ctl.toggle();
							changed = true;
						}
					}
					case HEADER -> {
						if (sel.folded == (dir < 0)) return true;
						activate(sel, 2, -1);
					}
					default -> {
					}
				}
				return true;
			}
			if (input.isSelection()) {
				switch (ctl.kind()) {
					case HEADER -> activate(sel, 2, -1);
					case TOGGLE, ACTION -> activate(sel, 1, -1);
					case CYCLE, CHOICE -> activate(sel, 0, -1);
					default -> activate(sel, 0, -1);
				}
				click();
				ensureVisible(sel);
				return true;
			}
			if (key == InputConstants.KEY_DELETE || key == InputConstants.KEY_BACKSPACE) {
				resetOption(sel);
				return true;
			}
		}
		return super.keyPressed(input);
	}

	@Override
	public boolean charTyped(CharacterEvent input) {
		if (!input.isAllowedChatCharacter()) return false;
		String s = input.codepointAsString();
		if (s.isEmpty()) return false;
		if (!searchFocused) {
			// typing anywhere starts a search, except the keys used for navigation
			if (s.equals(" ") || s.equals("/")) return false;
			searchFocused = true;
		}
		caretTime = 0f;
		setQuery(limitQuery(query + s));
		return true;
	}

	private static String limitQuery(String q) {
		return q.length() > 48 ? q.substring(0, 48) : q;
	}

	/** Moves the selection to the next visible card up or down. */
	private void moveSelection(int dir) {
		int start = selected != null ? cards.indexOf(selected) : -1;
		int i = start;
		while (true) {
			i += dir;
			if (i < 0 || i >= cards.size()) return;
			Card c = cards.get(i);
			if (!c.hidden) {
				selected = c;
				ensureVisible(c);
				return;
			}
		}
	}

	// =============================================================================================
	// Rendering
	// =============================================================================================

	@Override
	public void extractBackground(GuiGraphicsExtractor context) {
		int mouseX = context.mouseX();
		int mouseY = context.mouseY();
		float delta = context.partialTicks();
		super.extractBackground(context);
		context.fill(0, 0, width, height, OBSIDIAN);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor c) {
		int mouseX = c.mouseX();
		int mouseY = c.mouseY();
		float delta = c.partialTicks();
		super.extractRenderState(c);
		dt = frameDelta(lastNanos);
		time += dt;
		caretTime += dt;

		for (Card card : cards) card.expand = approach(card.expand, card.expanded ? 1f : 0f, NORMAL, dt);
		layoutCards();
		scrollTarget = Math.max(0, Math.min(maxScroll(), scrollTarget));
		if (!listPressed) scroll = approach(scroll, scrollTarget, 16f, dt);
		pageAnim = approach(pageAnim, 1f, NORMAL, dt);
		searchFocus = approach(searchFocus, searchActive() ? 1f : 0f, FAST, dt);
		confirmAnim = approach(confirmAnim, confirmReset ? 1f : 0f, FAST, dt);
		hovered = sliderDrag != null ? sliderDrag : cardAt(mouseX, mouseY);
		Object tipOwner = null;
		Component tipText = null;

		if (!compact) drawParticles(c);
		drawHeader(c);
		drawSidebar(c);
		for (Btn b : buttons) {
			if (b.side || confirmAnim < 0.5f) b.render(c, mouseX, mouseY);
			if (b.contains(mouseX, mouseY) && b.tooltip != null && (b.iconOnly() || !b.side)) {
				tipOwner = b;
				tipText = b.tooltip;
			}
		}
		if (confirmAnim >= 0.5f) drawConfirm(c, mouseX, mouseY);
		drawTitleRow(c, mouseX, mouseY);
		Object listTip = drawList(c, mouseX, mouseY);
		if (listTip instanceof Card card) {
			tipOwner = card;
			tipText = Component.translatable("nitrogenium.tooltip.reset_option");
		}
		if (inSearch(mouseX, mouseY) && !searchActive()) {
			tipOwner = "search";
			tipText = Component.translatable("nitrogenium.search.hint");
		}
		drawInspector(c);
		drawStatus(c);
		drawTooltip(c, tipOwner, tipText, mouseX, mouseY);
	}

	private void drawParticles(GuiGraphicsExtractor c) {
		if (!particlesInit) {
			java.util.Random r = new java.util.Random(7);
			for (int i = 0; i < particleX.length; i++) {
				particleX[i] = r.nextFloat() * width;
				particleY[i] = r.nextFloat() * height;
				particleSpeed[i] = 3f + r.nextFloat() * 8f;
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
			float sway = (float) Math.sin(time * 0.8f + particlePhase[i]) * 5f;
			int px = (int) (particleX[i] + sway);
			int py = (int) particleY[i];
			float a = 0.18f + 0.18f * (0.5f + 0.5f * (float) Math.sin(time * 1.5f + particlePhase[i] * 3f));
			c.fill(px, py, px + 1, py + 1, withAlpha(0xFFE0F2FE, a));
		}
	}

	private void drawHeader(GuiGraphicsExtractor c) {
		c.fill(0, 0, width, headerH, PANEL);
		c.fill(0, headerH - 1, width, headerH, BORDER);
		c.fill(0, 0, width, 1, alpha(ICE, 0x99));

		int ty = (headerH - 8) / 2;
		Icons.SNOWFLAKE.draw(c, sideX, ty - 1, ICE);
		Ui.text(c, font, "Nitrogenium", sideX + 13, ty, TEXT);
		int vx = sideX + 13 + font.width("Nitrogenium") + S2;
		int limit = sparkX - S4;
		if (vx + font.width(version) < limit) Ui.text(c, font, version, vx, ty, TEXT_MUTED, false);

		if (!compact) {
			int bx = vx + font.width(version) + S4;
			int by = (headerH - 12) / 2;
			for (Badge badge : badges) {
				String text = fit(font, badge.text(), 90);
				int w = 14 + font.width(text) + S2;
				if (bx + w > limit) break;
				tag(c, bx, by, w, 12, alpha(badge.color(), 0x1F), alpha(badge.color(), 0x55));
				badge.icon().draw(c, bx + 3, by + 2, badge.color());
				Ui.text(c, font, text, bx + 14, by + 2, TEXT, false);
				bx += w + S2;
			}
		}
		drawSparkline(c);
	}

	private void drawSparkline(GuiGraphicsExtractor c) {
		rounded(c, sparkX, sparkY, sparkW, sparkH, 0xCC0B1017);
		outline(c, sparkX, sparkY, sparkW, sparkH, BORDER_SOFT);
		int n = Frames.recent(spark);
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
			c.fill(x, base - h, x + 1, base, alpha(col, 0xAA));
		}
		// live numbers: digits are equal width in the vanilla font; right-aligned so they do not jump
		int textY = sparkY + (sparkH - 8) / 2;
		String fps = Math.round(Frames.fps()) + " FPS";
		Ui.text(c, font, fps, sparkX + S2, textY, TEXT, true);
		if (sparkW >= 90) {
			String low = "1% " + Math.round(Frames.low1());
			Ui.text(c, font, low, sparkX + sparkW - S2 - font.width(low), textY, TEXT_DIM, true);
		}
	}

	private void drawSidebar(GuiGraphicsExtractor c) {
		glass(c, sideX - 2, tabsY - 2, sideW + 4, footerY - S2 - tabsY + 2, 0x800B1017, BORDER_SOFT);
	}

	/** Page title (or search results) on the left, the search field on the right. */
	private void drawTitleRow(GuiGraphicsExtractor c, int mouseX, int mouseY) {
		int rowRight = searchX + searchW;
		boolean expanded = searchActive();
		int fieldX = expanded ? searchExpandedX() : searchX;
		int titleLimit = (expanded ? fieldX : searchX) - S3;
		int y = titleY + (titleH - 8) / 2;
		if (titleLimit - bodyX > 20) {
			if (query.isEmpty()) {
				int i = tab.ordinal();
				int col = TAB_COLORS[i];
				TAB_ICONS[i].draw(c, bodyX, y - 1, col);
				String title = fit(font, tab.title().getString(), titleLimit - bodyX - 13);
				Ui.text(c, font, title, bodyX + 13, y, col);
				int dx = bodyX + 13 + font.width(title) + S4;
				if (titleLimit - dx > 30) {
					String egg = dev.nitrogenium.egg.Eggs.phrase();
					String desc = fit(font, egg != null ? egg : Component.translatable("nitrogenium.tab." + tab.name().toLowerCase(Locale.ROOT) + ".desc").getString(), titleLimit - dx);
					Ui.text(c, font, desc, dx, y, egg != null ? AMBER : TEXT_DIM, false);
				}
			} else {
				int found = 0;
				for (Card card : cards) if (card.control.kind() != OptionControl.Kind.HEADER) found++;
				Icons.SEARCH.draw(c, bodyX, y - 1, ICE);
				String text = fit(font, I18n.get("nitrogenium.search.results", found), titleLimit - bodyX - 13);
				Ui.text(c, font, text, bodyX + 13, y, TEXT, false);
			}
		}
		int lineCol = query.isEmpty() ? alpha(TAB_COLORS[tab.ordinal()], 0x88) : alpha(ICE, 0x88);
		c.fillGradient(bodyX, titleY + titleH - 1, rowRight, titleY + titleH, lineCol, 0x00000000);

		// search field
		int fw = rowRight - fieldX;
		boolean over = mouseX >= fieldX && mouseX < rowRight && mouseY >= searchY && mouseY < searchY + searchH;
		int border = lerpColor(over ? alpha(BORDER_HI, 0xAA) : BORDER, BORDER_HI, searchFocused ? 1f : 0f);
		rounded(c, fieldX, searchY, fw, searchH, FIELD);
		outline(c, fieldX, searchY, fw, searchH, border);
		int iy = searchY + (searchH - 9) / 2;
		Icons.SEARCH.draw(c, fieldX + 3, iy, searchFocused ? ICE : TEXT_MUTED);
		if (fw > searchH + 4) {
			int tx = fieldX + 15;
			int tw = fw - 15 - (query.isEmpty() ? S2 : 14);
			int textY = searchY + (searchH - 8) / 2;
			c.enableScissor(tx, searchY + 1, tx + tw, searchY + searchH - 1);
			if (query.isEmpty()) {
				if (!searchCollapsed || expanded) {
					Ui.text(c, font, fit(font, I18n.get("nitrogenium.search.placeholder"), tw), tx, textY, TEXT_MUTED, false);
				}
			} else {
				// keep the end of a long query (where the caret is) visible
				int qw = font.width(query);
				int shift = Math.max(0, qw - tw + 2);
				Ui.text(c, font, query, tx - shift, textY, TEXT, false);
			}
			if (searchFocused && (caretTime % 1f) < 0.55f) {
				int cx = tx + Math.min(tw - 1, font.width(query));
				c.fill(cx, textY - 1, cx + 1, textY + 9, ICE);
			}
			c.disableScissor();
			if (!query.isEmpty()) {
				Icons.CLOSE.draw(c, rowRight - 11, iy, mouseX >= rowRight - searchH && over ? TEXT : TEXT_MUTED);
			}
		}
	}

	/** Draws the list; returns the card whose reset icon is hovered (for its tooltip), or null. */
	private Object drawList(GuiGraphicsExtractor c, int mouseX, int mouseY) {
		glass(c, bodyX - 2, bodyY - 2, bodyW + 4, bodyH + 4, 0x800B1017, BORDER_SOFT);
		Object tip = null;
		c.enableScissor(bodyX, bodyY, bodyX + bodyW, bodyY + bodyH);
		float slide = (1f - easeOutCubic(pageAnim)) * 10f;
		Ui.push(c);
		Ui.move(c, slide, 0f);
		for (Card card : cards) {
			if (card.hidden) continue;
			int y = card.y();
			if (y + card.height() < bodyY || y > bodyY + bodyH) {
				card.animate(dt, false);
				continue;
			}
			card.render(c, mouseX, mouseY);
			if (card.resetHover > 0.5f && card.inReset(mouseX, mouseY)) tip = card;
		}
		Ui.pop(c);
		if (cards.isEmpty()) {
			String msg = query.isEmpty() ? "" : I18n.get("nitrogenium.search.none");
			for (FormattedCharSequence line : font.split(Component.literal(msg), bodyW - 2 * S4)) {
				Ui.text(c, font, line, bodyX + S4, bodyY + S4, TEXT_DIM, false);
				break;
			}
		}
		c.disableScissor();

		float max = maxScroll();
		if (max > 0) {
			int trackX = bodyX + bodyW - 2;
			c.fill(trackX, bodyY + 2, trackX + 1, bodyY + bodyH - 2, BORDER_SOFT);
			float frac = bodyH / (float) contentHeight();
			int thumbH = Math.max(12, (int) ((bodyH - 4) * frac));
			int thumbY = bodyY + 2 + (int) ((bodyH - 4 - thumbH) * (scroll / max));
			c.fill(trackX - 1, thumbY, trackX + 1, thumbY + thumbH, alpha(ICE, 0xCC));
		}
		return tip;
	}

	private void drawConfirm(GuiGraphicsExtractor c, int mouseX, int mouseY) {
		int right = width - (compact ? S2 + 1 : M);
		int firstX = confirmButtons.isEmpty() ? right : confirmButtons.get(0).x;
		String q = fit(font, I18n.get("nitrogenium.reset.question"), firstX - S3 - bodyX);
		Ui.text(c, font, q, bodyX, footerY + (rowH - 8) / 2, AMBER, false);
		for (int i = 0; i < confirmButtons.size(); i++) {
			Btn b = confirmButtons.get(i);
			b.render(c, mouseX, mouseY);
			if (keyboardMode && i == confirmFocus) focusRing(c, b.x, b.y, b.w, b.h, 1f);
		}
	}

	private void drawInspector(GuiGraphicsExtractor c) {
		if (!sideInspector) return;
		Card card = hovered != null && hovered.control.kind() != OptionControl.Kind.HEADER ? hovered : selected;
		glass(c, insX, insY, insW, insH, PANEL, BORDER);
		int x = insX + S4;
		int w = insW - 2 * S4;
		if (card == null || card.control.kind() == OptionControl.Kind.HEADER) {
			int y = insY + S4;
			for (FormattedCharSequence line : font.split(Component.translatable("nitrogenium.inspector.empty"), w)) {
				Ui.text(c, font, line, x, y, TEXT_DIM, false);
				y += LINE;
			}
			drawKeyHints(c, x, insY + insH - S4, w);
			return;
		}
		OptionControl ctl = card.control;
		c.enableScissor(insX + 1, insY + 1, insX + insW - 1, insY + insH - 1);
		int y = insY + 7;
		Ui.text(c, font, fit(font, ctl.label().getString(), w), x, y, TEXT);
		y += 11;
		if (ctl.kind() != OptionControl.Kind.ACTION) {
			Ui.text(c, font, fit(font, ctl.valueText().getString(), w), x, y, ICE, false);
			y += 12;
		}
		y = drawImpact(c, ctl, x, y, w, 1f) + S2;
		int bottom = insY + insH - 6 - (compact ? 0 : 22);
		for (FormattedCharSequence line : font.split(ctl.description(), w)) {
			if (y + 9 > bottom - 12) break;
			Ui.text(c, font, line, x, y, TEXT_DIM, false);
			y += LINE;
		}
		y += S2;
		Component rec = ctl.pending()
				? Component.translatable("nitrogenium.status.pending")
				: Component.translatable("nitrogenium.inspector.tip", ctl.recommendation());
		int recColor = ctl.pending() ? AMBER : LIME;
		for (FormattedCharSequence line : font.split(rec, w)) {
			if (y + 9 > bottom) break;
			Ui.text(c, font, line, x, y, recColor, false);
			y += LINE;
		}
		c.disableScissor();
		drawKeyHints(c, x, insY + insH - S4, w);
	}

	/** Two short lines with the keyboard shortcuts at the bottom of the inspector. */
	private void drawKeyHints(GuiGraphicsExtractor c, int x, int bottom, int w) {
		if (compact) return;
		List<FormattedCharSequence> lines = font.split(Component.translatable("nitrogenium.keys.hint"), w);
		int n = Math.min(2, lines.size());
		int y = bottom - n * LINE;
		c.fill(x, y - 3, x + w, y - 2, BORDER_SOFT);
		for (int i = 0; i < n; i++) Ui.text(c, font, lines.get(i), x, y + i * LINE, TEXT_MUTED, false);
	}

	/**
	 * What the option costs or saves, as labelled rows with a three-step meter: FPS gain, which part
	 * of the device it relieves, battery saving. Returns the y below the rows.
	 */
	private int drawImpact(GuiGraphicsExtractor c, OptionControl ctl, int x, int y, int w, float a) {
		Impact imp = ctl.impact();
		int textX = x + 3 * 5 + S2 + 2;
		if (ctl.pending()) {
			String soon = I18n.get("nitrogenium.pill.soon");
			int tw = font.width(soon) + S3;
			tag(c, x, y, tw, 10, fade(alpha(AMBER, 0x26), a), fade(alpha(AMBER, 0x88), a));
			Ui.text(c, font, soon, x + 3, y + 1, fade(AMBER, a), false);
			y += 12;
		}
		if (imp.fps() != Impact.Level.NONE) {
			meter(c, x, y + 2, 3, imp.fps().ordinal(), fade(EMERALD, a));
			String s = I18n.get("nitrogenium.impact.fps", I18n.get("nitrogenium.impact.level." + imp.fps().name().toLowerCase(Locale.ROOT)));
			Ui.text(c, font, fit(font, s, w - (textX - x)), textX, y, fade(TEXT_DIM, a), false);
			y += LINE;
		}
		if (imp.target() != Impact.Target.NONE) {
			int col = switch (imp.target()) {
				case CPU -> VIOLET;
				case MEMORY -> AMBER;
				default -> CYAN;
			};
			c.fill(x, y + 2, x + 3 * 5 - 1, y + 7, fade(alpha(col, 0x99), a));
			String s = I18n.get("nitrogenium.impact.target", I18n.get("nitrogenium.impact.target." + imp.target().name().toLowerCase(Locale.ROOT)));
			Ui.text(c, font, fit(font, s, w - (textX - x)), textX, y, fade(TEXT_DIM, a), false);
			y += LINE;
		}
		if (imp.battery() != Impact.Level.NONE) {
			meter(c, x, y + 2, 3, imp.battery().ordinal(), fade(LIME, a));
			String s = I18n.get("nitrogenium.impact.battery", I18n.get("nitrogenium.impact.level." + imp.battery().name().toLowerCase(Locale.ROOT)));
			Ui.text(c, font, fit(font, s, w - (textX - x)), textX, y, fade(TEXT_DIM, a), false);
			y += LINE;
		}
		return y;
	}

	/** Number of impact rows {@link #drawImpact} draws, for the height of unfolded cards. */
	private static int impactRows(OptionControl ctl) {
		Impact imp = ctl.impact();
		int n = ctl.pending() ? 1 : 0;
		if (imp.fps() != Impact.Level.NONE) n++;
		if (imp.target() != Impact.Target.NONE) n++;
		if (imp.battery() != Impact.Level.NONE) n++;
		return n;
	}

	private void drawStatus(GuiGraphicsExtractor c) {
		boolean visible = status != null && System.currentTimeMillis() < statusUntil;
		statusAlpha = approach(statusAlpha, visible ? 1f : 0f, NORMAL, dt);
		if (status == null || statusAlpha < 0.02f) return;
		String s = fit(font, status.getString(), width - 2 * M - 16);
		int w = font.width(s) + 16;
		int x = (width - w) / 2;
		int y = footerY - 16 - (int) (4 * (1f - easeOutCubic(statusAlpha)));
		tag(c, x, y, w, 13, withAlpha(0xFF06281F, 0.92f * statusAlpha), withAlpha(EMERALD, 0.8f * statusAlpha));
		Ui.text(c, font, s, x + 8, y + 3, withAlpha(0xFF6EE7B7, statusAlpha), false);
	}

	/** Tooltip after a short hover; follows its owner, fades in and out over time. */
	private void drawTooltip(GuiGraphicsExtractor c, Object owner, Component text, int mx, int my) {
		if (owner != null && owner == tooltipOwner && !listPressed && sliderDrag == null) {
			tooltipHover += dt;
		} else {
			if (owner != null) {
				tooltipOwner = owner;
				tooltipText = text;
				tooltipHover = 0f;
			} else if (tooltipAlpha < 0.02f) {
				tooltipOwner = null;
			}
		}
		boolean show = owner != null && owner == tooltipOwner && tooltipHover >= TOOLTIP_DELAY;
		if (show) {
			tooltipX = mx;
			tooltipY = my;
		}
		tooltipAlpha = approach(tooltipAlpha, show ? 1f : 0f, show ? NORMAL : FAST, dt);
		if (tooltipText == null || tooltipAlpha < 0.02f) return;
		List<FormattedCharSequence> lines = font.split(tooltipText, Math.min(200, width - 3 * S4));
		tooltip(c, font, lines, tooltipX, tooltipY, width, height, tooltipAlpha);
	}

	// =============================================================================================
	// Components
	// =============================================================================================

	/** Section title of a search result group: the category the options below come from. */
	private record TabTitle(Tab tab) implements OptionControl {
		@Override
		public Kind kind() {
			return Kind.HEADER;
		}

		@Override
		public Component label() {
			return tab.title();
		}

		@Override
		public Component valueText() {
			return Component.empty();
		}

		@Override
		public Component description() {
			return Component.empty();
		}

		@Override
		public Component recommendation() {
			return Component.empty();
		}

		@Override
		public Impact impact() {
			return Impact.of(Impact.Level.NONE, Impact.Target.NONE, Impact.Level.NONE);
		}

		@Override
		public boolean pending() {
			return false;
		}
	}

	/** Hand-drawn button: sidebar category or footer action. */
	private final class Btn {
		final int x, y, w, h;
		final Component label;
		final Icons icon;
		final Runnable action;
		java.util.function.BooleanSupplier enabled = () -> true;
		Component tooltip;
		Tab tab;
		boolean side;
		boolean primary;
		boolean danger;
		int accent = CYAN;
		float hover, act, press;

		Btn(int x, int y, int w, int h, Component label, Icons icon, Runnable action) {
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

		boolean isEnabled() {
			return enabled.getAsBoolean();
		}

		boolean active() {
			return tab != null && tab == NitrogeniumOptionsScreen.this.tab && query.isEmpty();
		}

		/** Too narrow for the label: only the icon is shown (the tooltip carries the name). */
		boolean iconOnly() {
			if (side) return sideIcons;
			return icon != null && font.width(label.getString()) + 12 > w - 6;
		}

		void render(GuiGraphicsExtractor c, int mx, int my) {
			boolean on = isEnabled();
			hover = approach(hover, on && contains(mx, my) ? 1f : 0f, FAST, dt);
			act = approach(act, active() ? 1f : 0f, NORMAL, dt);
			if (side) {
				if (act > 0.01f || hover > 0.01f) {
					rounded(c, x, y, w, h, alpha(accent, (int) (0x2A * act + 0x14 * hover)));
				}
				if (act > 0.01f) c.fill(x, y + 2, x + 2, y + h - 2, withAlpha(accent, act));
				int col = lerpColor(lerpColor(TEXT_DIM, TEXT, hover), accent, act);
				int iconCol = lerpColor(alpha(accent, 0xB0), accent, Math.max(act, hover));
				int cy = y + (h - 9) / 2;
				if (sideIcons) {
					icon.draw(c, x + (w - 9) / 2, cy, iconCol);
				} else {
					icon.draw(c, x + 6, cy, iconCol);
					Ui.text(c, font, fit(font, label.getString(), w - 22), x + 19, cy + 1, col, false);
				}
				return;
			}
			if (!on) {
				rounded(c, x, y, w, h, alpha(SLATE_DARK, 0x90));
				outline(c, x, y, w, h, alpha(BORDER, 0x30));
			} else if (primary) {
				rounded(c, x, y, w, h, lerpColor(CYAN_DEEP, CYAN, hover));
				outline(c, x, y, w, h, BORDER_HI);
			} else {
				rounded(c, x, y, w, h, lerpColor(PANEL_RAISED, PANEL_HOVER, hover));
				outline(c, x, y, w, h, lerpColor(BORDER, danger ? ROSE : BORDER_HI, hover));
			}
			int textColor = !on ? TEXT_DISABLED : primary ? 0xFFFFFFFF
					: lerpColor(danger ? alpha(ROSE, 0xCC) : TEXT_DIM, danger ? ROSE : TEXT, hover);
			String s = label.getString();
			int textW = font.width(s);
			boolean iconOnly = iconOnly();
			boolean withIcon = icon != null && (iconOnly || textW + 12 <= w - 6);
			if (iconOnly) s = "";
			else if (!withIcon) s = fit(font, s, w - 6);
			int iconW = withIcon ? (s.isEmpty() ? 9 : 12) : 0;
			int contentW = iconW + font.width(s);
			int cx = x + (w - contentW) / 2;
			int cy = y + (h - 9) / 2;
			if (withIcon) {
				icon.draw(c, cx, cy, textColor);
				cx += iconW;
			}
			if (!s.isEmpty()) Ui.text(c, font, s, cx, cy + 1, textColor, false);
		}
	}

	/** One row in the scrolling list: a section title, a row of chips or an option card. */
	private final class Card {
		final OptionControl control;
		final Tab owner;
		float hover, knob = -1f, fill = -1f, select, expand, fold = -1f, focus, resetHover, thumb;
		boolean expanded;
		boolean folded, hidden;
		Card section;
		int children;
		int layoutY;
		private List<FormattedCharSequence> details;
		private int detailsWidth = -1;
		private int detailColor;

		Card(OptionControl control, Tab owner) {
			this.control = control;
			this.owner = owner;
		}

		OptionControl.Kind kind() {
			return control.kind();
		}

		int accent() {
			return TAB_COLORS[owner.ordinal()];
		}

		int x() {
			return bodyX + 3;
		}

		int y() {
			return bodyY + 3 + layoutY - Math.round(scroll);
		}

		int baseHeight() {
			return switch (kind()) {
				case HEADER -> headH;
				case CHOICE -> choiceH;
				default -> cardH;
			};
		}

		int height() {
			if (kind() == OptionControl.Kind.HEADER || expand <= 0.001f) return baseHeight();
			return baseHeight() + Math.round(detailHeight() * easeOutCubic(expand));
		}

		private List<FormattedCharSequence> details() {
			int w = colW - 2 * S4;
			if (details == null || detailsWidth != w) {
				detailsWidth = w;
				List<FormattedCharSequence> lines = new ArrayList<>(font.split(control.description(), w));
				Component tip = control.pending()
						? Component.translatable("nitrogenium.status.pending")
						: Component.translatable("nitrogenium.inspector.tip", control.recommendation());
				detailColor = lines.size();
				lines.addAll(font.split(tip, w));
				details = lines;
			}
			return details;
		}

		private int detailHeight() {
			return details().size() * LINE + impactRows(control) * LINE + S3 + S2;
		}

		int controlW() {
			return switch (kind()) {
				case TOGGLE -> 30;
				case SLIDER -> Math.max(56, Math.min(120, (int) (colW * 0.38f)));
				case CYCLE, ACTION -> Math.max(52, Math.min(116, (int) (colW * 0.34f)));
				default -> 0;
			};
		}

		int controlX() {
			return x() + colW - S4 - controlW();
		}

		/** Area of the small reset button shown when the value differs from the default. */
		int resetX() {
			return kind() == OptionControl.Kind.CHOICE ? x() + colW - S4 - 9 : controlX() - S3 - 9;
		}

		int resetY() {
			return kind() == OptionControl.Kind.CHOICE ? y() + 4 : y() + (cardH - 9) / 2;
		}

		boolean showsReset() {
			return kind() != OptionControl.Kind.HEADER && control.resettable() && !control.isDefault();
		}

		boolean inReset(double mx, double my) {
			if (!showsReset()) return false;
			int rx = resetX(), ry = resetY();
			return mx >= rx - 3 && mx < rx + 12 && my >= ry - 3 && my < ry + 12;
		}

		boolean inControl(double mx, double my) {
			int cx = controlX();
			return mx >= cx - 6 && mx < cx + controlW() + S4 && my >= y() && my < y() + cardH;
		}

		/** Chip under the pointer for CHOICE rows, or -1. */
		int chipAt(double mx, double my) {
			int n = control.choiceCount();
			if (n == 0) return -1;
			int chipH = choiceH - 22;
			int cy = y() + choiceH - chipH - 4;
			if (my < cy - 2 || my >= cy + chipH + 2) return -1;
			int x0 = x() + S3, w = colW - 2 * S3;
			int i = (int) ((mx - x0) * n / w);
			return i >= 0 && i < n ? i : -1;
		}

		double progressAt(double mx) {
			return Math.max(0, Math.min(1, (mx - controlX()) / (double) controlW()));
		}

		void animate(float dt, boolean isHovered) {
			hover = approach(hover, isHovered ? 1f : 0f, NORMAL, dt);
			select = approach(select, this == selected ? 1f : 0f, NORMAL, dt);
			focus = approach(focus, this == selected && keyboardMode ? 1f : 0f, FAST, dt);
			fold = fold < 0 ? (folded ? 1f : 0f) : approach(fold, folded ? 1f : 0f, 16f, dt);
			if (kind() == OptionControl.Kind.TOGGLE) {
				float target = control.isOn() ? 1f : 0f;
				knob = knob < 0 ? target : approach(knob, target, 16f, dt);
			} else if (kind() == OptionControl.Kind.SLIDER) {
				float target = (float) control.progress();
				fill = fill < 0 || sliderDrag == this ? target : approach(fill, target, FAST, dt);
				thumb = approach(thumb, sliderDrag == this || (isHovered && hover > 0.5f) ? 1f : 0f, FAST, dt);
			}
		}

		void render(GuiGraphicsExtractor c, int mx, int my) {
			int x = x();
			int y = y();
			boolean isHovered = hovered == this;
			animate(dt, isHovered);
			if (kind() == OptionControl.Kind.HEADER) {
				renderHeader(c, x, y);
				focusRing(c, x, y, colW, baseHeight(), focus);
				return;
			}

			int h = height();
			boolean pending = control.pending();
			int border = lerpColor(BORDER, BORDER_HI, Math.max(hover * 0.6f, Math.max(select * 0.7f, expand)));
			glass(c, x, y, colW, h, lerpColor(PANEL, PANEL_HOVER, hover), border);
			int accent = accent();
			if (select > 0.01f) c.fill(x + 1, y + 3, x + 3, y + baseHeight() - 3, withAlpha(accent, select));

			if (h > baseHeight() + 2) {
				List<FormattedCharSequence> lines = details();
				int ly = y + baseHeight() - 1;
				c.fill(x + S4, ly - 1, x + colW - S4, ly, BORDER_SOFT);
				float a = Math.min(1f, expand * 1.5f);
				int iy = drawImpact(c, control, x + S4, ly + S2, colW - 2 * S4, a);
				for (int i = 0; i < lines.size(); i++) {
					int lineY = iy + S1 + i * LINE;
					if (lineY + 9 > y + h) break;
					int color = i < detailColor ? TEXT_DIM : (pending ? AMBER : LIME);
					Ui.text(c, font, lines.get(i), x + S4, lineY, withAlpha(color, a), false);
				}
			}

			if (kind() == OptionControl.Kind.CHOICE) {
				renderChoice(c, x, y, mx, my, accent);
			} else {
				int textRight = (showsReset() ? resetX() - S2 : controlX() - S3);
				int textMax = textRight - x - S4;
				int labelY = compact ? y + (cardH - 8) / 2 : y + 6;
				String label = fit(font, control.label().getString(), textMax);
				Ui.text(c, font, label, x + S4, labelY, pending ? TEXT_DIM : TEXT, false);
				if (!compact && expand < 0.5f) {
					String summary = firstLine(control.description());
					if (!summary.isEmpty()) {
						Ui.text(c, font, fit(font, summary, textMax), x + S4, y + 17,
								withAlpha(TEXT_MUTED, 1f - expand * 2f), false);
					}
				}
				switch (kind()) {
					case TOGGLE -> renderToggle(c, y, mx, my);
					case SLIDER -> renderSlider(c, y);
					case CYCLE -> renderCycle(c, y, mx, my);
					case ACTION -> renderAction(c, y, mx, my);
					default -> {
					}
				}
			}
			renderReset(c, mx, my);
			focusRing(c, x, y, colW, h, focus);
		}

		private void renderReset(GuiGraphicsExtractor c, int mx, int my) {
			boolean show = showsReset();
			resetHover = approach(resetHover, show && inReset(mx, my) ? 1f : 0f, FAST, dt);
			if (!show) return;
			int rx = resetX(), ry = resetY();
			if (resetHover > 0.01f) rounded(c, rx - 2, ry - 2, 13, 13, withAlpha(SLATE_DARK, resetHover));
			Icons.RESET.draw(c, rx, ry, lerpColor(alpha(ICE, 0x99), ICE, Math.max(resetHover, select * 0.5f)));
		}

		private void renderHeader(GuiGraphicsExtractor c, int x, int y) {
			int accent = accent();
			int col = lerpColor(accent, 0xFFFFFFFF, hover * 0.3f);
			int cy = y + (headH - 8) / 2;
			boolean foldable = query.isEmpty();
			if (foldable) {
				// chevron: down when open, right when folded (rotation follows the fold animation)
				if (fold < 0.5f) {
					for (int i = 0; i < 4; i++) c.fill(x + 2 + i, cy + 2 + i, x + 9 - i, cy + 3 + i, col);
				} else {
					for (int i = 0; i < 4; i++) c.fill(x + 3 + i, cy + i, x + 4 + i, cy + 7 - i, col);
				}
			} else {
				TAB_ICONS[owner.ordinal()].draw(c, x, cy - 1, col);
			}
			String count = Integer.toString(children);
			int cw = font.width(count);
			String title = fit(font, control.label().getString(), colW - 13 - cw - 3 * S3);
			Ui.text(c, font, title, x + 13, cy, col, false);
			int tx = x + 13 + font.width(title) + S3;
			Ui.text(c, font, count, tx, cy, alpha(accent, 0x99), false);
			int lx = tx + cw + S3;
			if (lx < x + colW) c.fillGradient(lx, cy + 4, x + colW, cy + 5, alpha(accent, 0x55), 0x00000000);
		}

		private void renderChoice(GuiGraphicsExtractor c, int x, int y, int mx, int my, int accent) {
			String label = control.label().getString();
			int titleMax = colW - 2 * S4 - (showsReset() ? 14 : 0);
			String shown = fit(font, label, titleMax);
			Ui.text(c, font, shown, x + S4, y + 5, TEXT, false);
			String st = firstLine(statusOf(control.description()));
			int lw = font.width(shown);
			if (!st.isEmpty() && lw + 40 < titleMax) {
				String fitSt = fit(font, st, titleMax - lw - S4);
				int sx = x + S4 + titleMax - font.width(fitSt);
				Ui.text(c, font, fitSt, sx, y + 5, TEXT_MUTED, false);
			}
			int n = control.choiceCount();
			int idx = control.choiceIndex();
			int chipH = choiceH - 22;
			int x0 = x + S3, w = colW - 2 * S3, cy = y + choiceH - chipH - 4, gap = 3;
			for (int i = 0; i < n; i++) {
				int cx = x0 + i * w / n;
				int cw = (i + 1) * w / n - i * w / n - gap;
				boolean on = i == idx;
				boolean over = mx >= cx && mx < cx + cw && my >= cy && my < cy + chipH;
				if (on) {
					rounded(c, cx, cy, cw, chipH, alpha(accent, 0xD8));
					outline(c, cx, cy, cw, chipH, lerpColor(accent, 0xFFFFFFFF, 0.35f));
				} else {
					rounded(c, cx, cy, cw, chipH, over ? PANEL_HOVER : SLATE_DARK);
					outline(c, cx, cy, cw, chipH, over ? alpha(accent, 0xAA) : BORDER);
				}
				String t = fit(font, control.choiceLabel(i).getString(), cw - 4);
				Ui.text(c, font, t, cx + (cw - font.width(t)) / 2, cy + (chipH - 8) / 2,
						on ? TEXT_ON_ACCENT : TEXT, false);
			}
		}

		private void renderToggle(GuiGraphicsExtractor c, int y, int mx, int my) {
			int w = 24;
			int h = 12;
			int tx = controlX() + (controlW() - w) / 2;
			int ty = y + (cardH - h) / 2;
			boolean over = inControl(mx, my);
			rounded(c, tx, ty, w, h, lerpColor(SLATE_DARK, CYAN_DEEP, knob));
			outline(c, tx, ty, w, h, lerpColor(over ? alpha(BORDER_HI, 0xAA) : BORDER, BORDER_HI, knob));
			int kx = tx + 2 + Math.round(knob * (w - 12));
			rounded(c, kx, ty + 2, 8, 8, lerpColor(0xFFCBD5E1, 0xFFF8FAFC, knob));
		}

		private void renderSlider(GuiGraphicsExtractor c, int y) {
			int sx = controlX();
			int sw = controlW();
			String value = fit(font, control.valueText().getString(), sw);
			int valueY = compact ? y + 2 : y + 5;
			Ui.text(c, font, value, sx + sw - font.width(value), valueY, sliderDrag == this ? ICE : TEXT_DIM, false);
			int ty = compact ? y + cardH - 7 : y + 19;
			rounded(c, sx, ty, sw, 4, SLATE_DARK);
			int fw = Math.max(2, Math.round(fill * sw));
			c.fill(sx + 1, ty + 1, sx + fw, ty + 3, CYAN);
			int thumbX = sx + fw;
			int tw = 5 + Math.round(thumb * 2);
			rounded(c, thumbX - tw / 2 - 1, ty - 4, tw + 2, 12, 0xCC06121C);
			rounded(c, thumbX - tw / 2, ty - 3, tw, 10, 0xFFF8FAFC);
		}

		private void renderAction(GuiGraphicsExtractor c, int y, int mx, int my) {
			int cx = controlX();
			int cw = controlW();
			int bh = Math.min(16, cardH - 6);
			int cy = y + (cardH - bh) / 2;
			boolean over = inControl(mx, my);
			rounded(c, cx, cy, cw, bh, over ? 0xFF1E3A52 : 0xFF17304A);
			outline(c, cx, cy, cw, bh, over ? CYAN : BORDER_HI);
			String v = fit(font, control.valueText().getString(), cw - S4);
			Ui.text(c, font, v, cx + (cw - font.width(v)) / 2, cy + (bh - 8) / 2, ICE, false);
		}

		private void renderCycle(GuiGraphicsExtractor c, int y, int mx, int my) {
			int cx = controlX();
			int cw = controlW();
			int bh = Math.min(16, cardH - 6);
			int cy = y + (cardH - bh) / 2;
			boolean over = inControl(mx, my);
			rounded(c, cx, cy, cw, bh, over ? PANEL_HOVER : SLATE_DARK);
			outline(c, cx, cy, cw, bh, over ? BORDER_HI : BORDER);
			int ty = cy + (bh - 8) / 2;
			Ui.text(c, font, "‹", cx + 4, ty, TEXT_MUTED, false);
			Ui.text(c, font, "›", cx + cw - 7, ty, TEXT_MUTED, false);
			String v = fit(font, control.valueText().getString(), cw - 22);
			Ui.text(c, font, v, cx + (cw - font.width(v)) / 2, ty, ICE, false);
		}
	}

	/** First line of a (possibly multi-line) text. */
	private static String firstLine(Component t) {
		String s = t.getString();
		int nl = s.indexOf('\n');
		return nl >= 0 ? s.substring(0, nl) : s;
	}

	/** The live status appended after the description's first line break, if any. */
	private static Component statusOf(Component description) {
		String s = description.getString();
		int nl = s.indexOf('\n');
		return nl >= 0 ? Component.literal(s.substring(nl + 1)) : Component.empty();
	}
}
