package dev.nitrogenium.mixin.render.pass;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The outlines of glowing mobs are drawn into a picture of their own, which is laid over the screen in the end. The game
 * clears it and lays it over in every frame, also when nothing glows: work for every pixel of the screen, twice.
 */
@Mixin(LevelRenderer.class)
public abstract class OutlineMixin {
	@Shadow
	@Final
	private Minecraft minecraft;
	@Shadow
	@Nullable
	private ClientLevel level;

	@Unique
	private boolean nitrogenium$glows;

	/** The first time the question is whether to clear the picture of the outlines. */
	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;shouldShowEntityOutlines()Z", ordinal = 0))
	private boolean nitrogenium$needed(LevelRenderer self, Operation<Boolean> original) {
		return nitrogenium$glows = original.call(self) && nitrogenium$anyGlows();
	}

	@Unique
	private boolean nitrogenium$anyGlows() {
		if (level != null) for (Entity e : level.entitiesForRendering()) if (minecraft.shouldEntityAppearGlowing(e)) return true;
		return false;
	}

	@Inject(method = "doEntityOutline", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$nothing(CallbackInfo ci) {
		if (!nitrogenium$glows) ci.cancel();
	}
}
