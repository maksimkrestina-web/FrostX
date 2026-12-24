package dev.nitrogenium.mixin.render.terrain;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import dev.nitrogenium.cull.Hidden;
import dev.nitrogenium.render.still.StillModels;
import dev.nitrogenium.terrain.Terrain;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.WorldBorderRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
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
		level.clearTintCaches();
		ItemBlockRenderTypes.setFancy(Minecraft.useFancyGraphics());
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

	@Inject(method = "setupRender", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$look(Camera camera, Frustum frustum, boolean kept, boolean spectator, CallbackInfo ci) {
		if (Terrain.outdated(viewArea == null) || viewArea == null && minecraft.options.getEffectiveRenderDistance() != lastViewDistance) allChanged();
		if (viewArea != null) return;
		Vec3 at = camera.getPosition();
		int x = SectionPos.posToSectionCoord(at.x), y = SectionPos.posToSectionCoord(at.y), z = SectionPos.posToSectionCoord(at.z);
		if (x != lastCameraSectionX || y != lastCameraSectionY || z != lastCameraSectionZ) {
			lastCameraSectionX = x;
			lastCameraSectionY = y;
			lastCameraSectionZ = z;
			worldBorderRenderer.invalidate();
		}
		Terrain.look(camera, frustum, !minecraft.smartCull || spectator && level.getBlockState(camera.getBlockPosition()).isSolidRender());
		ci.cancel();
	}

	@Inject(method = "compileSections", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$compiled(Camera camera, CallbackInfo ci) {
		if (viewArea == null) ci.cancel();
	}

	@Inject(method = "prepareChunkRenders", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$arrange(Matrix4fc modelView, double x, double y, double z, CallbackInfoReturnable<ChunkSectionsToRender> cir) {
		if (viewArea != null) return;
		Terrain.arrange(modelView, x, y, z);
		cir.setReturnValue(Terrain.SECTIONS);
	}

	@Inject(method = "renderBlockEntities", at = @At("HEAD"))
	private void nitrogenium$blockEntities(PoseStack pose, MultiBufferSource.BufferSource buffers, MultiBufferSource.BufferSource cracks, Camera camera, float partial, CallbackInfo ci) {
		if (viewArea != null) return;
		Vec3 at = camera.getPosition();
		Terrain.blockEntities(at, partial, destructionProgress, e -> {
			BlockPos pos = e.getBlockPos();
			MultiBufferSource source = buffers;
			pose.pushPose();
			pose.translate(pos.getX() - at.x, pos.getY() - at.y, pos.getZ() - at.z);
			SortedSet<BlockDestructionProgress> progress = destructionProgress.isEmpty() ? null : destructionProgress.get(pos.asLong());
			if (progress != null && !progress.isEmpty() && progress.last().getProgress() >= 0) {
				VertexConsumer decal = new SheetedDecalTextureGenerator(cracks.getBuffer(ModelBakery.DESTROY_TYPES.get(progress.last().getProgress())), pose.last(), 1f);
				source = type -> {
					VertexConsumer plain = buffers.getBuffer(type);
					return type.affectsCrumbling() ? VertexMultiConsumer.create(decal, plain) : plain;
				};
			}
			blockEntityRenderDispatcher.render(e, partial, pose, source);
			pose.popPose();
		});
		StillModels.submit(buffers);
	}

	@Inject(method = "setSectionDirty(IIIZ)V", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$dirty(int x, int y, int z, boolean byPlayer, CallbackInfo ci) {
		Hidden.stirred(x, y, z);
		if (viewArea != null) return;
		Terrain.dirty(x, y, z, byPlayer);
		ci.cancel();
	}

	@Inject(method = "setBlockDirty(Lnet/minecraft/core/BlockPos;Z)V", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$dirtyBlock(BlockPos pos, boolean byPlayer, CallbackInfo ci) {
		if (viewArea != null) return;
		Hidden.stirred(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getY()), SectionPos.blockToSectionCoord(pos.getZ()));
		Terrain.dirty(pos, byPlayer);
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

	@Inject(method = "isSectionCompiled", at = @At("HEAD"), cancellable = true)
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
