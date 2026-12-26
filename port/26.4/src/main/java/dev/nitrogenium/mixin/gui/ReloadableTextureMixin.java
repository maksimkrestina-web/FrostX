package dev.nitrogenium.mixin.gui;

import dev.nitrogenium.gui.theme.ThemeTextures;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.renderer.texture.TextureProvider2d;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Windows of chests, furnaces and the like: pictures of their own. */
@Mixin(TextureProvider2d.class)
public abstract class ReloadableTextureMixin {
	@Inject(method = "createTexture(Lnet/minecraft/client/renderer/texture/TextureContents;Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/texture/TextureResources;", at = @At("HEAD"))
	private void nitrogenium$dress(TextureContents contents, Identifier id, CallbackInfoReturnable<TextureResources> cir) {
		ThemeTextures.single(id, contents.image());
	}
}
