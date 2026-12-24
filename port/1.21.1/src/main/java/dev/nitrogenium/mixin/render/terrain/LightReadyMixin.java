package dev.nitrogenium.mixin.render.terrain;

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
	@Inject(method = "enableChunkLight", at = @At("RETURN"))
	private void nitrogenium$arrived(LevelChunk chunk, int x, int z, CallbackInfo ci) {
		Terrain.chunkArrived(x, z);
	}
}
