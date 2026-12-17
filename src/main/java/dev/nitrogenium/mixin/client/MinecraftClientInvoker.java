package dev.nitrogenium.mixin.client;

import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.concurrent.CompletableFuture;

/**
 * Same calls vanilla's VideoOptionsScreen makes when the mipmap level changes. Invokers work
 * regardless of the target method's access level.
 */
@Mixin(MinecraftClient.class)
public interface MinecraftClientInvoker {
	@Invoker("setMipmapLevels")
	void nitrogenium$setMipmapLevels(int levels);

	@Invoker("reloadResourcesConcurrently")
	CompletableFuture<Void> nitrogenium$reloadResourcesConcurrently();
}
