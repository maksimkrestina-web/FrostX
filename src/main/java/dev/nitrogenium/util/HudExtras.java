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
	}

	// Look-at panel text, laid out only when the target (or its health) changes, not every frame.
	private static Object lookKey;
	private static float lookHealth = Float.NaN, lookMaxHealth = Float.NaN;
	private static OrderedText lookTitle, lookDetail;
	private static int lookTitleW, lookDetailW;

	private static void renderLookAt(DrawContext c, MinecraftClient client) {
		HitResult hit = client.crosshairTarget;
		ItemStack icon = ItemStack.EMPTY;
		TextRenderer tr = client.textRenderer;
		if (hit == null || hit.getType() == HitResult.Type.MISS) {
			if (!HudLayout.editing) return;
			if (lookKey != HudExtras.class) setLook(tr, HudExtras.class, Text.translatable("nitrogenium.editor.sample_look_at"), null);
		} else if (hit instanceof BlockHitResult bhr) {
			BlockState state = client.world.getBlockState(bhr.getBlockPos());
			if (state.isAir()) return;
			Block block = state.getBlock();
			if (lookKey != block) setLook(tr, block, block.getName(), null);
			if (block != iconBlock) {
				iconBlock = block;
				iconStack = new ItemStack(block.asItem());
			}
			icon = iconStack;
		} else if (hit instanceof EntityHitResult ehr) {
			Entity e = ehr.getEntity();
			if (e instanceof LivingEntity living) {
				float hp = living.getHealth(), max = living.getMaxHealth();
				if (lookKey != e || hp != lookHealth || max != lookMaxHealth) {
					lookHealth = hp;
					lookMaxHealth = max;
					setLook(tr, e, e.getDisplayName(), Text.literal(String.format(Locale.ROOT, "\u2764 %.1f / %.0f", hp, max))
							.formatted(Formatting.RED));
				}
			} else if (lookKey != e) {
				setLook(tr, e, e.getDisplayName(), null);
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

	private static void setLook(TextRenderer tr, Object key, Text title, Text detail) {
		if (!(key instanceof LivingEntity)) {
			lookHealth = Float.NaN;
			lookMaxHealth = Float.NaN;
		}
		lookKey = key;
		lookTitle = title.asOrderedText();
		lookTitleW = tr.getWidth(lookTitle);
		lookDetail = detail == null ? null : detail.asOrderedText();
		lookDetailW = lookDetail == null ? 0 : tr.getWidth(lookDetail);
	}

	private static void renderDurability(DrawContext c, MinecraftClient client) {
		TextRenderer tr = client.textRenderer;
		int rows = 0;
		for (EquipmentSlot slot : SLOTS) {
			if (client.player.getEquippedStack(slot).isDamageable()) rows++;
		}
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
			c.drawText(tr, Integer.toString(left), 21, y + 4, color, true);
			y += rowH;
		}
		HudLayout.end(c);
	}
}
