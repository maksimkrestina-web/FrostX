package dev.nitrogenium.mixin.gui;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.platform.NativeImage;
import dev.nitrogenium.gui.theme.ThemeTextures;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Windows of chests, furnaces and the like: pictures of their own. */
@Mixin(SimpleTexture.class)
public abstract class ReloadableTextureMixin {
	@Shadow
	@Final
	protected ResourceLocation location;

	@ModifyExpressionValue(method = "load", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/SimpleTexture$TextureImage;getImage()Lcom/mojang/blaze3d/platform/NativeImage;"))
	private NativeImage nitrogenium$dress(NativeImage image) {
		ThemeTextures.single(location, image);
		return image;
	}
}
