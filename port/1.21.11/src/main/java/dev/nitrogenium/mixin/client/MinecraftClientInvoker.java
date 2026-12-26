package dev.nitrogenium.mixin.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;

/**
 * Same calls vanilla's VideoOptionsScreen makes when the mipmap level changes. Invokers work
 * regardless of the target method's access level.
 */
@Mixin(Minecraft.class)
public interface MinecraftClientInvoker {
	@Invoker("updateMaxMipLevel")
	void nitrogenium$setMipmapLevels(int levels);

	@Invoker("delayTextureReload")
	CompletableFuture<Void> nitrogenium$reloadResourcesConcurrently();
}
