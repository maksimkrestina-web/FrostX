package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import com.llamalad7.mixinextras.sugar.ref.LocalLongRef;
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexMultiConsumer;
import dev.nitrogenium.cull.Hidden;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.governor.Budget;
import dev.nitrogenium.render.light.EntityCapture;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.render.still.StillModels;
import dev.nitrogenium.terrain.Terrain;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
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
	private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;
	@Shadow
	@Final
	private Set<BlockEntity> globalBlockEntities;
	@Shadow
	@Final
	private BlockEntityRenderDispatcher blockEntityRenderDispatcher;
	@Shadow
	@Final
	private RenderBuffers renderBuffers;
	@Shadow
	@Final
	private Long2ObjectMap<SortedSet<BlockDestructionProgress>> destructionProgress;
	@Shadow
	private int lastViewDistance;
	@Shadow
	private boolean generateClouds;

	@Shadow
	public abstract void allChanged();

	@Shadow
	public abstract void graphicsChanged();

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
		graphicsChanged();
		generateClouds = true;
		lastViewDistance = distance;
		if (viewArea != null) viewArea.releaseAllBuffers();
		viewArea = null;
		if (sectionRenderDispatcher != null) sectionRenderDispatcher.dispose();
		sectionRenderDispatcher = null;
		synchronized (globalBlockEntities) {
			globalBlockEntities.clear();
		}
		sectionOcclusionGraph.waitAndReset(null);
		visibleSections.clear();
		ci.cancel();
	}

	@Inject(method = "setupRender", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$look(Camera camera, Frustum frustum, boolean kept, boolean spectator, CallbackInfo ci) {
		if (Terrain.outdated(viewArea == null) || viewArea == null && minecraft.options.getEffectiveRenderDistance() != lastViewDistance) allChanged();
		if (viewArea != null) return;
		Entity.setViewScale(Mth.clamp(minecraft.options.getEffectiveRenderDistance() / 8.0, 1.0, 2.5) * minecraft.options.entityDistanceScaling().get());
		BlockPos pos = camera.getBlockPosition();
		Terrain.look(camera, frustum, !minecraft.smartCull || spectator && level.getBlockState(pos).isSolidRender(level, pos));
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
			target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;rebuildSectionAsync(Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;Lnet/minecraft/client/renderer/chunk/RenderRegionCache;)V"))
	private boolean nitrogenium$some(SectionRenderDispatcher.RenderSection section, SectionRenderDispatcher builders, RenderRegionCache blocks, @Share("until") LocalLongRef until, @Share("later") LocalBooleanRef later) {
		if (until.get() == 0L) until.set(Budget.sections());
		else if (System.nanoTime() > until.get()) later.set(true);
		return !later.get();
	}

	@WrapWithCondition(method = "compileSections", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;setNotDirty()V", ordinal = 1))
	private boolean nitrogenium$later(SectionRenderDispatcher.RenderSection section, @Share("later") LocalBooleanRef later) {
		return !later.get();
	}

	/**
	 * Where the game draws a layer of blocks, the engine draws its own. After the solid ones come the creatures (their
	 * shapes are kept for the shadows), and right before the see-through ones the solid world is finished.
	 */
	@Inject(method = "renderSectionLayer", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$draw(RenderType layer, double x, double y, double z, Matrix4f view, Matrix4f projection, CallbackInfo ci) {
		if (layer == RenderType.translucent()) {
			EntityCapture.end();
			Lighting.solidDone();
			FarWorld.water();
		}
		if (layer == RenderType.solid()) FarWorld.aim(view, projection);
		if (viewArea != null) return;
		if (layer == RenderType.solid()) Terrain.arrange(view, x, y, z);
		Terrain.draw(layer, projection);
		if (layer == RenderType.cutout()) {
			FarWorld.draw(null);
			EntityCapture.begin();
		}
		ci.cancel();
	}

	@Inject(method = "renderSectionLayer", at = @At("RETURN"))
	private void nitrogenium$drawn(RenderType layer, double x, double y, double z, Matrix4f view, Matrix4f projection, CallbackInfo ci) {
		if (layer != RenderType.cutout() || viewArea == null) return;
		FarWorld.draw(visibleSections);
		EntityCapture.begin();
	}

	/** Before the game looks for block entities in its own sections, of which there are none then. */
	@Inject(method = "renderLevel", at = @At(value = "INVOKE", ordinal = 0,
			target = "Lit/unimi/dsi/fastutil/objects/ObjectArrayList;iterator()Lit/unimi/dsi/fastutil/objects/ObjectListIterator;"))
	private void nitrogenium$blockEntities(DeltaTracker time, boolean outline, Camera camera, GameRenderer renderer, LightTexture light, Matrix4f view, Matrix4f projection,
			CallbackInfo ci, @Local PoseStack pose, @Local MultiBufferSource.BufferSource buffers) {
		if (viewArea != null) return;
		Vec3 at = camera.getPosition();
		float partial = time.getGameTimeDeltaPartialTick(false);
		Terrain.blockEntities(at, partial, destructionProgress, e -> {
			BlockPos pos = e.getBlockPos();
			MultiBufferSource source = buffers;
			pose.pushPose();
			pose.translate(pos.getX() - at.x, pos.getY() - at.y, pos.getZ() - at.z);
			SortedSet<BlockDestructionProgress> progress = destructionProgress.isEmpty() ? null : destructionProgress.get(pos.asLong());
			if (progress != null && !progress.isEmpty() && progress.last().getProgress() >= 0) {
				VertexConsumer decal = new SheetedDecalTextureGenerator(renderBuffers.crumblingBufferSource().getBuffer(ModelBakery.DESTROY_TYPES.get(progress.last().getProgress())), pose.last(), 1f);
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

	/** Comes before the chunk has its light: the engine waits for {@link LightReadyMixin}. */
	@Inject(method = "onChunkLoaded", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$loaded(CallbackInfo ci) {
		if (viewArea == null) ci.cancel();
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
