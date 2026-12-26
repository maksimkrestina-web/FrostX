package dev.nitrogenium.mixin.gui;

import dev.nitrogenium.gui.theme.ThemeTextures;
import net.minecraft.client.renderer.texture.ReloadableTexture;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Windows of chests, furnaces and the like: pictures of their own. */
@Mixin(ReloadableTexture.class)
public abstract class ReloadableTextureMixin {
	@Shadow
	public abstract ResourceLocation resourceId();

	@Inject(method = "apply", at = @At("HEAD"))
	private void nitrogenium$dress(TextureContents contents, CallbackInfo ci) {
		ThemeTextures.single(resourceId(), contents.image());
	}
}
