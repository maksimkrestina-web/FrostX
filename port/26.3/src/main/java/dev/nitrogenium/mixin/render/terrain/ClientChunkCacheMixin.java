package dev.nitrogenium.mixin.render.terrain;

import dev.nitrogenium.terrain.Terrain;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientChunkCache.class)
public abstract class ClientChunkCacheMixin {
	@Inject(method = "drop", at = @At("RETURN"))
	private void nitrogenium$left(ChunkPos pos, CallbackInfo ci) {
		Terrain.chunkLeft(pos.x(), pos.z());
	}
}
