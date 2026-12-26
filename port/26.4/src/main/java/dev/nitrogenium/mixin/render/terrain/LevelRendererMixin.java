package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.FilterMode;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.gfx.Pic;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.render.still.StillModels;
import dev.nitrogenium.terrain.GameGraph;
import dev.nitrogenium.terrain.Terrain;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Optional;
import java.util.OptionalDouble;
import net.minecraft.client.Camera;
import net.minecraft.client.Options;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LevelTargetBundle;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.WorldBorderRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.LeavesBlock;
import org.joml.Matrix4fc;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Everything the game's world renderer does with the blocks of the world goes to {@link Terrain}. While the engine draws
 * them the game's own {@code viewArea} does not exist: that is how each method here tells whose turn it is. The other
 * half is {@link LevelExtractorMixin}.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
	@Shadow
	private @Nullable ViewArea viewArea;
	@Shadow
	private @Nullable SectionRenderDispatcher sectionRenderDispatcher;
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
	private LevelTargetBundle targets;
	@Shadow
	@Final
	private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;
	@Unique
	private long nitrogenium$section = Long.MIN_VALUE;
	@Unique
	private static final Vector4f NITROGENIUM$NOTHING = new Vector4f(0f, 0f, 0f, 0f);

	@Shadow
	public abstract void clearVisibleSections();

	@Inject(method = "resetLevelRenderData", at = @At("HEAD"))
	private void nitrogenium$leave(CallbackInfo ci) {
		Terrain.leave();
	}

	@Inject(method = "invalidateCompiledGeometry", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$restart(ClientLevel level, Options options, Camera camera, BlockColors colors, CallbackInfo ci) {
		LeavesBlock.setCutoutLeaves(options.cutoutLeaves().get());
		if (!Terrain.restart(level, options.getEffectiveRenderDistance())) return;
		cloudRenderer.markForRebuild();
		nitrogenium$section = Long.MIN_VALUE;
		if (viewArea != null) viewArea.releaseAllBuffers();
		viewArea = null;
		if (sectionRenderDispatcher != null) sectionRenderDispatcher.dispose();
		sectionRenderDispatcher = null;
		((GameGraph) (Object) sectionOcclusionGraph).nitrogenium$sleep();
		clearVisibleSections();
		ci.cancel();
	}

	/** Land is behind every new chunk already: it must not come out of the fog. */
	@ModifyVariable(method = "extractSectionDrawGroups", at = @At("STORE"), ordinal = 0)
	private long nitrogenium$noFade(long millis) {
		return FarWorld.noFade() ? 0L : millis;
	}

	@Inject(method = "repositionCamera", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$moved(CameraRenderState camera, CallbackInfo ci) {
		if (viewArea != null) return;
		long section = SectionPos.of(camera.pos).asLong();
		if (section != nitrogenium$section) {
			nitrogenium$section = section;
			worldBorderRenderer.invalidate();
		}
		ci.cancel();
	}

	@Inject(method = "compileSections", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$compiled(CallbackInfo ci) {
		if (viewArea == null) ci.cancel();
	}

	@Inject(method = {"prepareChunkRenders", "prepareChunkRendersIndirect"}, at = @At("HEAD"), cancellable = true)
	private void nitrogenium$arrange(Matrix4fc modelView, boolean ordered, CallbackInfoReturnable<ChunkSectionsToRender> cir) {
		if (viewArea != null) return;
		Terrain.arrange();
		cir.setReturnValue(Terrain.sections(modelView));
	}

	/**
	 * This version draws everything in one go, from the solid blocks to the clouds. The far land comes in between, and the light of
	 * the built-in shaders after that; both draw into pictures of their own first. So the pass ends here, and another one follows.
	 */
	@WrapOperation(method = "lambda$addMainPass$0", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/LevelRenderer;executeSolid(Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender$ImprovedFogTextures;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;Lcom/mojang/renderpearl/api/commands/RenderPass;Z)V"))
	private void nitrogenium$between(LevelRenderer self, ChunkSectionsToRender sections, ChunkSectionsToRender.ImprovedFogTextures sky, FeatureRenderDispatcher.PreparedFrame features, RenderPass pass, boolean water,
			Operation<Void> original, @Local LocalRef<RenderPass> open) {
		original.call(self, sections, sky, features, pass, water);
		if (!FarWorld.on() && !Lighting.drawing()) return;
		pass.close();
		RenderTarget target = targets.main.get();
		Pic.behind(sky == null ? null : sky.skyView());
		FarWorld.draw(viewArea == null ? null : visibleSections);
		Lighting.solidDone();
		FarWorld.water();
		RenderPass next = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> "Main, after the far land", RenderPassLayouts.COLOR_DEPTH, target.getColorTextureView(), Optional.empty(), target.getDepthTextureView(), OptionalDouble.empty());
		RenderSystem.bindDefaultUniforms(next);
		next.setUniform("WaterMaskSampler", targets.waterMask.get().getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
		open.set(next);
	}

	/** The sky of the built-in shaders comes when the solid blocks are drawn. */
	@ModifyExpressionValue(method = "lambda$addMainPass$0", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
			target = "Lnet/minecraft/client/renderer/fog/FogData;color:Lorg/joml/Vector4f;"))
	private Vector4f nitrogenium$startFromNothing(Vector4f fog) {
		return Lighting.drawing() ? NITROGENIUM$NOTHING.set(0f, 0f, 0f, 0f) : fog;
	}

	@Inject(method = "submitBlockEntities", at = @At("RETURN"))
	private void nitrogenium$still(PoseStack pose, LevelRenderState state, SubmitNodeCollector to, CallbackInfo ci) {
		if (viewArea == null) StillModels.submit(to);
	}

	@Inject(method = "isSectionCompiledAndVisible", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$shows(BlockPos pos, long fade, CallbackInfoReturnable<Boolean> cir) {
		if (viewArea == null) cir.setReturnValue(Terrain.shows(pos));
	}

	@Inject(method = "hasRenderedAllSections", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$finished(CallbackInfoReturnable<Boolean> cir) {
		if (viewArea == null) cir.setReturnValue(Terrain.finished());
	}
}
