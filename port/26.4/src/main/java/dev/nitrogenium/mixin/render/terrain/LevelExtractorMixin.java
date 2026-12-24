package dev.nitrogenium.mixin.render.terrain;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nitrogenium.cull.Hidden;
import dev.nitrogenium.terrain.Terrain;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugFact;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.SortedSet;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** What the game finds out about the world before it draws it. See {@link LevelRendererMixin}. */
@Mixin(LevelExtractor.class)
public abstract class LevelExtractorMixin {
	@Shadow
	@Final
	private Minecraft minecraft;
	@Shadow
	@Final
	private LevelRenderer levelRenderer;
	@Shadow
	private @Nullable ClientLevel level;

	@Shadow
	public abstract void allChanged();

	@Inject(method = "extract", at = @At("HEAD"))
	private void nitrogenium$settings(CallbackInfo ci) {
		if (level != null && Terrain.outdated(levelRenderer.viewArea() == null)) allChanged();
	}

	/** The first thing that needs to know what is in the picture. */
	@Inject(method = "extractVisibleEntities", at = @At("HEAD"))
	private void nitrogenium$look(Camera camera, Frustum frustum, DeltaTracker time, LevelRenderState state, CallbackInfo ci) {
		if (!Terrain.active()) return;
		Terrain.look(camera, frustum, !minecraft.smartCull || minecraft.player.isSpectator() && level.getBlockState(camera.blockPosition()).isSolidRender());
	}

	@Inject(method = "extractVisibleBlockEntities", at = @At("HEAD"))
	private void nitrogenium$blockEntities(Camera camera, float partial, LevelRenderState state, CallbackInfo ci) {
		if (!Terrain.active()) return;
		Vec3 at = camera.position();
		var broken = level.destructionProgress();
		BlockEntityRenderDispatcher dispatcher = levelRenderer.blockEntityRenderDispatcher();
		Terrain.blockEntities(at, partial, broken, e -> {
			ModelFeatureRenderer.CrumblingOverlay cracks = null;
			if (!broken.isEmpty()) {
				BlockPos pos = e.getBlockPos();
				SortedSet<BlockDestructionProgress> progress = broken.get(pos.asLong());
				if (progress != null && !progress.isEmpty()) {
					PoseStack pose = new PoseStack();
					pose.translate(pos.getX() - at.x, pos.getY() - at.y, pos.getZ() - at.z);
					cracks = new ModelFeatureRenderer.CrumblingOverlay(progress.last().getProgress(), pose.last());
				}
			}
			BlockEntityRenderState s = dispatcher.tryExtractRenderState(e, partial, cracks, false);
			if (s != null) state.blockEntityRenderStates.add(s);
		});
	}

	@Inject(method = "applyFrustum", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$frustum(CallbackInfo ci) {
		if (levelRenderer.viewArea() == null) ci.cancel();
	}

	@Inject(method = "setSectionDirty(IIIZ)V", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$dirty(int x, int y, int z, boolean byPlayer, CallbackInfo ci) {
		Hidden.stirred(x, y, z);
		if (!Terrain.active()) return;
		Terrain.dirty(x, y, z, byPlayer);
		ci.cancel();
	}

	@Inject(method = "setBlockDirty(Lnet/minecraft/core/BlockPos;Z)V", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$dirtyBlock(BlockPos pos, boolean byPlayer, CallbackInfo ci) {
		if (!Terrain.active()) return;
		Hidden.stirred(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getY()), SectionPos.blockToSectionCoord(pos.getZ()));
		Terrain.dirty(pos, byPlayer);
		ci.cancel();
	}

	@Inject(method = "countRenderedSections", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$count(CallbackInfoReturnable<Integer> cir) {
		if (Terrain.active()) cir.setReturnValue(Terrain.engine().sections());
	}

	@Inject(method = "totalSections", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$total(CallbackInfoReturnable<Double> cir) {
		if (Terrain.active()) cir.setReturnValue((double) Terrain.slots());
	}

	@Inject(method = "sectionStatistics", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$statistics(BiConsumer<String, Consumer<DebugFact>> facts, CallbackInfo ci) {
		if (!Terrain.active()) return;
		facts.accept("Chunk Sections", fact -> fact.value(Terrain.statistics()));
		ci.cancel();
	}
}
