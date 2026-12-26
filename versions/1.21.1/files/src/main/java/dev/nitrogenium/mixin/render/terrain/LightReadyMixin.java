package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.far.Far;
import dev.nitrogenium.terrain.Terrain;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 1.21.1: a chunk can be shown once its light is there, some time after its blocks. */
@Mixin(ClientPacketListener.class)
public abstract class LightReadyMixin {
	/** A chunk has come: it and all around it are marked, though nothing in them has changed. */
	@Inject(method = "enableChunkLight", at = @At("HEAD"))
	private void nitrogenium$comes(LevelChunk chunk, int x, int z, CallbackInfo ci) {
		Far.arriving(true);
	}

	@Inject(method = "enableChunkLight", at = @At("RETURN"))
	private void nitrogenium$arrived(LevelChunk chunk, int x, int z, CallbackInfo ci) {
		Far.arriving(false);
		Terrain.chunkArrived(x, z);
	}
}
