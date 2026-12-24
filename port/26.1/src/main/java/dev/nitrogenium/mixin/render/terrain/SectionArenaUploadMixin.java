package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.nitrogenium.render.region.RegionRenderer;
import dev.nitrogenium.render.region.SectionUpload;
import java.nio.ByteBuffer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Region renderer: opaque and cutout meshes go to the region buffers instead of vanilla's shared ones. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class SectionArenaUploadMixin implements SectionUpload {
	@Shadow(aliases = "this$0")
	@Final
	SectionRenderDispatcher this$0;

	@Shadow
	private void checkSectionMesh(CompiledSectionMesh mesh) {
	}

	@Shadow
	private void releaseSectionMesh(SectionMesh mesh) {
	}

	@Override
	public void nitrogenium$checkSectionMesh(CompiledSectionMesh mesh) {
		checkSectionMesh(mesh);
	}

	@Override
	public void nitrogenium$releaseSectionMesh(SectionMesh mesh) {
		this$0.lock();
		try {
			releaseSectionMesh(mesh);
		} finally {
			this$0.unlock();
		}
	}

	/** False means "no room yet, try again": the build worker then waits, as it does for vanilla's staging buffer. */
	@WrapMethod(method = "addSectionBuffersToUberBuffer")
	private boolean nitrogenium$toArena(ChunkSectionLayer layer, CompiledSectionMesh mesh, ByteBuffer vertices, ByteBuffer indices,
			Operation<Boolean> original) {
		boolean renderThread = RenderSystem.isOnRenderThread();
		int result = RegionRenderer.stage((SectionRenderDispatcher.RenderSection) (Object) this, mesh, layer, vertices, renderThread);
		if (result == RegionRenderer.NOT_MINE) return original.call(layer, mesh, vertices, indices);
		if (result == RegionRenderer.QUEUED && renderThread) this$0.uploadGlobalGeomBuffersToGPU();
		return result == RegionRenderer.QUEUED;
	}

	@Inject(method = "releaseSectionMesh", at = @At("HEAD"))
	private void nitrogenium$releaseArena(SectionMesh mesh, CallbackInfo ci) {
		RegionRenderer.releaseMesh(mesh);
	}
}
