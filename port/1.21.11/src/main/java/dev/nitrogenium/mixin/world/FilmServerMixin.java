package dev.nitrogenium.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.film.Film;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.BooleanSupplier;

/** While a film is made its world gets no more time than the film has shown. Chunks are brought all the same. */
@Mixin(IntegratedServer.class)
public abstract class FilmServerMixin {
	@WrapOperation(method = "tickServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;tickServer(Ljava/util/function/BooleanSupplier;)V"))
	private void nitrogenium$film(IntegratedServer server, BooleanSupplier time, Operation<Void> original) {
		TickRateAccessor rate = (TickRateAccessor) server.tickRateManager();
		boolean was = rate.nitrogenium$frozen(), stands = !was && Film.serverStands();
		if (stands) rate.nitrogenium$freeze(true);
		try {
			original.call(server, time);
		} finally {
			if (stands) rate.nitrogenium$freeze(false);
		}
	}
}
