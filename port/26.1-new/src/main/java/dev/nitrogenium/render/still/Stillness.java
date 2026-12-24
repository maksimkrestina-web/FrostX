package dev.nitrogenium.render.still;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.blockentity.BedRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.ChestRenderer;
import net.minecraft.client.renderer.blockentity.CopperGolemStatueBlockRenderer;
import net.minecraft.client.renderer.blockentity.DecoratedPotRenderer;
import net.minecraft.client.renderer.blockentity.HangingSignRenderer;
import net.minecraft.client.renderer.blockentity.LecternRenderer;
import net.minecraft.client.renderer.blockentity.ShulkerBoxRenderer;
import net.minecraft.client.renderer.blockentity.SkullBlockRenderer;
import net.minecraft.client.renderer.blockentity.StandingSignRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.AbstractSkullBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.SkullBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.DecoratedPotBlockEntity;
import net.minecraft.world.level.block.entity.LidBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;

/** When a thing of the game stands still, and whether it looks the same as before. */
final class Stillness {
	private Stillness() {
	}

	/** Whether the mod knows what makes it move. Only with the game's own renderers. */
	static boolean known(BlockEntity be, BlockEntityRenderer<?, ?> renderer) {
		Class<?> r = renderer.getClass();
		if (be instanceof LidBlockEntity) return r == ChestRenderer.class;
		if (be instanceof SignBlockEntity) return r == StandingSignRenderer.class || r == HangingSignRenderer.class;
		if (be instanceof ShulkerBoxBlockEntity) return r == ShulkerBoxRenderer.class;
		// the skin of a player's head arrives some time later
		if (be instanceof SkullBlockEntity) return r == SkullBlockRenderer.class && be.getBlockState().getBlock() instanceof AbstractSkullBlock b && b.getType() != SkullBlock.Types.PLAYER;
		if (be instanceof DecoratedPotBlockEntity) return r == DecoratedPotRenderer.class;
		return r == BedRenderer.class || r == LecternRenderer.class || r == CopperGolemStatueBlockRenderer.class;
	}

	static boolean resting(BlockEntity be, float partial) {
		if (be instanceof LidBlockEntity lid) return lid.getOpenNess(partial) == 0f;
		if (be instanceof ShulkerBoxBlockEntity box) return box.getProgress(partial) == 0f;
		if (be instanceof SkullBlockEntity skull) return skull.getAnimation(partial) == 0f;
		if (be instanceof DecoratedPotBlockEntity pot) return pot.lastWobbleStyle == null || pot.getLevel() == null || pot.getLevel().getGameTime() - pot.wobbleStartedAtTick > pot.lastWobbleStyle.duration;
		return true;
	}

	/** Remembers what it is made from. */
	static void note(BlockEntity be, Still still) {
		BlockState state = be.getBlockState();
		if (be instanceof SignBlockEntity sign) {
			still.first = sign.getFrontText();
			still.second = sign.getBackText();
			still.detail = detail(sign);
		} else if (state.hasProperty(ChestBlock.TYPE)) {
			if (state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) still.other = be.getLevel().getBlockEntity(be.getBlockPos().relative(ChestBlock.getConnectedDirection(state)));
		} else if (state.getBlock() instanceof BedBlock) {
			still.other = be.getLevel().getBlockEntity(be.getBlockPos().relative(BedBlock.getConnectedDirection(state)));
		}
		still.state = state;
		still.light = light(be);
		still.otherLight = still.other == null ? 0 : light(still.other);
	}

	private static int light(BlockEntity be) {
		return LevelRenderer.getLightCoords(be.getLevel(), be.getBlockPos());
	}

	/**
	 * Whether what was made still shows the thing. Block and light are looked at only after the chunk was built anew: that is
	 * what the game does when one of them changes.
	 */
	static boolean unchanged(BlockEntity be, Still still, float partial) {
		if (still.doubtful) {
			if (be.getBlockState() != still.state || light(be) != still.light || still.other != null && (still.other.isRemoved() || light(still.other) != still.otherLight)) return false;
			still.doubtful = false;
		}
		if (be instanceof SignBlockEntity sign) return sign.getFrontText() == still.first && sign.getBackText() == still.second && still.detail == detail(sign);
		return resting(be, partial) && (still.other == null || resting(still.other, partial));
	}

	/** Glowing letters have an edge when they are near. */
	private static boolean detail(SignBlockEntity sign) {
		Minecraft client = Minecraft.getInstance();
		boolean filtered = client.isTextFilteringEnabled();
		if (!sign.getFrontText().hasGlowingText() && !sign.getBackText().hasGlowingText()) return filtered;
		boolean near = client.player != null && client.options.getCameraType().isFirstPerson() && client.player.isScoping();
		Entity eye = client.getCameraEntity();
		return filtered != (near || eye != null && eye.distanceToSqr(Vec3.atCenterOf(sign.getBlockPos())) < 256.0);
	}
}
