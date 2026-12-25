package dev.nitrogenium.util;

import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.hud.HudLayout;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/** "What am I looking at" panel and the equipment durability panel. */
public final class HudExtras {
	private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
			EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};
	private static Block iconBlock;
	private static ItemStack iconStack = ItemStack.EMPTY;

	private HudExtras() {
	}

	public static void render(GuiGraphics c, DeltaTracker tickCounter) {
		Minecraft client = Minecraft.getInstance();
		if (client.options.hideGui || client.level == null || client.player == null) return;
		NitrogeniumConfig cfg = NitrogeniumConfig.get();
		dev.nitrogenium.egg.Eggs.render(c, client);
		DangerAlerts.render(c);
		if (cfg.compassBar) dev.nitrogenium.util.hud.CompassBar.render(c, client);
		String zoom = Zoom.levelText();
		if (zoom != null) Ui.text(c, client.font, zoom, (c.guiWidth() - client.font.width(zoom)) / 2, c.guiHeight() / 2 + 14, 0xFFE0F2FE, true);
		if (cfg.lookAtHud) renderLookAt(c, client);
		if (cfg.durabilityHud) renderDurability(c, client);
		if (cfg.effectsHud) renderEffects(c, client);
		if (cfg.foodInfo) renderFood(c, client);
		if (cfg.pickupLog) dev.nitrogenium.util.hud.PickupLog.render(c, client);
		if (cfg.flightHud) dev.nitrogenium.util.hud.FlightPanel.render(c, client);
		if (cfg.minimap || cfg.waypoints) dev.nitrogenium.util.map.Minimap.render(c, client);
		dev.nitrogenium.bench.Benchmark.render(c, client); // above every panel
	}

	/**
	 * Saturation (hidden in vanilla) right of the hotbar, and what the held food would add:
	 * "+4 / +2.4" (hunger points / saturation).
	 */
	private static void renderFood(GuiGraphics c, Minecraft client) {
		if (client.gameMode == null || !client.gameMode.canHurtPlayer()) return;
		Font tr = client.font;
		var hunger = client.player.getFoodData();
		int x = c.guiWidth() / 2 + 96;
		int y = c.guiHeight() - 19;
		float saturation = hunger.getSaturationLevel();
		if (satText == null || Float.floatToIntBits(saturation) != Float.floatToIntBits(satValue)) {
			satValue = saturation;
			satText = Component.literal(String.format(Locale.ROOT, "\u2726 %.1f", saturation)).withStyle(ChatFormatting.GOLD);
		}
		c.drawString(tr, satText, x, y, 0xFFFFFFFF, true);
		ItemStack held = client.player.getMainHandItem();
		var food = held.get(net.minecraft.core.component.DataComponents.FOOD);
		if (food == null) food = client.player.getOffhandItem().get(net.minecraft.core.component.DataComponents.FOOD);
		if (food != null) {
			if (gainText == null || food.nutrition() != gainNutrition || Float.floatToIntBits(food.saturation()) != Float.floatToIntBits(gainSaturation)) {
				gainNutrition = food.nutrition();
				gainSaturation = food.saturation();
				gainText = Component.literal(String.format(Locale.ROOT, "+%d / +%.1f", gainNutrition, gainSaturation))
						.withStyle(ChatFormatting.GREEN);
			}
			c.drawString(tr, gainText, x, y + 10, 0xFFFFFFFF, true);
		}
	}

	// food texts, formatted only when the values change (String.format every frame was pure garbage)
	private static float satValue = Float.NaN, gainSaturation = Float.NaN;
	private static int gainNutrition = -1;
	private static Component satText, gainText;

	// effect rows, reused every frame (no lists or boxed colors per frame)
	private static final java.util.ArrayList<Component> EFFECT_NAMES = new java.util.ArrayList<>();
	private static final java.util.ArrayList<Component> EFFECT_TIMES = new java.util.ArrayList<>();
	private static int[] effectColors = new int[8], effectTimeColors = new int[8];

	private static final String[] ROMAN = {"", " II", " III", " IV", " V", " VI", " VII", " VIII", " IX", " X"};

	// effect rows are rebuilt four times per second (timers show whole seconds) or when the set changes
	private static long effectsBuilt;
	private static int effectsCount = -1, effectsWidth = 40;
	private static final java.util.ArrayList<Integer> EFFECT_TIME_W = new java.util.ArrayList<>();

	/** Status effects with their remaining time (vanilla shows only icons). */
	private static void renderEffects(GuiGraphics c, Minecraft client) {
		Font tr = client.font;
		java.util.Collection<net.minecraft.world.effect.MobEffectInstance> effects = client.player.getActiveEffects();
		if (effects.isEmpty() && !HudLayout.editing) return;
		long now = System.currentTimeMillis();
		java.util.ArrayList<Component> names = EFFECT_NAMES;
		java.util.ArrayList<Component> times = EFFECT_TIMES;
		if (effects.size() != effectsCount || now - effectsBuilt >= 250L) {
			effectsBuilt = now;
			effectsCount = effects.size();
			buildEffects(client, tr, effects);
		}
		int w = effectsWidth;
		drawEffects(c, tr, names, times, w);
	}

	private static void buildEffects(Minecraft client, Font tr,
			java.util.Collection<net.minecraft.world.effect.MobEffectInstance> effects) {
		float tickRate = client.level.tickRateManager().tickrate();
		java.util.ArrayList<Component> names = EFFECT_NAMES;
		java.util.ArrayList<Component> times = EFFECT_TIMES;
		names.clear();
		times.clear();
		EFFECT_TIME_W.clear();
		int w = 40;
		// what runs out first stands on top
		java.util.ArrayList<net.minecraft.world.effect.MobEffectInstance> order = new java.util.ArrayList<>(effects);
		order.sort(java.util.Comparator.comparingInt(e -> e.isInfiniteDuration() ? Integer.MAX_VALUE : e.getDuration()));
		for (net.minecraft.world.effect.MobEffectInstance e : order) {
			if (!e.showIcon()) continue;
			var type = e.getEffect().value();
			int amp = e.getAmplifier();
			Component name = Component.empty().append(type.getDisplayName()).append(amp > 0 && amp < ROMAN.length ? ROMAN[amp] : amp > 0 ? " " + (amp + 1) : "");
			Component time = net.minecraft.world.effect.MobEffectUtil.formatDuration(e, 1.0f, tickRate);
			int idx = names.size();
			if (idx == effectColors.length) {
				effectColors = java.util.Arrays.copyOf(effectColors, idx * 2);
				effectTimeColors = java.util.Arrays.copyOf(effectTimeColors, idx * 2);
			}
			effectTimeColors[idx] = !e.isInfiniteDuration() && e.getDuration() < 200 ? 0xFFF2C14E : 0xFFE0F2FE;
			effectColors[idx] = type.isBeneficial() ? 0xFF7CE38B : 0xFFFF7A7A;
			names.add(name);
			times.add(time);
			int tw = tr.width(time);
			EFFECT_TIME_W.add(tw);
			w = Math.max(w, tr.width(name) + tw + 16);
		}
		effectsWidth = w;
	}

	private static void drawEffects(GuiGraphics c, Font tr, java.util.ArrayList<Component> names, java.util.ArrayList<Component> times, int w) {
		if (names.isEmpty() && !HudLayout.editing) return;
		int rows = Math.max(1, names.size());
		int h = rows * 11 + 4;
		int ph = HudLayout.scaled(h);
		int defX = 2;
		int defY = c.guiHeight() / 2 - ph / 2;
		HudLayout.begin(c, HudLayout.Panel.EFFECTS, defX, defY, w, h);
		CryoTheme.glass(c, 0, 0, w, h, HudLayout.bg(0x8C0B1017), HudLayout.border(CryoTheme.BORDER));
		if (names.isEmpty()) {
			c.drawString(tr, Component.translatable("nitrogenium.editor.sample_effects"), 4, 3, 0xFFB0BEC5, true);
		}
		for (int i = 0; i < names.size(); i++) {
			int y = 3 + i * 11;
			c.drawString(tr, names.get(i), 4, y, effectColors[i], true);
			c.drawString(tr, times.get(i), w - 4 - EFFECT_TIME_W.get(i), y, effectTimeColors[i], true);
		}
		HudLayout.end(c);
	}

	/** How many of the held item the inventory holds in total; arrows for a bow or crossbow. */
	private static int heldTotal(Minecraft client, ItemStack held) {
		if (client.player.tickCount == totalTick && held == totalFor) return total;
		totalTick = client.player.tickCount;
		totalFor = held;
		return total = countHeld(client, held);
	}

	// counted once per tick, not every frame
	private static int totalTick = -1, total;
	private static ItemStack totalFor = ItemStack.EMPTY;

	private static int countHeld(Minecraft client, ItemStack held) {
		var inv = client.player.getInventory();
		boolean ranged = held.is(net.minecraft.world.item.Items.BOW) || held.is(net.minecraft.world.item.Items.CROSSBOW);
		int total = 0;
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack s = inv.getItem(i);
			if (s.isEmpty()) continue;
			if (ranged ? s.is(net.minecraft.tags.ItemTags.ARROWS) : ItemStack.isSameItemSameComponents(s, held)) total += s.getCount();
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
	private static FormattedCharSequence lookTitle, lookDetail;
	private static int lookTitleW, lookDetailW;

	private static void renderLookAt(GuiGraphics c, Minecraft client) {
		HitResult hit = client.hitResult;
		ItemStack icon = ItemStack.EMPTY;
		Font tr = client.font;
		if (hit == null || hit.getType() == HitResult.Type.MISS) {
			if (!HudLayout.editing) return;
			if (lookKey != HudExtras.class) setLook(tr, HudExtras.class, Integer.MIN_VALUE, Component.translatable("nitrogenium.editor.sample_look_at"), null, false);
		} else if (hit instanceof BlockHitResult bhr) {
			BlockState state = client.level.getBlockState(bhr.getBlockPos());
			if (state.isAir()) return;
			Block block = state.getBlock();
			// 0 = no tool needed, 1 = the held item gets the drop, 2 = it does not
			int tool = !state.requiresCorrectToolForDrops() || client.player.getAbilities().instabuild ? 0 : client.player.hasCorrectToolForDrops(state) ? 1 : 2;
			if (lookKey != state || lookTool != tool) {
				setLook(tr, state, Integer.MIN_VALUE, block.getName(), blockDetail(state, tool), false);
				lookTool = tool;
			}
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
					setLook(tr, ENTITY_KEY, id, e.getDisplayName(), Component.literal(String.format(Locale.ROOT, "\u2764 %.1f / %.0f", hp, max))
							.withStyle(ChatFormatting.RED), true);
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
		FormattedCharSequence detail = lookDetail;
		int textW = Math.max(lookTitleW, detail == null ? 0 : lookDetailW);
		int w = textW + 10 + (hasIcon ? 20 : 0);
		int h = hasIcon || detail != null ? 22 : 14;
		int pw = HudLayout.scaled(w);
		int defX = (c.guiWidth() - pw) / 2;
		int below = Math.max(HudLayout.bottomOfTopPanel(HudLayout.Panel.TELEMETRY, defX, defX + pw), HudLayout.bottomOfTopPanel(HudLayout.Panel.COMPASS, defX, defX + pw));
		int defY = below > 0 ? below + 9 : 3;
		HudLayout.begin(c, HudLayout.Panel.LOOK_AT, defX, defY, w, h);
		CryoTheme.glass(c, 0, 0, w, h, HudLayout.bg(0xA60B1017), HudLayout.border(CryoTheme.BORDER));
		int tx = 5;
		if (hasIcon) {
			c.renderItem(icon, 3, (h - 16) / 2);
			tx += 20;
		}
		if (detail == null) {
			c.drawString(tr, lookTitle, tx, (h - 8) / 2, 0xFFFFFFFF, true);
		} else {
			c.drawString(tr, lookTitle, tx, 3, 0xFFFFFFFF, true);
			c.drawString(tr, detail, tx, 12, 0xFFFFFFFF, true);
		}
		HudLayout.end(c);
	}

	private static int lookTool;

	/** Second line for a block: how far a crop has grown, honey, or whether the held tool gets the drop. */
	private static Component blockDetail(BlockState state, int tool) {
		Block b = state.getBlock();
		boolean crop = b instanceof net.minecraft.world.level.block.CropBlock || b instanceof net.minecraft.world.level.block.NetherWartBlock
				|| b instanceof net.minecraft.world.level.block.CocoaBlock || b instanceof net.minecraft.world.level.block.StemBlock
				|| b instanceof net.minecraft.world.level.block.SweetBerryBushBlock;
		boolean hive = b instanceof net.minecraft.world.level.block.BeehiveBlock;
		if (crop || hive) {
			for (var p : state.getProperties()) {
				if (!(p instanceof net.minecraft.world.level.block.state.properties.IntegerProperty ip)) continue;
				if (!p.getName().equals(crop ? "age" : "honey_level")) continue;
				int v = state.getValue(ip), max = java.util.Collections.max(ip.getPossibleValues());
				if (hive) return Component.translatable("nitrogenium.look.honey", v, max).withStyle(v == max ? ChatFormatting.GREEN : ChatFormatting.GRAY);
				return v == max ? Component.translatable("nitrogenium.look.ripe").withStyle(ChatFormatting.GREEN)
						: Component.translatable("nitrogenium.look.growth", v * 100 / max).withStyle(ChatFormatting.YELLOW);
			}
		}
		if (tool == 0) return null;
		return tool == 1 ? Component.translatable("nitrogenium.look.tool_ok").withStyle(ChatFormatting.GREEN)
				: Component.translatable("nitrogenium.look.tool_wrong").withStyle(ChatFormatting.RED);
	}

	private static void setLook(Font tr, Object key, int entityId, Component title, Component detail, boolean living) {
		if (!living) {
			lookHealth = Float.NaN;
			lookMaxHealth = Float.NaN;
		}
		lookKey = key;
		lookEntityId = entityId;
		lookTitle = title.getVisualOrderText();
		lookTitleW = tr.width(lookTitle);
		lookDetail = detail == null ? null : detail.getVisualOrderText();
		lookDetailW = lookDetail == null ? 0 : tr.width(lookDetail);
	}

	/** Leaving the world: forget everything that was laid out for it. */
	public static void reset() {
		lookKey = null;
		totalTick = -1;
		totalFor = ItemStack.EMPTY;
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

	private static void renderDurability(GuiGraphics c, Minecraft client) {
		Font tr = client.font;
		int rows = 0;
		for (EquipmentSlot slot : SLOTS) {
			if (client.player.getItemBySlot(slot).isDamageableItem()) rows++;
		}
		ItemStack held = client.player.getMainHandItem();
		boolean ranged = held.is(net.minecraft.world.item.Items.BOW) || held.is(net.minecraft.world.item.Items.CROSSBOW);
		boolean countRow = ranged || (!held.isEmpty() && held.isStackable());
		if (countRow) rows++;
		int rowH = 17;
		int w = 60;
		int h = Math.max(1, rows) * rowH + 3;
		if (rows == 0 && !HudLayout.editing) return;
		int pw = HudLayout.scaled(w);
		int ph = HudLayout.scaled(h);
		int defX = c.guiWidth() - pw - 2;
		int defY = c.guiHeight() / 2 - ph / 2;
		HudLayout.begin(c, HudLayout.Panel.DURABILITY, defX, defY, w, h);
		CryoTheme.glass(c, 0, 0, w, h, HudLayout.bg(0x8C0B1017), HudLayout.border(CryoTheme.BORDER));
		if (rows == 0) {
			c.drawString(tr, Component.translatable("nitrogenium.editor.sample_durability"), 4, 6, 0xFFB0BEC5, true);
		}
		int y = 2;
		for (EquipmentSlot slot : SLOTS) {
			ItemStack stack = client.player.getItemBySlot(slot);
			if (!stack.isDamageableItem()) continue;
			int max = stack.getMaxDamage();
			int left = max - stack.getDamageValue();
			float f = max > 0 ? (float) left / max : 1f;
			int color = f > 0.5f ? 0xFF7CE38B : f > 0.2f ? 0xFFF2C14E : 0xFFFF5A5A;
			c.renderItem(stack, 2, y);
			c.drawString(tr, number(Math.min(6, slot.ordinal()), left), 21, y + 4, color, true);
			y += rowH;
		}
		if (countRow) {
			if (ranged) {
				if (ammoIcon.isEmpty()) ammoIcon = new ItemStack(net.minecraft.world.item.Items.ARROW);
				c.renderItem(ammoIcon, 2, y);
			} else {
				c.renderItem(held, 2, y);
			}
			int total = heldTotal(client, held);
			c.drawString(tr, number(7, total), 21, y + 4, total > 0 ? 0xFFE0F2FE : 0xFFFF5A5A, true);
		}
		HudLayout.end(c);
	}
}
