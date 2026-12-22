package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.terrain.ChunkStreaming;
import dev.nitrogenium.render.terrain.FaceRangeCarrier;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sections the player changed (a block placed or broken: {@code setDirty(true)}) mark their buffers, so
 * the next mesh upload does not wait behind the time-budgeted queue while chunks stream in. Rebuilds are
 * also ordered by view direction instead of plain distance.
 */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class BuiltChunkUrgentUploadMixin implements dev.nitrogenium.render.region.ArenaSection {
	@org.spongepowered.asm.mixin.Unique
	private final VertexBuffer[] nitrogenium$arenaBuffers = new VertexBuffer[3];

	@Override
	public VertexBuffer nitrogenium$arenaBuffer(int layer) {
		VertexBuffer b = nitrogenium$arenaBuffers[layer];
		if (b == null) b = nitrogenium$arenaBuffers[layer] = buffers.get(dev.nitrogenium.render.region.RegionRenderer.arenaLayer(layer));
		return b;
	}

	@Shadow
	@Final
	private Map<RenderType, VertexBuffer> buffers;
	@Shadow
	@Final
	BlockPos.MutableBlockPos origin;

	/** The section moved to another place or is unloaded: its geometry leaves the old region. */
	@Inject(method = "reset", at = @At("RETURN"))
	private void nitrogenium$leaveRegions(CallbackInfo ci) {
		dev.nitrogenium.render.region.RegionRenderer.dropSlices(buffers.values());
	}

	@Inject(method = "setDirty(Z)V", at = @At("HEAD"))
	private void nitrogenium$markUrgent(boolean important, CallbackInfo ci) {
		// blocks or light changed here: the light overlay rescans the section (cheap no-op when off)
		dev.nitrogenium.render.post.LightOverlay.markSectionDirty(SectionPos.asLong(origin));
		if (important) {
			for (VertexBuffer b : buffers.values()) ((FaceRangeCarrier) b).nitrogenium$markUrgent();
			// a block next to the player changed: occlusion results behind it are no longer trusted
			dev.nitrogenium.render.cull.OcclusionCuller.onBlockChanged();
		}
	}

	@WrapOperation(method = "createCompileTask", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;getDistToPlayerSqr()D"))
	private double nitrogenium$cameraPriority(SectionRenderDispatcher.RenderSection self, Operation<Double> original) {
		if (!NitrogeniumConfig.get().cameraPriorityRebuilds) return original.call(self);
		Vec3 cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
		return ChunkStreaming.priorityScore(origin.getX(), origin.getY(), origin.getZ(), cam.x, cam.y, cam.z);
	}
}
