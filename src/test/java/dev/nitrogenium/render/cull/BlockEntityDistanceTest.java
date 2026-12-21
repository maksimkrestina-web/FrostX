package dev.nitrogenium.render.cull;

import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockEntityDistanceTest {
	@Test
	void sameResultAsVanillaCheck() {
		double[][] cameras = {{0, 0, 0}, {63.4, 10, -2}, {-64.6, 0.5, 0.5}, {100, 100, 100}, {32.5, 64.5, 32.5}};
		int[][] blocks = {{0, 0, 0}, {63, 10, -2}, {-65, 0, 0}, {40, 70, 40}, {64, 0, 0}, {-64, 0, 0}};
		for (int distance : new int[]{16, 64, 256}) {
			for (double[] c : cameras) {
				for (int[] b : blocks) {
					boolean vanilla = new Vec3(b[0] + 0.5, b[1] + 0.5, b[2] + 0.5).closerThan(new Vec3(c[0], c[1], c[2]), distance);
					assertEquals(vanilla, BlockEntityDistance.inRange(b[0], b[1], b[2], c[0], c[1], c[2], distance));
				}
			}
		}
	}

	@Test
	void detectsOverrides() {
		assertFalse(BlockEntityDistance.overrides(DefaultRenderer.class));
		assertTrue(BlockEntityDistance.overrides(OwnCheckRenderer.class));
		assertTrue(BlockEntityDistance.overrides(SubOfOwnCheck.class));
		assertTrue(BlockEntityDistance.overrides(ViaInterface.class));
	}

	static class DefaultRenderer implements BlockEntityRenderer<BlockEntity, BlockEntityRenderState> {
		@Override
		public BlockEntityRenderState createRenderState() {
			return null;
		}

		@Override
		public void submit(BlockEntityRenderState state, PoseStack matrices, SubmitNodeCollector queue, CameraRenderState camera) {
		}
	}

	static class OwnCheckRenderer extends DefaultRenderer {
		@Override
		public boolean shouldRender(BlockEntity be, Vec3 pos) {
			return true;
		}
	}

	static class SubOfOwnCheck extends OwnCheckRenderer {
	}

	interface FarRenderer extends BlockEntityRenderer<BlockEntity, BlockEntityRenderState> {
		@Override
		default boolean shouldRender(BlockEntity be, Vec3 pos) {
			return true;
		}
	}

	static class ViaInterface extends DefaultRenderer implements FarRenderer {
		@Override
		public boolean shouldRender(BlockEntity be, Vec3 pos) {
			return FarRenderer.super.shouldRender(be, pos);
		}
	}
}
