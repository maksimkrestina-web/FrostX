package dev.frostx.gui;

import dev.frostx.FrostX;
import dev.frostx.config.FrostXConfig;
import dev.frostx.config.Preset;
import dev.frostx.core.detect.EnvironmentDetector;
import dev.frostx.core.detect.EnvironmentInfo;
import dev.frostx.cpu.threading.ThreadBudget;
import dev.frostx.governor.PerformanceGovernor;
import dev.frostx.gui.OptionPages.Tab;
import dev.frostx.gui.option.OptionEntry;
import dev.frostx.mixin.client.MinecraftClientInvoker;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.option.VideoOptionsScreen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.SimpleOption;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * FrostX video settings: diagnostics header, presets, five tabs, paged two-column body and an
 * Apply / Undo / Reset / Vanilla / Done footer. Built only from plain buttons and sliders so it
 * works the same with touch, the launchers' virtual mouse and a real mouse.
 * <p>
 * Changes apply instantly (like vanilla). Undo restores the values from when the screen was
 * opened, Reset restores FrostX defaults, Apply writes both config files to disk.
 */
public final class FrostXOptionsScreen extends Screen {
	private static final int ROW_HEIGHT = 24;
	private static final int BUTTON_HEIGHT = 20;
	private static final int GAP = 4;
	private static final int PRESETS_Y = 36;
	private static final int TABS_Y = 60;
	private static final int BODY_TOP = 86;
	private static Tab lastTab = Tab.GENERAL;

	private final Screen parent;
	private final FrostXConfig configAtOpen;
	private final List<SimpleOption<?>> vanillaOptions;
	private final List<Object> vanillaAtOpen = new ArrayList<>();
	private int mipmapsApplied;
	private int anisotropyApplied;
	private Object filteringApplied;

	private Tab tab;
	private int page;
	private int pageCount = 1;
	private Text status;
	private long statusUntil;
	private String titleLine = "";
	private String diagLine1 = "";
	private String diagLine2 = "";
	private int bodyLeft;
	private int bodyRight;
	private int bodyBottom;

	public FrostXOptionsScreen(Screen parent) {
		super(Text.translatable("frostx.options.title"));
		this.parent = parent;
		MinecraftClient mc = MinecraftClient.getInstance();
		PerformanceGovernor.get().restoreBaseline(mc);

		this.tab = lastTab;
		this.configAtOpen = FrostXConfig.get().copy();
		GameOptions options = mc.options;
		this.vanillaOptions = OptionPages.allVanilla(options);
		for (SimpleOption<?> option : vanillaOptions) {
			vanillaAtOpen.add(option.getValue());
		}
		this.mipmapsApplied = options.getMipmapLevels().getValue();
		this.anisotropyApplied = options.getMaxAnisotropy().getValue();
		this.filteringApplied = options.getTextureFiltering().getValue();
	}

	// ------------------------------------------------------------------------------------------
	// Layout
	// ------------------------------------------------------------------------------------------

	@Override
	protected void init() {
		buildHeaderText();
		initPresets();
		initTabs();
		initBody();
		initFooter();
	}

	private void buildHeaderText() {
		EnvironmentInfo env = EnvironmentDetector.get();
		String version = FabricLoader.getInstance().getModContainer(FrostX.MOD_ID)
				.map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("");
		titleLine = FrostX.NAME + " " + version;
		String ram = env.deviceRamMb() > 0 ? env.heapMaxMb() + " / " + env.deviceRamMb() + " MB" : env.heapMaxMb() + " MB";
		diagLine1 = I18n.translate("frostx.diag.line1", env.launcher().displayName(), env.gpuLabel(),
				env.backend().displayName());
		diagLine2 = I18n.translate("frostx.diag.line2", ram, env.soc(),
				ThreadBudget.workerThreads(FrostXConfig.get(), env), PerformanceGovernor.get().level());
		int max = width - 16;
		diagLine1 = textRenderer.trimToWidth(diagLine1, max);
		diagLine2 = textRenderer.trimToWidth(diagLine2, max);
	}

	private void initPresets() {
		Preset[] presets = Preset.values();
		int w = Math.min(110, (width - 20 - (presets.length - 1) * GAP) / presets.length);
		int total = presets.length * w + (presets.length - 1) * GAP;
		int x = (width - total) / 2;
		String active = FrostXConfig.get().lastPreset;
		for (Preset preset : presets) {
			Text label = preset.name().equals(active)
					? Text.translatable(preset.translationKey()).formatted(Formatting.AQUA, Formatting.UNDERLINE)
					: Text.translatable(preset.translationKey());
			addDrawableChild(ButtonWidget.builder(label, b -> applyPreset(preset))
					.dimensions(x, PRESETS_Y, w, BUTTON_HEIGHT)
					.tooltip(Tooltip.of(Text.translatable(preset.translationKey() + ".desc")))
					.build());
			x += w + GAP;
		}
	}

	private void initTabs() {
		Tab[] tabs = Tab.values();
		int w = Math.min(96, (width - 20 - (tabs.length - 1) * GAP) / tabs.length);
		int total = tabs.length * w + (tabs.length - 1) * GAP;
		int x = (width - total) / 2;
		for (Tab t : tabs) {
			ButtonWidget button = ButtonWidget.builder(t.title(), b -> {
						tab = t;
						page = 0;
						clearAndInit();
					})
					.dimensions(x, TABS_Y, w, BUTTON_HEIGHT)
					.build();
			button.active = t != tab;
			addDrawableChild(button);
			x += w + GAP;
		}
	}

	private void initBody() {
		List<OptionEntry> entries = OptionPages.entries(tab);
		int footerY = height - 26;
		bodyBottom = footerY - 14;
		int columns = width >= 330 ? 2 : 1;
		int colWidth = Math.min(200, (width - 20 - (columns - 1) * 8) / columns);
		int bodyWidth = columns * colWidth + (columns - 1) * 8;
		bodyLeft = (width - bodyWidth) / 2;
		bodyRight = bodyLeft + bodyWidth;

		int rows = Math.max(1, (bodyBottom - BODY_TOP) / ROW_HEIGHT);
		int perPage = rows * columns;
		pageCount = Math.max(1, (entries.size() + perPage - 1) / perPage);
		page = Math.max(0, Math.min(page, pageCount - 1));

		int first = page * perPage;
		int last = Math.min(entries.size(), first + perPage);
		for (int i = first; i < last; i++) {
			int slot = i - first;
			int col = slot % columns;
			int row = slot / columns;
			int x = bodyLeft + col * (colWidth + 8);
			int y = BODY_TOP + row * ROW_HEIGHT;
			addDrawableChild(entries.get(i).createWidget(x, y, colWidth));
		}
	}

	private void initFooter() {
		int y = height - 26;
		int arrow = 20;
		int mid = Math.min(64, (width - 10 - 2 * arrow - 6 * GAP) / 5);
		int total = 2 * arrow + 5 * mid + 6 * GAP;
		int x = (width - total) / 2;

		ButtonWidget prev = ButtonWidget.builder(Text.literal("<"), b -> {
			page--;
			clearAndInit();
		}).dimensions(x, y, arrow, BUTTON_HEIGHT).build();
		prev.active = page > 0;
		addDrawableChild(prev);
		x += arrow + GAP;

		addDrawableChild(ButtonWidget.builder(Text.translatable("frostx.button.apply"), b -> apply())
				.dimensions(x, y, mid, BUTTON_HEIGHT)
				.tooltip(Tooltip.of(Text.translatable("frostx.button.apply.desc"))).build());
		x += mid + GAP;
		addDrawableChild(ButtonWidget.builder(Text.translatable("frostx.button.undo"), b -> undo())
				.dimensions(x, y, mid, BUTTON_HEIGHT)
				.tooltip(Tooltip.of(Text.translatable("frostx.button.undo.desc"))).build());
		x += mid + GAP;
		addDrawableChild(ButtonWidget.builder(Text.translatable("frostx.button.reset"), b -> reset())
				.dimensions(x, y, mid, BUTTON_HEIGHT)
				.tooltip(Tooltip.of(Text.translatable("frostx.button.reset.desc"))).build());
		x += mid + GAP;
		addDrawableChild(ButtonWidget.builder(Text.translatable("frostx.button.vanilla"), b -> openVanilla())
				.dimensions(x, y, mid, BUTTON_HEIGHT)
				.tooltip(Tooltip.of(Text.translatable("frostx.button.vanilla.desc"))).build());
		x += mid + GAP;
		addDrawableChild(ButtonWidget.builder(Text.translatable("gui.done"), b -> close())
				.dimensions(x, y, mid, BUTTON_HEIGHT).build());
		x += mid + GAP;

		ButtonWidget next = ButtonWidget.builder(Text.literal(">"), b -> {
			page++;
			clearAndInit();
		}).dimensions(x, y, arrow, BUTTON_HEIGHT).build();
		next.active = page < pageCount - 1;
		addDrawableChild(next);
	}

	// ------------------------------------------------------------------------------------------
	// Actions
	// ------------------------------------------------------------------------------------------

	private void applyPreset(Preset preset) {
		preset.apply(FrostXConfig.get(), client.options);
		showStatus(Text.translatable("frostx.status.preset", Text.translatable(preset.translationKey())));
		clearAndInit();
	}

	private void apply() {
		persist();
		showStatus(Text.translatable("frostx.status.saved"));
	}

	private void undo() {
		FrostXConfig.set(configAtOpen.copy());
		for (int i = 0; i < vanillaOptions.size(); i++) {
			restore(vanillaOptions.get(i), vanillaAtOpen.get(i));
		}
		showStatus(Text.translatable("frostx.status.undone"));
		clearAndInit();
	}

	private void reset() {
		FrostXConfig defaults = new FrostXConfig();
		defaults.sanitize();
		FrostXConfig.set(defaults);
		showStatus(Text.translatable("frostx.status.reset"));
		clearAndInit();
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
		statusUntil = System.currentTimeMillis() + 2500L;
	}

	/** Writes options.txt and frostx.json, and reloads textures if mipmap/filtering changed. */
	private void persist() {
		GameOptions options = client.options;
		options.write();
		FrostXConfig.save();

		int mipmaps = options.getMipmapLevels().getValue();
		int anisotropy = options.getMaxAnisotropy().getValue();
		Object filtering = options.getTextureFiltering().getValue();
		if (mipmaps != mipmapsApplied || anisotropy != anisotropyApplied || !Objects.equals(filtering, filteringApplied)) {
			MinecraftClientInvoker invoker = (MinecraftClientInvoker) client;
			invoker.frostx$setMipmapLevels(mipmaps);
			invoker.frostx$reloadResourcesConcurrently();
			mipmapsApplied = mipmaps;
			anisotropyApplied = anisotropy;
			filteringApplied = filtering;
		}
	}

	@Override
	public void close() {
		client.setScreen(parent);
	}

	@Override
	public void removed() {
		lastTab = tab;
		persist();
	}

	// ------------------------------------------------------------------------------------------
	// Rendering
	// ------------------------------------------------------------------------------------------

	@Override
	public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
		super.renderBackground(context, mouseX, mouseY, delta);
		// header and body panels (drawn under the widgets)
		context.fill(0, 0, width, PRESETS_Y - 3, 0x66000000);
		context.fill(bodyLeft - 6, BODY_TOP - 4, bodyRight + 6, bodyBottom + 2, 0x55000000);
		context.fill(bodyLeft - 6, BODY_TOP - 4, bodyRight + 6, BODY_TOP - 3, 0xFF5FB4E6);
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		super.render(context, mouseX, mouseY, delta);
		context.drawCenteredTextWithShadow(textRenderer, titleLine, width / 2, 4, 0xFF8FD8FF);
		context.drawCenteredTextWithShadow(textRenderer, diagLine1, width / 2, 15, 0xFFDDE6EE);
		context.drawCenteredTextWithShadow(textRenderer, diagLine2, width / 2, 25, 0xFFA8B4C0);

		int infoY = bodyBottom + 4;
		if (status != null && System.currentTimeMillis() < statusUntil) {
			context.drawCenteredTextWithShadow(textRenderer, status, width / 2, infoY, 0xFF7CFC9A);
		} else if (pageCount > 1) {
			context.drawCenteredTextWithShadow(textRenderer,
					Text.translatable("frostx.page", page + 1, pageCount), width / 2, infoY, 0xFFA8B4C0);
		}
	}
}
