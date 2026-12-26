package dev.nitrogenium.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The game offers its place on the processor to any other thread after every frame. While chunks are built or the world
 * is generated somebody always takes it, and the next frame waits until the system hands it back.
 */
@Mixin(Minecraft.class)
public abstract class FrameLoopMixin {
	/** While a film is made the time of the game goes on by one picture at a time. */
	@ModifyExpressionValue(method = "runTick(Z)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getMillis()J", ordinal = 0))
	private long nitrogenium$clock(long now) {
		return dev.nitrogenium.film.Clock.millis();
	}

	@WrapWithCondition(method = "runTick(Z)V", at = @At(value = "INVOKE", target = "Ljava/lang/Thread;yield()V"), require = 0)
	private boolean nitrogenium$goOn() {
		return false;
	}
}
