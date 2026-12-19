package dev.nitrogenium.render.cull;

import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.state.BlockEntityRenderState;
import net.minecraft.client.render.command.OrderedRenderCommandQueue;
import net.minecraft.client.render.state.CameraRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Vec3d;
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
					boolean vanilla = new Vec3d(b[0] + 0.5, b[1] + 0.5, b[2] + 0.5).isInRange(new Vec3d(c[0], c[1], c[2]), distance);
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
		public void render(BlockEntityRenderState state, MatrixStack matrices, OrderedRenderCommandQueue queue, CameraRenderState camera) {
		}
	}

	static class OwnCheckRenderer extends DefaultRenderer {
		@Override
		public boolean isInRenderDistance(BlockEntity be, Vec3d pos) {
			return true;
		}
	}

	static class SubOfOwnCheck extends OwnCheckRenderer {
	}

	interface FarRenderer extends BlockEntityRenderer<BlockEntity, BlockEntityRenderState> {
		@Override
		default boolean isInRenderDistance(BlockEntity be, Vec3d pos) {
			return true;
		}
	}

	static class ViaInterface extends DefaultRenderer implements FarRenderer {
		@Override
		public boolean isInRenderDistance(BlockEntity be, Vec3d pos) {
			return FarRenderer.super.isInRenderDistance(be, pos);
		}
	}
}
