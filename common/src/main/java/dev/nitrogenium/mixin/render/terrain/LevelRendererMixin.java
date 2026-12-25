package dev.nitrogenium.mixin.render.terrain;

import com.mojang.blaze3d.vertex.PoseStack;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalLongRef;
import dev.nitrogenium.cull.Hidden;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.governor.Budget;
import dev.nitrogenium.render.still.StillModels;
import dev.nitrogenium.terrain.Terrain;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.WorldBorderRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.SortedSet;

/**
 * Everything the game's world renderer does with the blocks of the world goes to {@link Terrain}. While the engine draws
 * them the game's own {@code viewArea} does not exist: that is how each method here tells whose turn it is.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
	@Shadow
	@Final
	private Minecraft minecraft;
	@Shadow
	@Nullable
	private ClientLevel level;
	@Shadow
	@Nullable
	private ViewArea viewArea;
	@Shadow
	@Nullable
	private SectionRenderDispatcher sectionRenderDispatcher;
	@Shadow
	@Final
	private SectionOcclusionGraph sectionOcclusionGraph;
	@Shadow
	@Final
	private CloudRenderer cloudRenderer;
	@Shadow
	@Final
	private WorldBorderRenderer worldBorderRenderer;
	@Shadow
	@Final
	private BlockEntityRenderDispatcher blockEntityRenderDispatcher;
	@Shadow
	@Final
	private Long2ObjectMap<SortedSet<BlockDestructionProgress>> destructionProgress;
	@Shadow
	private int lastViewDistance;
	@Shadow
	private int lastCameraSectionX;
	@Shadow
	private int lastCameraSectionY;
	@Shadow
	private int lastCameraSectionZ;

	@Shadow
	public abstract void allChanged();

	@Shadow
	private void clearVisibleSections() {
	}

	@Inject(method = "setLevel", at = @At("HEAD"))
	private void nitrogenium$level(@Nullable ClientLevel next, CallbackInfo ci) {
		if (next == null) Terrain.leave();
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void nitrogenium$close(CallbackInfo ci) {
		Terrain.leave();
	}

	@Inject(method = "allChanged", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$restart(CallbackInfo ci) {
		if (level == null) return;
		int distance = minecraft.options.getEffectiveRenderDistance();
		boolean leaves = minecraft.options.cutoutLeaves().get();
		level.clearTintCaches();
		ItemBlockRenderTypes.setCutoutLeaves(leaves);
		LeavesBlock.setCutoutLeaves(leaves);
		if (!Terrain.restart(level, distance)) return;
		cloudRenderer.markForRebuild();
		lastViewDistance = distance;
		lastCameraSectionX = Integer.MIN_VALUE;
		if (viewArea != null) viewArea.releaseAllBuffers();
		viewArea = null;
		if (sectionRenderDispatcher != null) sectionRenderDispatcher.dispose();
		sectionRenderDispatcher = null;
		sectionOcclusionGraph.waitAndReset(null);
		clearVisibleSections();
		ci.cancel();
	}

	/** What the frame is seen with, for the far world. */
	@Inject(method = "renderLevel", at = @At("HEAD"))
	private void nitrogenium$aim(CallbackInfo ci, @Local(argsOnly = true, ordinal = 0) Matrix4f turn, @Local(argsOnly = true, ordinal = 1) Matrix4f projection) {
		FarWorld.aim(turn, projection);
	}

	/** Land is behind every new chunk already: it must not come out of the fog. */
	@ModifyVariable(method = "compileSections", at = @At("STORE"), ordinal = 0)
	private long nitrogenium$noFade(long millis) {
		return FarWorld.noFade() ? 0L : millis;
	}

	@Inject(method = "cullTerrain", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$look(Camera camera, Frustum frustum, boolean spectator, CallbackInfo ci) {
		if (Terrain.outdated(viewArea == null) || viewArea == null && minecraft.options.getEffectiveRenderDistance() != lastViewDistance) allChanged();
		if (viewArea != null) return;
		Vec3 at = camera.position();
		int x = SectionPos.posToSectionCoord(at.x), y = SectionPos.posToSectionCoord(at.y), z = SectionPos.posToSectionCoord(at.z);
		if (x != lastCameraSectionX || y != lastCameraSectionY || z != lastCameraSectionZ) {
			lastCameraSectionX = x;
			lastCameraSectionY = y;
			lastCameraSectionZ = z;
			worldBorderRenderer.invalidate();
		}
		Terrain.look(camera, frustum, !minecraft.smartCull || spectator && level.getBlockState(camera.blockPosition()).isSolidRender());
		ci.cancel();
	}

	@Inject(method = "compileSections", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$compiled(Camera camera, CallbackInfo ci) {
		if (viewArea == null) ci.cancel();
	}

	/**
	 * The game hands all sections of new chunks to the builders in one frame, with a copy of their blocks made on the spot: that
	 * is the jerk one feels when land comes. Here only so many as fit into a part of the frame, the others wait for the next.
	 */
	@WrapWithCondition(method = "compileSections", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;rebuildSectionAsync(Lnet/minecraft/client/renderer/chunk/RenderRegionCache;)V"))
	private boolean nitrogenium$some(SectionRenderDispatcher.RenderSection section, RenderRegionCache blocks, @Share("until") LocalLongRef until, @Share("later") LocalBooleanRef later) {
		if (until.get() == 0L) until.set(Budget.sections());
		else if (System.nanoTime() > until.get()) later.set(true);
		return !later.get();
	}

	@WrapWithCondition(method = "compileSections", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;setNotDirty()V", ordinal = 1))
	private boolean nitrogenium$later(SectionRenderDispatcher.RenderSection section, @Share("later") LocalBooleanRef later) {
		return !later.get();
	}

	@Inject(method = "prepareChunkRenders", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$arrange(Matrix4fc modelView, double x, double y, double z, CallbackInfoReturnable<ChunkSectionsToRender> cir) {
		if (viewArea != null) return;
		Terrain.arrange(modelView);
		cir.setReturnValue(Terrain.SECTIONS);
	}

	@Inject(method = "extractVisibleBlockEntities", at = @At("HEAD"))
	private void nitrogenium$blockEntities(Camera camera, float partial, LevelRenderState state, CallbackInfo ci) {
		if (viewArea != null) return;
		Vec3 at = camera.position();
		Terrain.blockEntities(at, partial, destructionProgress, e -> {
			ModelFeatureRenderer.CrumblingOverlay cracks = null;
			if (!destructionProgress.isEmpty()) {
				BlockPos pos = e.getBlockPos();
				SortedSet<BlockDestructionProgress> progress = destructionProgress.get(pos.asLong());
				if (progress != null && !progress.isEmpty()) {
					PoseStack pose = new PoseStack();
					pose.translate(pos.getX() - at.x, pos.getY() - at.y, pos.getZ() - at.z);
					cracks = new ModelFeatureRenderer.CrumblingOverlay(progress.last().getProgress(), pose.last());
				}
			}
			BlockEntityRenderState s = blockEntityRenderDispatcher.tryExtractRenderState(e, partial, cracks);
			if (s != null) state.blockEntityRenderStates.add(s);
		});
	}

	@Inject(method = "submitBlockEntities", at = @At("RETURN"))
	private void nitrogenium$still(PoseStack pose, LevelRenderState state, SubmitNodeStorage to, CallbackInfo ci) {
		if (viewArea == null) StillModels.submit(to);
	}

	/** A chunk has come: it and all around it are marked, though nothing in them has changed. */
	@Inject(method = "setSectionRangeDirty", at = @At("HEAD"))
	private void nitrogenium$comes(CallbackInfo ci) {
		dev.nitrogenium.far.Far.arriving(true);
	}

	@Inject(method = "setSectionRangeDirty", at = @At("RETURN"))
	private void nitrogenium$came(CallbackInfo ci) {
		dev.nitrogenium.far.Far.arriving(false);
	}

	@Inject(method = "setSectionDirty(IIIZ)V", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$dirty(int x, int y, int z, boolean byPlayer, CallbackInfo ci) {
		Hidden.stirred(x, y, z);
		dev.nitrogenium.far.Far.dirty(x, z);
		if (viewArea != null) return;
		Terrain.dirty(x, y, z, byPlayer);
		ci.cancel();
	}

	@Inject(method = "setBlockDirty(Lnet/minecraft/core/BlockPos;Z)V", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$dirtyBlock(BlockPos pos, boolean byPlayer, CallbackInfo ci) {
		if (viewArea != null) return;
		Hidden.stirred(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getY()), SectionPos.blockToSectionCoord(pos.getZ()));
		Terrain.dirty(pos, byPlayer);
		dev.nitrogenium.far.Far.dirty(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()));
		ci.cancel();
	}

	@Inject(method = "onSectionBecomingNonEmpty", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$filled(long section, CallbackInfo ci) {
		if (viewArea == null) ci.cancel();
	}

	@Inject(method = "onChunkReadyToRender", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$arrived(ChunkPos pos, CallbackInfo ci) {
		if (viewArea != null) return;
		Terrain.chunkArrived(pos.x, pos.z);
		ci.cancel();
	}

	@Inject(method = "isSectionCompiledAndVisible", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$shows(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
		if (viewArea == null) cir.setReturnValue(Terrain.shows(pos));
	}

	@Inject(method = "hasRenderedAllSections", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$finished(CallbackInfoReturnable<Boolean> cir) {
		if (viewArea == null) cir.setReturnValue(Terrain.finished());
	}

	@Inject(method = "countRenderedSections", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$count(CallbackInfoReturnable<Integer> cir) {
		if (viewArea == null) cir.setReturnValue(Terrain.active() ? Terrain.engine().sections() : 0);
	}

	@Inject(method = "getTotalSections", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$total(CallbackInfoReturnable<Double> cir) {
		if (viewArea == null) cir.setReturnValue((double) Terrain.slots());
	}

	@Inject(method = "getSectionStatistics", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$statistics(CallbackInfoReturnable<String> cir) {
		if (viewArea == null) cir.setReturnValue(Terrain.statistics());
	}
}
