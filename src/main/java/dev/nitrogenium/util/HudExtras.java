package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;

import java.util.Locale;

/** "What am I looking at" panel and the equipment durability panel. */
public final class HudExtras {
	private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
			EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};
	private static Block iconBlock;
	private static ItemStack iconStack = ItemStack.EMPTY;

	private HudExtras() {
	}

	public static void render(DrawContext c, RenderTickCounter tickCounter) {
		MinecraftClient client = MinecraftClient.getInstance();
		if (client.options.hudHidden || client.world == null || client.player == null) return;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		if (cfg.lookAtHud) renderLookAt(c, client);
		if (cfg.durabilityHud) renderDurability(c, client);
		if (cfg.effectsHud) renderEffects(c, client);
		if (cfg.foodInfo) renderFood(c, client);
		if (cfg.minimap || cfg.waypoints) dev.nitrogenium.util.map.Minimap.render(c, client);
	}

	/**
	 * Saturation (hidden in vanilla) right of the hotbar, and what the held food would add:
	 * "+4 / +2.4" (hunger points / saturation).
	 */
	private static void renderFood(DrawContext c, MinecraftClient client) {
		if (client.interactionManager == null || !client.interactionManager.hasStatusBars()) return;
		TextRenderer tr = client.textRenderer;
		var hunger = client.player.getHungerManager();
		int x = c.getScaledWindowWidth() / 2 + 96;
		int y = c.getScaledWindowHeight() - 19;
		float saturation = hunger.getSaturationLevel();
		if (satText == null || Float.floatToIntBits(saturation) != Float.floatToIntBits(satValue)) {
			satValue = saturation;
			satText = Text.literal(String.format(Locale.ROOT, "\u2726 %.1f", saturation)).formatted(Formatting.GOLD);
		}
		c.drawText(tr, satText, x, y, 0xFFFFFFFF, true);
		ItemStack held = client.player.getMainHandStack();
		var food = held.get(net.minecraft.component.DataComponentTypes.FOOD);
		if (food == null) food = client.player.getOffHandStack().get(net.minecraft.component.DataComponentTypes.FOOD);
		if (food != null) {
			if (gainText == null || food.nutrition() != gainNutrition || Float.floatToIntBits(food.saturation()) != Float.floatToIntBits(gainSaturation)) {
				gainNutrition = food.nutrition();
				gainSaturation = food.saturation();
				gainText = Text.literal(String.format(Locale.ROOT, "+%d / +%.1f", gainNutrition, gainSaturation))
						.formatted(Formatting.GREEN);
			}
			c.drawText(tr, gainText, x, y + 10, 0xFFFFFFFF, true);
		}
	}

	// food texts, formatted only when the values change (String.format every frame was pure garbage)
	private static float satValue = Float.NaN, gainSaturation = Float.NaN;
	private static int gainNutrition = -1;
	private static Text satText, gainText;

	// effect rows, reused every frame (no lists or boxed colors per frame)
	private static final java.util.ArrayList<Text> EFFECT_NAMES = new java.util.ArrayList<>();
	private static final java.util.ArrayList<Text> EFFECT_TIMES = new java.util.ArrayList<>();
	private static int[] effectColors = new int[8];

	private static final String[] ROMAN = {"", " II", " III", " IV", " V", " VI", " VII", " VIII", " IX", " X"};

	// effect rows are rebuilt four times per second (timers show whole seconds) or when the set changes
	private static long effectsBuilt;
	private static int effectsCount = -1, effectsWidth = 40;
	private static final java.util.ArrayList<Integer> EFFECT_TIME_W = new java.util.ArrayList<>();

	/** Status effects with their remaining time (vanilla shows only icons). */
	private static void renderEffects(DrawContext c, MinecraftClient client) {
		TextRenderer tr = client.textRenderer;
		java.util.Collection<net.minecraft.entity.effect.StatusEffectInstance> effects = client.player.getStatusEffects();
		if (effects.isEmpty() && !HudLayout.editing) return;
		long now = System.currentTimeMillis();
		java.util.ArrayList<Text> names = EFFECT_NAMES;
		java.util.ArrayList<Text> times = EFFECT_TIMES;
		if (effects.size() != effectsCount || now - effectsBuilt >= 250L) {
			effectsBuilt = now;
			effectsCount = effects.size();
			buildEffects(client, tr, effects);
		}
		int w = effectsWidth;
		drawEffects(c, tr, names, times, w);
	}

	private static void buildEffects(MinecraftClient client, TextRenderer tr,
			java.util.Collection<net.minecraft.entity.effect.StatusEffectInstance> effects) {
		float tickRate = client.world.getTickManager().getTickRate();
		java.util.ArrayList<Text> names = EFFECT_NAMES;
		java.util.ArrayList<Text> times = EFFECT_TIMES;
		names.clear();
		times.clear();
		EFFECT_TIME_W.clear();
		int w = 40;
		for (net.minecraft.entity.effect.StatusEffectInstance e : effects) {
			if (!e.shouldShowIcon()) continue;
			var type = e.getEffectType().value();
			int amp = e.getAmplifier();
			Text name = Text.empty().append(type.getName()).append(amp > 0 && amp < ROMAN.length ? ROMAN[amp] : amp > 0 ? " " + (amp + 1) : "");
			Text time = net.minecraft.entity.effect.StatusEffectUtil.getDurationText(e, 1.0f, tickRate);
			int idx = names.size();
			if (idx == effectColors.length) effectColors = java.util.Arrays.copyOf(effectColors, idx * 2);
			effectColors[idx] = type.isBeneficial() ? 0xFF7CE38B : 0xFFFF7A7A;
			names.add(name);
			times.add(time);
			int tw = tr.getWidth(time);
			EFFECT_TIME_W.add(tw);
			w = Math.max(w, tr.getWidth(name) + tw + 16);
		}
		effectsWidth = w;
	}

	private static void drawEffects(DrawContext c, TextRenderer tr, java.util.ArrayList<Text> names, java.util.ArrayList<Text> times, int w) {
		if (names.isEmpty() && !HudLayout.editing) return;
		int rows = Math.max(1, names.size());
		int h = rows * 11 + 4;
		int ph = HudLayout.scaled(h);
		int defX = 2;
		int defY = c.getScaledWindowHeight() / 2 - ph / 2;
		HudLayout.begin(c, HudLayout.Panel.EFFECTS, defX, defY, w, h);
		CryoTheme.glass(c, 0, 0, w, h, HudLayout.bg(0x8C0B1017), HudLayout.border(CryoTheme.BORDER));
		if (names.isEmpty()) {
			c.drawText(tr, Text.translatable("nitrogenium.editor.sample_effects"), 4, 3, 0xFFB0BEC5, true);
		}
		for (int i = 0; i < names.size(); i++) {
			int y = 3 + i * 11;
			c.drawText(tr, names.get(i), 4, y, effectColors[i], true);
			c.drawText(tr, times.get(i), w - 4 - EFFECT_TIME_W.get(i), y, 0xFFE0F2FE, true);
		}
		HudLayout.end(c);
	}

	/** How many of the held item the inventory holds in total; arrows for a bow or crossbow. */
	private static int heldTotal(MinecraftClient client, ItemStack held) {
		var inv = client.player.getInventory();
		boolean ranged = held.isOf(net.minecraft.item.Items.BOW) || held.isOf(net.minecraft.item.Items.CROSSBOW);
		int total = 0;
		for (int i = 0; i < inv.size(); i++) {
			ItemStack s = inv.getStack(i);
			if (s.isEmpty()) continue;
			if (ranged ? s.isIn(net.minecraft.registry.tag.ItemTags.ARROWS) : ItemStack.areItemsAndComponentsEqual(s, held)) total += s.getCount();
		}
		return total;
	}

	private static ItemStack ammoIcon = ItemStack.EMPTY;

	// Look-at panel text, laid out only when the target (or its health) changes, not every frame.
	// Entities are remembered by id, never by reference: a static Entity kept its whole ClientWorld
	// (chunks, entities) alive after leaving the world.
	private static final Object ENTITY_KEY = new Object();
	private static Object lookKey;
	private static int lookEntityId = Integer.MIN_VALUE;
	private static float lookHealth = Float.NaN, lookMaxHealth = Float.NaN;
	private static OrderedText lookTitle, lookDetail;
	private static int lookTitleW, lookDetailW;

	private static void renderLookAt(DrawContext c, MinecraftClient client) {
		HitResult hit = client.crosshairTarget;
		ItemStack icon = ItemStack.EMPTY;
		TextRenderer tr = client.textRenderer;
		if (hit == null || hit.getType() == HitResult.Type.MISS) {
			if (!HudLayout.editing) return;
			if (lookKey != HudExtras.class) setLook(tr, HudExtras.class, Integer.MIN_VALUE, Text.translatable("nitrogenium.editor.sample_look_at"), null, false);
		} else if (hit instanceof BlockHitResult bhr) {
			BlockState state = client.world.getBlockState(bhr.getBlockPos());
			if (state.isAir()) return;
			Block block = state.getBlock();
			if (lookKey != block) setLook(tr, block, Integer.MIN_VALUE, block.getName(), null, false);
			if (block != iconBlock) {
				iconBlock = block;
				iconStack = new ItemStack(block.asItem());
			}
			icon = iconStack;
		} else if (hit instanceof EntityHitResult ehr) {
			Entity e = ehr.getEntity();
			int id = e.getId();
			boolean same = lookKey == ENTITY_KEY && lookEntityId == id;
			if (e instanceof LivingEntity living) {
				float hp = living.getHealth(), max = living.getMaxHealth();
				if (!same || hp != lookHealth || max != lookMaxHealth) {
					setLook(tr, ENTITY_KEY, id, e.getDisplayName(), Text.literal(String.format(Locale.ROOT, "\u2764 %.1f / %.0f", hp, max))
							.formatted(Formatting.RED), true);
					lookHealth = hp;
					lookMaxHealth = max;
				}
			} else if (!same) {
				setLook(tr, ENTITY_KEY, id, e.getDisplayName(), null, false);
			}
		} else {
			return;
		}
		boolean hasIcon = !icon.isEmpty();
		OrderedText detail = lookDetail;
		int textW = Math.max(lookTitleW, detail == null ? 0 : lookDetailW);
		int w = textW + 10 + (hasIcon ? 20 : 0);
		int h = hasIcon || detail != null ? 22 : 14;
		int pw = HudLayout.scaled(w);
		int defX = (c.getScaledWindowWidth() - pw) / 2;
		int below = HudLayout.bottomOfTopPanel(HudLayout.Panel.TELEMETRY, defX, defX + pw);
		int defY = below > 0 ? below + 3 : 3;
		HudLayout.begin(c, HudLayout.Panel.LOOK_AT, defX, defY, w, h);
		CryoTheme.glass(c, 0, 0, w, h, HudLayout.bg(0xA60B1017), HudLayout.border(CryoTheme.BORDER));
		int tx = 5;
		if (hasIcon) {
			c.drawItem(icon, 3, (h - 16) / 2);
			tx += 20;
		}
		if (detail == null) {
			c.drawText(tr, lookTitle, tx, (h - 8) / 2, 0xFFFFFFFF, true);
		} else {
			c.drawText(tr, lookTitle, tx, 3, 0xFFFFFFFF, true);
			c.drawText(tr, detail, tx, 12, 0xFFFFFFFF, true);
		}
		HudLayout.end(c);
	}

	private static void setLook(TextRenderer tr, Object key, int entityId, Text title, Text detail, boolean living) {
		if (!living) {
			lookHealth = Float.NaN;
			lookMaxHealth = Float.NaN;
		}
		lookKey = key;
		lookEntityId = entityId;
		lookTitle = title.asOrderedText();
		lookTitleW = tr.getWidth(lookTitle);
		lookDetail = detail == null ? null : detail.asOrderedText();
		lookDetailW = lookDetail == null ? 0 : tr.getWidth(lookDetail);
	}

	/** Leaving the world: forget everything that was laid out for it. */
	public static void reset() {
		lookKey = null;
		lookEntityId = Integer.MIN_VALUE;
		lookHealth = Float.NaN;
		lookMaxHealth = Float.NaN;
		lookTitle = null;
		lookDetail = null;
		iconBlock = null;
		iconStack = ItemStack.EMPTY;
		satText = null;
		gainText = null;
		EFFECT_NAMES.clear();
		EFFECT_TIMES.clear();
		EFFECT_TIME_W.clear();
		effectsCount = -1;
		java.util.Arrays.fill(DURABILITY_TEXT, null);
		java.util.Arrays.fill(DURABILITY_VALUE, Integer.MIN_VALUE);
	}

	// durability numbers: a string per row, made only when the number changes
	private static final String[] DURABILITY_TEXT = new String[8];
	private static final int[] DURABILITY_VALUE = new int[8];

	static {
		java.util.Arrays.fill(DURABILITY_VALUE, Integer.MIN_VALUE);
	}

	private static String number(int row, int value) {
		if (DURABILITY_VALUE[row] != value || DURABILITY_TEXT[row] == null) {
			DURABILITY_VALUE[row] = value;
			DURABILITY_TEXT[row] = Integer.toString(value);
		}
		return DURABILITY_TEXT[row];
	}

	private static void renderDurability(DrawContext c, MinecraftClient client) {
		TextRenderer tr = client.textRenderer;
		int rows = 0;
		for (EquipmentSlot slot : SLOTS) {
			if (client.player.getEquippedStack(slot).isDamageable()) rows++;
		}
		ItemStack held = client.player.getMainHandStack();
		boolean ranged = held.isOf(net.minecraft.item.Items.BOW) || held.isOf(net.minecraft.item.Items.CROSSBOW);
		boolean countRow = ranged || (!held.isEmpty() && held.isStackable());
		if (countRow) rows++;
		int rowH = 17;
		int w = 60;
		int h = Math.max(1, rows) * rowH + 3;
		if (rows == 0 && !HudLayout.editing) return;
		int pw = HudLayout.scaled(w);
		int ph = HudLayout.scaled(h);
		int defX = c.getScaledWindowWidth() - pw - 2;
		int defY = c.getScaledWindowHeight() / 2 - ph / 2;
		HudLayout.begin(c, HudLayout.Panel.DURABILITY, defX, defY, w, h);
		CryoTheme.glass(c, 0, 0, w, h, HudLayout.bg(0x8C0B1017), HudLayout.border(CryoTheme.BORDER));
		if (rows == 0) {
			c.drawText(tr, Text.translatable("nitrogenium.editor.sample_durability"), 4, 6, 0xFFB0BEC5, true);
		}
		int y = 2;
		for (EquipmentSlot slot : SLOTS) {
			ItemStack stack = client.player.getEquippedStack(slot);
			if (!stack.isDamageable()) continue;
			int max = stack.getMaxDamage();
			int left = max - stack.getDamage();
			float f = max > 0 ? (float) left / max : 1f;
			int color = f > 0.5f ? 0xFF7CE38B : f > 0.2f ? 0xFFF2C14E : 0xFFFF5A5A;
			c.drawItem(stack, 2, y);
			c.drawText(tr, number(Math.min(6, slot.ordinal()), left), 21, y + 4, color, true);
			y += rowH;
		}
		if (countRow) {
			if (ranged) {
				if (ammoIcon.isEmpty()) ammoIcon = new ItemStack(net.minecraft.item.Items.ARROW);
				c.drawItem(ammoIcon, 2, y);
			} else {
				c.drawItem(held, 2, y);
			}
			int total = heldTotal(client, held);
			c.drawText(tr, number(7, total), 21, y + 4, total > 0 ? 0xFFE0F2FE : 0xFFFF5A5A, true);
		}
		HudLayout.end(c);
	}
}
