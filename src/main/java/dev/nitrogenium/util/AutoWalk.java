package dev.nitrogenium.util;

import com.mojang.blaze3d.platform.InputConstants;
import dev.nitrogenium.config.NitrogeniumConfig;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.lwjgl.glfw.GLFW;

/**
 * Auto-walk: one key keeps walking forward until it, the forward or the back key is pressed again.
 * It also stops by itself before a deep drop or lava and when the player is hurt.
 */
public final class AutoWalk {
	private static KeyMapping key;
	private static boolean on;

	private AutoWalk() {
	}

	public static void register(KeyMapping.Category category) {
		key = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.nitrogenium.auto_walk", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, category));
	}

	/** The forward key was held by us in the last tick: if it is up now, the player pressed and released it. */
	private static boolean held;

	public static void onTick(Minecraft client) {
		if (key == null) return;
		while (key.consumeClick()) {
			if (on) stop(client, "nitrogenium.auto_walk.off");
			else {
				on = true;
				held = false;
				Ui.overlay(client, Component.translatable("nitrogenium.auto_walk.on"));
			}
		}
		if (!on) return;
		var p = client.player;
		if (p == null) {
			on = held = false;
			client.options.keyUp.setDown(false);
			return;
		}
		if (!Ui.noScreen(client)) {
			held = false; // an open screen releases every key
			return;
		}
		if (client.options.keyDown.isDown() || held && !client.options.keyUp.isDown()) {
			stop(client, "nitrogenium.auto_walk.off");
			return;
		}
		if (NitrogeniumConfig.get().autoWalkStop) {
			if (p.hurtTime > 0) {
				stop(client, "nitrogenium.auto_walk.hurt");
				return;
			}
			if (hazardAhead(p)) {
				stop(client, "nitrogenium.auto_walk.hazard");
				return;
			}
		}
		client.options.keyUp.setDown(true);
		held = true;
	}

	private static void stop(Minecraft client, String message) {
		on = held = false;
		client.options.keyUp.setDown(false);
		Ui.overlay(client, Component.translatable(message));
	}

	/** True while auto-walk is on. */
	public static boolean active() {
		return on;
	}

	/** Lava or a drop of more than three blocks within the next two steps. */
	private static boolean hazardAhead(Player p) {
		if (p.getAbilities().flying || p.isFallFlying() || p.isInWater() || p.isPassenger() || !p.onGround()) return false;
		Level level = p.level();
		double yaw = Math.toRadians(p.getYRot());
		for (double d = 0.8; d <= 1.7; d += 0.8) {
			BlockPos feet = BlockPos.containing(p.getX() - Math.sin(yaw) * d, p.getY() + 0.5, p.getZ() + Math.cos(yaw) * d);
			if (!open(level, feet)) return false; // a step up or a wall: no way down here
			BlockPos.MutableBlockPos q = feet.mutable();
			boolean floor = false;
			for (int i = 0; i <= 4 && !floor; i++) {
				var fluid = level.getFluidState(q);
				if (fluid.is(FluidTags.LAVA)) return true;
				floor = fluid.is(FluidTags.WATER) || !open(level, q);
				q.move(0, -1, 0);
			}
			if (!floor) return true;
		}
		return false;
	}

	private static boolean open(Level level, BlockPos pos) {
		return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
	}
}
